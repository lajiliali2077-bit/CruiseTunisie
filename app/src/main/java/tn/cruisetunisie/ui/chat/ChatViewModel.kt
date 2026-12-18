package tn.cruisetunisie.ui.chat

import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.R
import tn.cruisetunisie.core.ChatFormat
import tn.cruisetunisie.core.ChatFormat.ChatItem
import tn.cruisetunisie.core.ChatFormat.ComposerLock
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.data.repo.AuthRepo
import tn.cruisetunisie.data.repo.ChatRepo
import tn.cruisetunisie.data.repo.GroupRepo
import java.time.ZoneId

/** Upload in progress below the message list. */
data class ChatUpload(val kind: ChatFormat.Kind, val percent: Int)

data class ChatUiState(
    val loading: Boolean = true,
    val items: List<ChatItem> = emptyList(),
    /** Id of the newest message, to scroll when I just sent it. */
    val lastMessageId: String? = null,
    val lastIsMine: Boolean = false,
    val lock: ComposerLock? = null,
    val upload: ChatUpload? = null,
    /** Room could not be read: the screen shows an error instead of the empty state. */
    val loadError: Boolean = false,
)

/**
 * Group chat (SPEC §5.2). Messages come from Room (fed in real time by RemoteListeners); sending goes through
 * [ChatRepo] (Room first, then Firestore or the pending-ops queue). The voice recorder lives here so a recording
 * survives a rotation. Uploads run in the application scope: leaving the tab does not cancel them.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val groupId: String,
    private val authRepo: AuthRepo,
    private val groupRepo: GroupRepo,
    private val chatRepo: ChatRepo,
    private val recorder: VoiceRecorder,
    private val appScope: CoroutineScope,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private val upload = MutableStateFlow<ChatUpload?>(null)

    val state: StateFlow<ChatUiState> = authRepo.currentSession
        .flatMapLatest { session ->
            if (session == null) {
                flowOf(ChatUiState(loading = false, lock = ComposerLock.NOT_MEMBER))
            } else {
                combine(
                    chatRepo.observeMessages(groupId),
                    groupRepo.observeMyRole(groupId, session.uid),
                    upload,
                ) { messages, role, up ->
                    val last = messages.lastOrNull()
                    ChatUiState(
                        loading = false,
                        items = ChatFormat.buildItems(messages, session.uid, clock(), zone),
                        lastMessageId = last?.id,
                        lastIsMine = last?.senderId == session.uid,
                        lock = ChatFormat.composerLock(banned = session.banned, isMember = role != null),
                        upload = up,
                    )
                }
            }
        }
        .flowOn(Dispatchers.Default)
        .catch { emit(ChatUiState(loading = false, loadError = true)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ChatUiState())

    private val _events = Channel<Int>(Channel.BUFFERED)

    /** One-shot French messages (string resources) for a Snackbar. */
    val events: Flow<Int> = _events.receiveAsFlow()

    private val _recording = MutableStateFlow<Long?>(null)

    /** Elapsed recording time in ms, or null when the mic is closed. */
    val recording: StateFlow<Long?> = _recording.asStateFlow()

    private var tickJob: Job? = null

    /** content:// URI handed to TakePicture; kept here so it survives the camera round trip. */
    var pendingCaptureUri: Uri? = null

    // --- Text -------------------------------------------------------------------------------------

    /** Returns true when the text was accepted (the field can be cleared). */
    fun sendText(raw: String): Boolean {
        if (!checkCanWrite()) return false
        when (ChatFormat.checkText(raw)) {
            ChatFormat.TextCheck.BLANK -> return false
            ChatFormat.TextCheck.TOO_LONG -> {
                emit(R.string.chat_text_too_long)
                return false
            }
            ChatFormat.TextCheck.OK -> Unit
        }
        val text = raw.trim()
        appScope.launch {
            val result = chatRepo.sendText(groupId, text)
            if (result is Result.Failure) emit(result.messageRes)
        }
        return true
    }

    // --- Photo ------------------------------------------------------------------------------------

    fun sendImage(uri: Uri) {
        if (!checkCanWrite() || !checkUploadFree()) return
        upload.value = ChatUpload(ChatFormat.Kind.IMAGE, 0)
        appScope.launch {
            val result = chatRepo.sendImage(groupId, uri) { p -> upload.value = ChatUpload(ChatFormat.Kind.IMAGE, p) }
            upload.value = null
            if (result is Result.Failure) emit(result.messageRes)
        }
    }

    // --- Voice ------------------------------------------------------------------------------------

    fun startRecording() {
        if (!checkCanWrite() || recorder.isRecording) return
        if (!checkUploadFree()) return
        if (!recorder.start()) {
            emit(R.string.chat_recording_failed)
            return
        }
        _recording.value = 0L
        tickJob = viewModelScope.launch {
            while (isActive) {
                val elapsed = recorder.elapsedMs()
                _recording.value = elapsed
                if (elapsed >= ChatFormat.MAX_RECORDING_MS) {
                    emit(R.string.chat_recording_max)
                    finishRecording(send = true)
                    break
                }
                delay(TICK_MS)
            }
        }
    }

    /** Stops the mic; sends the note when [send] is true and it is long enough, otherwise deletes it. */
    fun finishRecording(send: Boolean) {
        if (!recorder.isRecording) return
        tickJob?.cancel()
        tickJob = null
        _recording.value = null
        if (!send) {
            recorder.cancel()
            return
        }
        val note = recorder.stop()
        if (note == null || !ChatFormat.isRecordingLongEnough(note.durationMs)) {
            note?.file?.delete()
            emit(R.string.chat_recording_too_short)
            return
        }
        if (!checkCanWrite() || !checkUploadFree()) return
        upload.value = ChatUpload(ChatFormat.Kind.AUDIO, 0)
        appScope.launch {
            val result = chatRepo.sendAudio(groupId, note.file, note.durationMs) { p ->
                upload.value = ChatUpload(ChatFormat.Kind.AUDIO, p)
            }
            upload.value = null
            if (result is Result.Failure) emit(result.messageRes)
        }
    }

    // --- Helpers ----------------------------------------------------------------------------------

    private fun checkCanWrite(): Boolean {
        if (!authRepo.canWrite()) {
            emit(R.string.error_banned)
            return false
        }
        if (state.value.lock == ComposerLock.NOT_MEMBER) {
            emit(R.string.chat_locked_not_member)
            return false
        }
        return true
    }

    private fun checkUploadFree(): Boolean {
        if (upload.value != null) {
            emit(R.string.chat_upload_busy)
            return false
        }
        return true
    }

    private fun emit(@StringRes res: Int) {
        _events.trySend(res)
    }

    override fun onCleared() {
        tickJob?.cancel()
        recorder.cancel()
        super.onCleared()
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val TICK_MS = 200L
    }
}

/** Manual dependency injection for [ChatViewModel]. */
class ChatViewModelFactory(
    private val container: AppContainer,
    private val groupId: String,
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(ChatViewModel::class.java)) { "Unknown ViewModel ${modelClass.name}" }
        val vm = ChatViewModel(
            groupId = groupId,
            authRepo = container.authRepo,
            groupRepo = container.groupRepo,
            chatRepo = container.chatRepo,
            recorder = VoiceRecorder(container.appContext),
            appScope = container.appScope,
        )
        return modelClass.cast(vm)!!
    }
}
