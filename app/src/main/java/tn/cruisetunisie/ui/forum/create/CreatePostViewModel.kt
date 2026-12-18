package tn.cruisetunisie.ui.forum.create

import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.R
import tn.cruisetunisie.core.FORUM_TAGS
import tn.cruisetunisie.core.ForumLogic
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.data.local.entities.MediaType

/**
 * Composer state. [tags] = chips toggled by hand ∪ #tags typed in the text, in the FORUM_TAGS order.
 * [uploadPercent] is non-null while the media is being sent (determinate progress, SPEC §5.6).
 */
data class CreatePostUi(
    val tags: List<String> = emptyList(),
    val mediaUri: Uri? = null,
    val mediaType: MediaType? = null,
    val uploadPercent: Int? = null,
    val publishing: Boolean = false,
    val banned: Boolean = false,
    /** Inline error under the text field (only "too long": an empty post just keeps « Publier » disabled). */
    @StringRes val textError: Int? = null,
    val canPublish: Boolean = false,
)

class CreatePostViewModel(private val container: AppContainer) : ViewModel() {

    private val authRepo get() = container.authRepo
    private val forumRepo get() = container.forumRepo

    private var text: String = ""
    private val selectedTags = linkedSetOf<String>()
    private var typedTags: Set<String> = emptySet()

    private val _state = MutableStateFlow(CreatePostUi(banned = !authRepo.canWrite()))
    val state: StateFlow<CreatePostUi> = _state.asStateFlow()

    private val _messages = Channel<Int>(Channel.BUFFERED)
    val messages: Flow<Int> = _messages.receiveAsFlow()

    private val _created = Channel<String>(Channel.BUFFERED)
    /** Emits the id of the new post once, to open its detail screen. */
    val created: Flow<String> = _created.receiveAsFlow()

    /** Camera output, kept here so it survives a configuration change while the camera app is open. */
    var pendingCaptureUri: Uri? = null
    var pendingCaptureType: MediaType? = null

    /** True when leaving would lose something the user typed or picked. */
    val hasDraft: Boolean get() = text.isNotBlank() || _state.value.mediaUri != null

    fun onTextChanged(value: String) {
        text = value
        typedTags = ForumLogic.extractTags(value).toSet()
        recompute()
    }

    fun onTagToggled(tag: String, checked: Boolean) {
        val changed = if (checked) selectedTags.add(tag) else selectedTags.remove(tag)
        if (changed) recompute()
    }

    fun onMediaChosen(uri: Uri, type: MediaType) {
        _state.update { it.copy(mediaUri = uri, mediaType = type) }
        recompute()
    }

    fun onCaptureResult(success: Boolean) {
        val uri = pendingCaptureUri
        val type = pendingCaptureType
        pendingCaptureUri = null
        pendingCaptureType = null
        if (success && uri != null && type != null) onMediaChosen(uri, type)
    }

    fun removeMedia() {
        if (_state.value.publishing) return
        _state.update { it.copy(mediaUri = null, mediaType = null) }
        recompute()
    }

    fun publish() {
        val current = _state.value
        if (current.publishing) return
        if (!authRepo.canWrite()) {
            _state.update { it.copy(banned = true, canPublish = false) }
            _messages.trySend(R.string.error_banned)
            return
        }
        val clean = text.trim()
        val error = errorRes(ForumLogic.validatePost(clean, current.mediaUri != null)?.name)
        if (error != null) {
            // "Too long" is shown under the field (it needs the limit as argument); "empty" as a Snackbar.
            if (error == R.string.post_create_error_too_long) {
                _state.update { it.copy(textError = error) }
            } else {
                _messages.trySend(error)
            }
            return
        }

        _state.update {
            it.copy(publishing = true, canPublish = false, uploadPercent = if (it.mediaUri != null) 0 else null)
        }
        viewModelScope.launch {
            val result = forumRepo.createPost(
                text = clean,
                tags = current.tags,
                media = current.mediaUri,
                mediaType = current.mediaType,
                onProgress = { percent -> _state.update { it.copy(uploadPercent = percent.coerceIn(0, 100)) } },
            )
            _state.update { it.copy(publishing = false, uploadPercent = null) }
            when (result) {
                is Result.Success -> _created.send(result.data)
                is Result.Failure -> {
                    recompute()
                    _messages.send(result.messageRes)
                }
            }
        }
    }

    private fun recompute() = _state.update { s ->
        val tags = FORUM_TAGS.filter { it in selectedTags || it in typedTags }
        val error = errorRes(ForumLogic.validatePost(text.trim(), s.mediaUri != null)?.name)
        val banned = !authRepo.canWrite()
        s.copy(
            tags = tags,
            banned = banned,
            textError = if (error == R.string.post_create_error_too_long) error else null,
            canPublish = error == null && !s.publishing && !banned,
        )
    }

    /** Maps ForumLogic.PostError (by name, so this file does not depend on where the enum is declared). */
    @StringRes
    private fun errorRes(errorName: String?): Int? = when (errorName) {
        null -> null
        "EMPTY" -> R.string.post_create_error_empty
        else -> R.string.post_create_error_too_long
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(CreatePostViewModel::class.java)) { "Unknown ViewModel ${modelClass.name}" }
            return modelClass.cast(CreatePostViewModel(container))!!
        }
    }
}
