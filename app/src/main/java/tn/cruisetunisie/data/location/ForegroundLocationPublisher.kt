package tn.cruisetunisie.data.location

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.service.CruiseForegroundService

/**
 * Shares my position every 60 s while the APP is in the foreground (SPEC §5.4), whatever the
 * visible screen. Driven by [ProcessLifecycleOwner] (STARTED = at least one activity visible);
 * location updates stop as soon as the app goes to the background. The decision is
 * [LocationPublishPolicy.shouldPublish]; failures (offline, rules) are silent, the next fix retries.
 */
class ForegroundLocationPublisher(private val container: AppContainer) {

    private val permissionTick = MutableStateFlow(0)
    private var job: Job? = null

    /** Called by screens right after the user grants (or refuses) the location permission. */
    fun onPermissionChanged() {
        permissionTick.update { it + 1 }
    }

    /** Starts once for the process lifetime (CruiseApp.onCreate). */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        if (job != null) return
        val appContext = container.appContext
        val foreground: Flow<Boolean> = ProcessLifecycleOwner.get().lifecycle.currentStateFlow
            .map { it.isAtLeast(Lifecycle.State.STARTED) }
            .distinctUntilChanged()
        // Re-checked each time the app comes back (permission may change in the system settings).
        val permission: Flow<Boolean> = combine(foreground, permissionTick) { fg, _ ->
            fg && LastKnownLocation.hasPermission(appContext)
        }
        val ghost: Flow<Boolean> = container.prefs.settings.map { it.ghostMode }
        val sortie: Flow<Boolean> = CruiseForegroundService.session.map { it != null }

        job = container.appScope.launch(Dispatchers.Main) {
            combine(foreground, container.authRepo.session, permission, ghost, sortie) { fg, s, perm, gh, so ->
                LocationPublishPolicy.shouldPublish(
                    appInForeground = fg,
                    hasSession = s != null,
                    permissionGranted = perm,
                    ghostMode = gh,
                    banned = s?.banned == true,
                    sortieTracking = so,
                )
            }
                .distinctUntilChanged()
                .flatMapLatest { active ->
                    if (active) container.locationTracker.updates(LocationPublishPolicy.FOREGROUND_INTERVAL_MS)
                    else emptyFlow<LatLngFix>()
                }
                .collect { fix -> container.locationRepo.publish(fix) }
        }
    }
}
