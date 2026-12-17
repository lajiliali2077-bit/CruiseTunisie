package tn.cruisetunisie.data.remote

import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.tasks.await

/** Thin wrapper around FirebaseAuth; only touched when Firebase is configured. */
class AuthDataSource(private val firebase: FirebaseAvailability) {

    private val auth: FirebaseAuth by lazy { FirebaseAuth.getInstance() }

    private fun checked(): FirebaseAuth {
        if (!firebase.isConfigured) throw FirebaseNotConfiguredException()
        return auth
    }

    /** Uid of the signed-in Firebase user, or null (also null in local mode). */
    val currentUid: String?
        get() = if (firebase.isConfigured) runCatching { auth.currentUser?.uid }.getOrNull() else null

    suspend fun signIn(email: String, password: String): String {
        val result = checked().signInWithEmailAndPassword(email, password).await()
        return requireNotNull(result.user?.uid)
    }

    suspend fun createUser(email: String, password: String): String {
        val result = checked().createUserWithEmailAndPassword(email, password).await()
        return requireNotNull(result.user?.uid)
    }

    /** Rollback helper: deletes the account just created (e.g. username already taken). */
    suspend fun deleteCurrentUser() {
        checked().currentUser?.delete()?.await()
    }

    fun signOut() {
        if (firebase.isConfigured) runCatching { auth.signOut() }
    }
}
