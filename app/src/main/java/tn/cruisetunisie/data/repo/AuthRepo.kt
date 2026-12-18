package tn.cruisetunisie.data.repo

import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.BuildConfig
import tn.cruisetunisie.R
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.core.RolePolicy
import tn.cruisetunisie.data.local.entities.Role
import tn.cruisetunisie.data.local.entities.UserEntity
import tn.cruisetunisie.data.remote.UsernameTakenException
import tn.cruisetunisie.data.remote.mappers.toMap
import tn.cruisetunisie.data.remote.mappers.toUserEntity
import tn.cruisetunisie.data.remote.runCatchingFirebase
import tn.cruisetunisie.service.CruiseForegroundService
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

/** The logged-in user as the UI needs it (role for the admin menu, banned = read-only). */
data class Session(val uid: String, val role: Role, val banned: Boolean)

/** Data typed in the sign-up screen (validated by the UI with Validators before calling signup). */
data class SignupForm(
    val username: String,
    val displayName: String,
    val email: String,
    val password: String,
    val carBrand: String?,
    val carModel: String?,
    val carYear: Int?,
    val carColor: String?,
)

/**
 * Authentication and session (SPEC §5.1). With Firebase: FirebaseAuth + users/{uid} + usernames/{username}.
 * Without Firebase (local mode): Room only, no password check (documented limitation).
 * The session (uid + role) is kept in DataStore so the app opens offline on the last account.
 */
class AuthRepo(private val container: AppContainer) {

    private val userDao get() = container.db.userDao()
    private val auth get() = container.authDataSource
    private val isRemote: Boolean get() = container.firebase.isConfigured

    @OptIn(ExperimentalCoroutinesApi::class)
    val session: Flow<Session?> = container.prefs.settings
        .map { it.sessionUid to it.sessionRole }
        .distinctUntilChanged()
        .flatMapLatest { (uid, roleName) ->
            if (uid == null) {
                flowOf(null)
            } else {
                userDao.observeById(uid).map { user ->
                    Session(
                        uid = uid,
                        role = user?.role ?: Role.entries.firstOrNull { it.name == roleName } ?: Role.MEMBER,
                        banned = user?.banned ?: false,
                    )
                }
            }
        }
        .distinctUntilChanged()

    /** Latest session, kept hot for synchronous checks such as [canWrite]. */
    val currentSession: StateFlow<Session?> = session.stateIn(container.appScope, SharingStarted.Eagerly, null)

    /** False when the current user is banned (read-only). */
    fun canWrite(): Boolean = RolePolicy.canWrite(currentSession.value?.banned == true)

    /** Called by the splash screen: returns the stored user, refreshed from Firestore when online. */
    suspend fun restoreSession(): UserEntity? = withContext(Dispatchers.IO) {
        val uid = if (isRemote) auth.currentUid else container.prefs.settings.first().sessionUid
        if (uid == null) return@withContext null
        var user = userDao.getById(uid)
        if (isRemote) {
            val fresh = fetchRemoteUser(uid)
            if (fresh != null) {
                userDao.upsert(fresh)
                user = fresh
            }
        }
        if (user != null) saveSession(user)
        user
    }

    suspend fun login(email: String, password: String): Result<UserEntity> = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim()
        if (!isRemote) {
            val local = findLocalByEmail(cleanEmail)
                ?: return@withContext Result.Failure(R.string.error_invalid_credentials)
            saveSession(local)
            return@withContext Result.Success(local)
        }
        runCatchingFirebase {
            val uid = auth.signIn(cleanEmail, password)
            val user = container.firestore.get("users/$uid")?.toUserEntity()
                ?: userDao.getById(uid)
                ?: error("profile missing")
            userDao.upsert(user)
            saveSession(user)
            user
        }
    }

    suspend fun signup(form: SignupForm): Result<UserEntity> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val email = form.email.trim()
        val username = form.username.trim().lowercase()
        if (!isRemote) {
            if (userDao.getByUsername(username) != null) {
                return@withContext Result.Failure(R.string.error_username_taken)
            }
            if (findLocalByEmail(email) != null) {
                return@withContext Result.Failure(R.string.error_email_in_use)
            }
            val user = form.toUser("local_" + UUID.randomUUID().toString(), username, email, now)
            userDao.upsert(user)
            saveSession(user)
            return@withContext Result.Success(user)
        }
        runCatchingFirebase {
            val uid = auth.createUser(email, form.password)
            val user = form.toUser(uid, username, email, now)
            try {
                createRemoteProfile(user)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Roll back the Auth account so the e-mail can be used again.
                try { auth.deleteCurrentUser() } catch (_: Exception) { auth.signOut() }
                throw e
            }
            userDao.upsert(user)
            saveSession(user)
            user
        }
    }

    /** Demo buttons: signs in (or creates on first use) the demo member/admin account, then seeds demo data. */
    suspend fun loginDemo(admin: Boolean): Result<UserEntity> = withContext(Dispatchers.IO) {
        val email = if (admin) BuildConfig.DEMO_ADMIN_EMAIL else BuildConfig.DEMO_MEMBER_EMAIL
        val password = BuildConfig.DEMO_PASSWORD
        val now = System.currentTimeMillis()
        val result: Result<UserEntity> = if (!isRemote) {
            val uid = if (admin) LOCAL_ADMIN_UID else LOCAL_MEMBER_UID
            val user = userDao.getById(uid) ?: demoUser(uid, admin, email, now).also { userDao.upsert(it) }
            Result.Success(user)
        } else {
            runCatchingFirebase {
                val uid = signInOrCreate(email, password)
                val remote = container.firestore.get("users/$uid")?.toUserEntity()
                val user = remote ?: createDemoProfile(demoUser(uid, admin, email, now))
                userDao.upsert(user)
                user
            }
        }
        if (result is Result.Success) {
            saveSession(result.data)
            try {
                container.demoSeeder.seedIfNeeded(result.data)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Demo data is a bonus: a seeding failure must not block the login.
            }
        }
        result
    }

    suspend fun logout(): Unit = withContext(Dispatchers.IO) {
        // The ongoing sortie belongs to this account: stop its location tracking before signing out.
        CruiseForegroundService.stop(container.appContext)
        container.remoteListeners.stop() // detach before signing out (no PERMISSION_DENIED callbacks)
        auth.signOut()
        container.prefs.setSession(null, null)
        container.db.clearUserData()
    }

    // ---------------------------------------------------------------- helpers

    /** Every successful login / signup / demo login / restore goes through here: also starts the listeners. */
    private suspend fun saveSession(user: UserEntity) {
        container.prefs.setSession(user.uid, user.role.name)
        container.remoteListeners.start(user.uid)
    }

    private suspend fun findLocalByEmail(email: String): UserEntity? =
        userDao.observeAll().first().firstOrNull { it.email.equals(email, ignoreCase = true) }

    /** Returns null when offline or on any error (restore must never fail because of the network). */
    private suspend fun fetchRemoteUser(uid: String): UserEntity? = try {
        withTimeoutOrNull(REMOTE_TIMEOUT_MS) { container.firestore.get("users/$uid")?.toUserEntity() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun signInOrCreate(email: String, password: String): String = try {
        auth.signIn(email, password)
    } catch (_: FirebaseAuthInvalidUserException) {
        auth.createUser(email, password)
    } catch (e: FirebaseAuthInvalidCredentialsException) {
        // With e-mail enumeration protection an unknown account also gives "invalid credentials".
        try {
            auth.createUser(email, password)
        } catch (_: FirebaseAuthUserCollisionException) {
            throw e
        }
    }

    /**
     * Reserves usernames/{username} and creates users/{uid} in ONE transaction: two users can never
     * get the same username (Firestore has no unique constraint).
     */
    private suspend fun createRemoteProfile(user: UserEntity) {
        val db = container.firestore.db
        val usernameRef = db.collection("usernames").document(user.username)
        val userRef = db.collection("users").document(user.uid)
        try {
            db.runTransaction<Unit> { tx ->
                val existing = tx.get(usernameRef)
                if (existing.exists() && existing.getString("uid") != user.uid) throw UsernameTakenException()
                tx.set(usernameRef, mapOf("uid" to user.uid))
                tx.set(userRef, user.toMap() + ("groupIds" to emptyList<String>()))
                Unit
            }.await()
        } catch (e: Exception) {
            if (e.hasCause<UsernameTakenException>()) throw UsernameTakenException()
            throw e
        }
    }

    /** Demo profile; if the fixed username was left behind by an older account, add a short suffix. */
    private suspend fun createDemoProfile(user: UserEntity): UserEntity = try {
        createRemoteProfile(user)
        user
    } catch (_: UsernameTakenException) {
        val alt = user.copy(username = "${user.username}_${user.uid.take(4).lowercase()}")
        createRemoteProfile(alt)
        alt
    }

    private fun SignupForm.toUser(uid: String, username: String, email: String, now: Long) = UserEntity(
        uid = uid,
        username = username,
        displayName = displayName.trim(),
        email = email,
        role = RolePolicy.roleForEmail(email, BuildConfig.DEMO_ADMIN_EMAIL),
        carBrand = carBrand?.trim()?.takeIf { it.isNotEmpty() },
        carModel = carModel?.trim()?.takeIf { it.isNotEmpty() },
        carYear = carYear,
        carColor = carColor?.trim()?.takeIf { it.isNotEmpty() },
        createdAt = now,
        updatedAt = now,
    )

    private fun demoUser(uid: String, admin: Boolean, email: String, now: Long) = UserEntity(
        uid = uid,
        username = if (admin) "admin_demo" else "membre_demo",
        displayName = if (admin) "Admin Cruise" else "Membre Démo",
        email = email,
        role = RolePolicy.roleForEmail(email, BuildConfig.DEMO_ADMIN_EMAIL),
        bio = if (admin) "Modérateur de la communauté Cruise Tunisie." else "Passionné de sorties autour de Tunis.",
        carBrand = if (admin) "BMW" else "Volkswagen",
        carModel = if (admin) "M3" else "Golf 7 GTI",
        carYear = if (admin) 2020 else 2018,
        carColor = if (admin) "Bleu" else "Blanc",
        createdAt = now,
        updatedAt = now,
    )

    private inline fun <reified T : Throwable> Throwable.hasCause(): Boolean {
        var current: Throwable? = this
        var depth = 0
        while (current != null && depth < 8) {
            if (current is T) return true
            current = current.cause
            depth++
        }
        return false
    }

    companion object {
        const val LOCAL_MEMBER_UID = "local_membre_demo"
        const val LOCAL_ADMIN_UID = "local_admin_demo"
        private const val REMOTE_TIMEOUT_MS = 5_000L
    }
}
