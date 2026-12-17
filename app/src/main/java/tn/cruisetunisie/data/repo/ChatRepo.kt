package tn.cruisetunisie.data.repo

import android.net.Uri
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.R
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.data.local.entities.MessageEntity
import tn.cruisetunisie.data.local.entities.OpType
import tn.cruisetunisie.data.remote.FirebaseErrors
import tn.cruisetunisie.data.remote.media.MediaKind
import tn.cruisetunisie.data.remote.mappers.toMap
import java.io.File
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

/**
 * Group chat (SPEC §5.2): text, photo and voice messages in groups/{gid}/messages.
 * Reading: Room, fed in real time by the snapshot listener of RemoteListeners (last 100 messages).
 * Sending: Room first (the bubble appears at once), then a direct Firestore write; without network the
 * message goes to the offline queue (PendingOp) and SyncWorker sends it later. Refused by the rules:
 * the bubble is removed and a French error is returned.
 */
class ChatRepo(private val container: AppContainer) {

    private val messageDao get() = container.db.messageDao()
    private val userDao get() = container.db.userDao()

    /** Oldest first: the chat list scrolls to the bottom. */
    fun observeMessages(gid: String): Flow<List<MessageEntity>> = messageDao.observeByGroup(gid)

    suspend fun sendText(gid: String, text: String): Result<Unit> = withContext(Dispatchers.IO) {
        val clean = text.trim()
        if (clean.isEmpty()) return@withContext Result.Failure(R.string.chat_error_empty_message)
        send(gid, text = clean)
    }

    /** Uploads the photo, then sends a message carrying its URL. */
    suspend fun sendImage(gid: String, uri: Uri, onProgress: (Int) -> Unit): Result<Unit> =
        withContext(Dispatchers.IO) {
            checkCanSend()?.let { return@withContext it }
            when (val up = container.mediaStorage.upload(uri, MediaKind.IMAGE, onProgress)) {
                is Result.Success -> send(gid, imageUrl = up.data)
                is Result.Failure -> up
            }
        }

    /**
     * Uploads a voice note recorded with MediaRecorder, then sends it. A note shorter than half a second is
     * refused (accidental tap). [durationMs] is not stored: the data
     * model (SPEC §4) has no duration field, the player reads it from the file when it is prepared.
     */
    suspend fun sendAudio(gid: String, file: File, durationMs: Long, onProgress: (Int) -> Unit): Result<Unit> =
        withContext(Dispatchers.IO) {
            checkCanSend()?.let { return@withContext it }
            if (durationMs < MIN_AUDIO_MS) return@withContext Result.Failure(R.string.chat_error_audio_too_short)
            when (val up = container.mediaStorage.upload(Uri.fromFile(file), MediaKind.AUDIO, onProgress)) {
                is Result.Success -> send(gid, audioUrl = up.data)
                is Result.Failure -> up
            }
        }

    // ---------------------------------------------------------------- internals

    private fun checkCanSend(): Result.Failure? = when {
        !container.authRepo.canWrite() -> Result.Failure(R.string.error_banned)
        container.authRepo.currentSession.value == null -> Result.Failure(R.string.error_permission_denied)
        else -> null
    }

    private suspend fun send(
        gid: String,
        text: String? = null,
        imageUrl: String? = null,
        audioUrl: String? = null,
    ): Result<Unit> {
        checkCanSend()?.let { return it }
        val uid = container.authRepo.currentSession.value?.uid ?: return Result.Failure(R.string.error_permission_denied)
        val online = container.firebase.isConfigured
        val collection = "groups/$gid/messages"
        val id = if (online) container.firestore.db.collection(collection).document().id else UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val message = MessageEntity(
            id = id,
            groupId = gid,
            senderId = uid,
            senderName = userDao.getById(uid)?.displayName.orEmpty(),
            text = text,
            audioUrl = audioUrl,
            imageUrl = imageUrl,
            createdAt = now,
            updatedAt = now,
        )
        messageDao.upsert(message)
        if (!online) return Result.Success(Unit)

        val data = message.toMap()
        return try {
            withTimeout(REMOTE_TIMEOUT_MS) { container.firestore.set("$collection/$id", data, merge = false) }
            Result.Success(Unit)
        } catch (_: TimeoutCancellationException) {
            container.enqueueOp(OpType.CREATE, collection, id, data)
            Result.Success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.UNAVAILABLE) {
                container.enqueueOp(OpType.CREATE, collection, id, data)
                Result.Success(Unit)
            } else {
                messageDao.delete(id)
                Result.Failure(FirebaseErrors.messageFor(e), e)
            }
        } catch (_: Exception) {
            container.enqueueOp(OpType.CREATE, collection, id, data)
            Result.Success(Unit)
        }
    }

    private companion object {
        const val REMOTE_TIMEOUT_MS = 5_000L
        const val MIN_AUDIO_MS = 500L
    }
}
