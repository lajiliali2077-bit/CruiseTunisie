package tn.cruisetunisie.data.remote

import androidx.annotation.StringRes
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.TimeoutCancellationException
import tn.cruisetunisie.R
import tn.cruisetunisie.core.Result
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/** Username already reserved in usernames/{username}. */
class UsernameTakenException : Exception("username taken")

/** The current user is banned: read-only. */
class BannedException : Exception("banned")

/** Firebase is not configured (no google-services.json): local mode. */
class FirebaseNotConfiguredException : Exception("firebase not configured")

/** Maps any Firebase / network exception to a French string resource (never shows raw English). */
object FirebaseErrors {

    @StringRes
    fun messageFor(e: Throwable?): Int = when (e) {
        null -> R.string.error_generic
        is UsernameTakenException -> R.string.error_username_taken
        is BannedException -> R.string.error_banned
        is FirebaseNotConfiguredException -> R.string.error_offline
        is FirebaseAuthWeakPasswordException -> R.string.error_weak_password
        is FirebaseAuthUserCollisionException -> R.string.error_email_in_use
        is FirebaseAuthInvalidUserException ->
            if (e.errorCode == "ERROR_USER_DISABLED") R.string.error_user_disabled
            else R.string.error_invalid_credentials
        is FirebaseAuthInvalidCredentialsException -> R.string.error_invalid_credentials
        is FirebaseTooManyRequestsException -> R.string.error_too_many_requests
        is FirebaseNetworkException, is IOException, is TimeoutCancellationException -> R.string.error_network
        is FirebaseFirestoreException -> when (e.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED,
            FirebaseFirestoreException.Code.UNAUTHENTICATED -> R.string.error_permission_denied
            FirebaseFirestoreException.Code.UNAVAILABLE,
            FirebaseFirestoreException.Code.DEADLINE_EXCEEDED -> R.string.error_network
            FirebaseFirestoreException.Code.NOT_FOUND -> R.string.error_not_found
            FirebaseFirestoreException.Code.ALREADY_EXISTS -> R.string.error_username_taken
            FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED -> R.string.error_too_many_requests
            else -> R.string.error_generic
        }
        else -> if (e.cause != null && e.cause !== e) messageFor(e.cause) else R.string.error_generic
    }
}

/** Like runCatchingResult, but picks the French message from the exception through [FirebaseErrors]. */
suspend fun <T> runCatchingFirebase(block: suspend () -> T): Result<T> =
    try {
        Result.Success(block())
    } catch (e: TimeoutCancellationException) {
        Result.Failure(R.string.error_network, e)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.Failure(FirebaseErrors.messageFor(e), e)
    }
