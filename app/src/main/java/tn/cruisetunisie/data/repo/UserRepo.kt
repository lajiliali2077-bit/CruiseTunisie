package tn.cruisetunisie.data.repo

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.R
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.core.map
import tn.cruisetunisie.core.runCatchingResult
import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.data.local.entities.FriendStatus
import tn.cruisetunisie.data.local.entities.OpType
import tn.cruisetunisie.data.local.entities.UserEntity
import tn.cruisetunisie.data.remote.media.MediaKind
import tn.cruisetunisie.data.remote.mappers.toProfileUpdateMap
import tn.cruisetunisie.data.remote.mappers.toUserEntity
import tn.cruisetunisie.data.remote.runCatchingFirebase
import kotlin.coroutines.cancellation.CancellationException

/** Counters of the profile screen (SPEC §5.5). */
data class ProfileStats(val sortiesJoined: Int, val postsCount: Int, val friendsCount: Int)

/**
 * Profiles. Room is the single source of truth for the UI; writes go to Room first, then to the
 * offline queue (PendingOp) pushed by SyncWorker.
 */
class UserRepo(private val container: AppContainer) {

    private val userDao get() = container.db.userDao()

    fun observeUser(uid: String): Flow<UserEntity?> = userDao.observeById(uid)

    suspend fun refreshUser(uid: String): Result<UserEntity> = withContext(Dispatchers.IO) {
        if (!container.firebase.isConfigured) {
            val local = userDao.getById(uid)
            return@withContext if (local != null) Result.Success(local) else Result.Failure(R.string.error_offline)
        }
        val remote = runCatchingFirebase {
            withTimeout(REMOTE_TIMEOUT_MS) { container.firestore.get("users/$uid") }?.toUserEntity()
        }
        when (remote) {
            is Result.Failure -> remote
            is Result.Success -> {
                val user = remote.data ?: return@withContext Result.Failure(R.string.error_not_found)
                userDao.upsert(user)
                Result.Success(user)
            }
        }
    }

    /**
     * Saves the editable fields (displayName, bio, car, avatar). Role, banned, e-mail and username are
     * kept from the stored profile so the client can never raise its own rights.
     */
    suspend fun updateProfile(user: UserEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val stored = userDao.getById(user.uid)
        if (stored?.banned == true || user.banned || !container.authRepo.canWrite()) {
            return@withContext Result.Failure(R.string.error_banned)
        }
        val base = stored ?: user
        val updated = base.copy(
            displayName = user.displayName.trim(),
            bio = user.bio.trim(),
            carBrand = user.carBrand,
            carModel = user.carModel,
            carYear = user.carYear,
            carColor = user.carColor,
            carPhotoUrl = user.carPhotoUrl,
            avatarUrl = user.avatarUrl,
            updatedAt = System.currentTimeMillis(),
        )
        runCatchingResult(R.string.error_generic) {
            userDao.upsert(updated)
            container.enqueueOp(OpType.UPDATE, "users", updated.uid, updated.toProfileUpdateMap())
        }
    }

    /** Counters shown on the profile (SPEC §5.5), computed from Room so they work offline. */
    fun observeStats(uid: String): Flow<ProfileStats> = combine(
        container.db.eventDao().observeAll().map { events ->
            events.count { it.type == EventType.SORTIE && it.status != EventStatus.CANCELLED && uid in it.participantIds }
        },
        container.db.postDao().observeByAuthor(uid).map { it.size },
        container.db.friendshipDao().observeForUser(uid).map { list -> list.count { it.status == FriendStatus.ACCEPTED } },
    ) { sorties, posts, friends -> ProfileStats(sortiesJoined = sorties, postsCount = posts, friendsCount = friends) }
        .distinctUntilChanged()

    /** Uploads a new avatar (camera or gallery) then saves its URL in the profile. Returns the URL. */
    suspend fun uploadAvatar(uid: String, uri: Uri, onProgress: (Int) -> Unit): Result<String> =
        uploadAndSave(uid, uri, onProgress) { user, url -> user.copy(avatarUrl = url) }

    /** Same for the car photo. */
    suspend fun uploadCarPhoto(uid: String, uri: Uri, onProgress: (Int) -> Unit): Result<String> =
        uploadAndSave(uid, uri, onProgress) { user, url -> user.copy(carPhotoUrl = url) }

    private suspend fun uploadAndSave(
        uid: String,
        uri: Uri,
        onProgress: (Int) -> Unit,
        apply: (UserEntity, String) -> UserEntity,
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!container.authRepo.canWrite()) return@withContext Result.Failure(R.string.error_banned)
        val uploaded = container.mediaStorage.upload(uri, MediaKind.IMAGE, onProgress)
        if (uploaded !is Result.Success) return@withContext uploaded
        val user = userDao.getById(uid) ?: return@withContext Result.Failure(R.string.error_not_found)
        updateProfile(apply(user, uploaded.data)).map { uploaded.data }
    }

    /**
     * Checks Room, then usernames/{username} when online. If the server can't be asked (offline,
     * or not signed in yet), answers true: the sign-up transaction is the final guarantee.
     */
    suspend fun isUsernameAvailable(username: String): Boolean = withContext(Dispatchers.IO) {
        val name = username.trim().lowercase()
        if (name.isEmpty()) return@withContext false
        if (userDao.getByUsername(name) != null) return@withContext false
        if (!container.firebase.isConfigured) return@withContext true
        try {
            withTimeoutOrNull(REMOTE_TIMEOUT_MS) { container.firestore.get("usernames/$name") == null } ?: true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            true
        }
    }

    private companion object {
        const val REMOTE_TIMEOUT_MS = 5_000L
    }
}
