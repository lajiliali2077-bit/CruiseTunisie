package tn.cruisetunisie.data.repo

import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.R
import tn.cruisetunisie.core.LocationAudience
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.data.local.entities.FriendLocationEntity
import tn.cruisetunisie.data.location.LatLngFix
import tn.cruisetunisie.data.remote.mappers.toMap
import tn.cruisetunisie.data.remote.runCatchingFirebase

/**
 * Live positions (SPEC §5.4). Reads: Room only (friend_locations, fed by RemoteListeners from
 * locations where audience array-contains me). Writes: my own document locations/{uid}, with the
 * audience computed by [LocationAudience] (friends ∪ co-members of my groups). My own position is never
 * stored in the Room list: the map draws it from the tracker directly.
 * Ghost mode: nothing is published and my document is deleted, so nobody sees me any more.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LocationRepo(private val container: AppContainer) {

    private val locationDao get() = container.db.friendLocationDao()
    private val friendshipDao get() = container.db.friendshipDao()
    private val groupDao get() = container.db.groupDao()
    private val userDao get() = container.db.userDao()

    /** Positions I am allowed to see (Room), most recent first, never mine. */
    fun observeVisibleLocations(): Flow<List<FriendLocationEntity>> =
        container.authRepo.session.map { it?.uid }.distinctUntilChanged().flatMapLatest { uid ->
            if (uid == null) flowOf(emptyList())
            else locationDao.observeAll().map { list -> list.filter { it.uid != uid } }
        }

    /**
     * Publishes one fix. No-op Success when ghost mode is on, when nobody is signed in or in local mode
     * (Firebase not configured). A banned user cannot write (Failure error_banned).
     */
    suspend fun publish(fix: LatLngFix): Result<Unit> = withContext(Dispatchers.IO) {
        val session = container.authRepo.currentSession.value ?: return@withContext Result.Success(Unit)
        if (container.prefs.settings.first().ghostMode) return@withContext Result.Success(Unit)
        if (!container.authRepo.canWrite()) return@withContext Result.Failure(R.string.error_banned)
        if (!container.firebase.isConfigured) return@withContext Result.Success(Unit)

        val uid = session.uid
        val me = userDao.getById(uid)
        val audience = computeAudience(uid)
        val entity = FriendLocationEntity(
            uid = uid,
            displayName = me?.displayName.orEmpty(),
            avatarUrl = me?.avatarUrl,
            lat = fix.point.lat,
            lng = fix.point.lng,
            speedKmh = fix.speedKmh,
            updatedAt = System.currentTimeMillis(),
        )
        runCatchingFirebase {
            withTimeout(REMOTE_TIMEOUT_MS) {
                container.firestore.db.collection(LOCATIONS).document(uid)
                    .set(entity.toMap(audience), SetOptions.merge())
                    .await()
            }
            Unit
        }
    }

    /** Turns ghost mode on and deletes my published position. The preference is kept even offline. */
    suspend fun goGhost(): Result<Unit> = withContext(Dispatchers.IO) {
        container.prefs.setGhostMode(true)
        val uid = container.authRepo.currentSession.value?.uid
        if (uid == null || !container.firebase.isConfigured) return@withContext Result.Success(Unit)
        runCatchingFirebase {
            withTimeout(REMOTE_TIMEOUT_MS) {
                container.firestore.db.collection(LOCATIONS).document(uid).delete().await()
            }
            Unit
        }
    }

    /** Turns ghost mode off: the next fix is published again. */
    suspend fun leaveGhost() {
        container.prefs.setGhostMode(false)
    }

    /** Friends (ACCEPTED) ∪ co-members of my groups, from Room. */
    private suspend fun computeAudience(uid: String): List<String> {
        val friends = friendshipDao.getAcceptedFor(uid).map { it.otherUid(uid) }
        val groups = groupDao.getAll()
        return LocationAudience.compute(uid, friends, groups)
    }

    private companion object {
        const val LOCATIONS = "locations"
        const val REMOTE_TIMEOUT_MS = 5_000L
    }
}
