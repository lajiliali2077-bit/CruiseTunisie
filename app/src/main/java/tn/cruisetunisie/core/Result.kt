package tn.cruisetunisie.core

import androidx.annotation.StringRes
import kotlin.coroutines.cancellation.CancellationException

/** Outcome of a repository operation. Errors carry a French string resource, never raw English text. */
sealed interface Result<out T> {
    data class Success<T>(val data: T) : Result<T>
    data class Failure(@StringRes val messageRes: Int, val cause: Throwable? = null) : Result<Nothing>
}

inline fun <T> Result<T>.onSuccess(action: (T) -> Unit): Result<T> {
    if (this is Result.Success) action(data)
    return this
}

inline fun <T> Result<T>.onFailure(action: (Result.Failure) -> Unit): Result<T> {
    if (this is Result.Failure) action(this)
    return this
}

inline fun <T, R> Result<T>.map(transform: (T) -> R): Result<R> = when (this) {
    is Result.Success -> Result.Success(transform(data))
    is Result.Failure -> this
}

/** Runs [block] and wraps any exception (except coroutine cancellation) into [Result.Failure] with [errorRes]. */
suspend fun <T> runCatchingResult(@StringRes errorRes: Int, block: suspend () -> T): Result<T> =
    try {
        Result.Success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.Failure(errorRes, e)
    }
