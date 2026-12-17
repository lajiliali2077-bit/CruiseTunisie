package tn.cruisetunisie.ui.auth

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import tn.cruisetunisie.data.repo.AuthRepo

enum class SplashDestination { HOME, LOGIN }

/**
 * Decides where the app opens: Home when a session exists (online or offline), Login otherwise.
 * The splash stays at least [MIN_DISPLAY_MS] (no flash) and never more than [MAX_WAIT_MS] (slow network).
 */
class SplashViewModel(private val authRepo: AuthRepo) : ViewModel() {

    private val _destination = MutableStateFlow<SplashDestination?>(null)
    val destination: StateFlow<SplashDestination?> = _destination.asStateFlow()

    init {
        viewModelScope.launch {
            val start = SystemClock.elapsedRealtime()
            val restored = withTimeoutOrNull(MAX_WAIT_MS) { safeRestore() } != null
            // Timeout or network trouble: fall back to the last session kept in DataStore (offline mode, SPEC §5.1).
            val hasSession = restored || withTimeoutOrNull(FALLBACK_WAIT_MS) { authRepo.session.first() } != null
            val elapsed = SystemClock.elapsedRealtime() - start
            if (elapsed < MIN_DISPLAY_MS) delay(MIN_DISPLAY_MS - elapsed)
            _destination.value = if (hasSession) SplashDestination.HOME else SplashDestination.LOGIN
        }
    }

    private suspend fun safeRestore() = try {
        authRepo.restoreSession()
    } catch (e: CancellationException) {
        throw e
    } catch (ignored: Exception) {
        null
    }

    companion object {
        const val MIN_DISPLAY_MS = 900L
        const val MAX_WAIT_MS = 4_000L
        private const val FALLBACK_WAIT_MS = 500L
    }
}
