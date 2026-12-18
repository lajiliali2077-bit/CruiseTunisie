package tn.cruisetunisie

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import java.util.Locale
import tn.cruisetunisie.notif.NotificationRouter

/**
 * Point d'entrée de l'application : crée le conteneur de dépendances (injection manuelle),
 * configure osmdroid, les canaux de notification, le thème et la synchronisation périodique.
 */
class CruiseApp : Application() {

    lateinit var container: AppContainer

    override fun onCreate() {
        super.onCreate()
        // Dark theme is the default: apply it before any Activity is created.
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
        // Default formats (dates, numbers) in French whatever the phone language (SPEC §1).
        Locale.setDefault(Locale.FRANCE)

        container = AppContainer(this)

        // osmdroid requires a user agent identifying the app (OSM tile usage policy).
        Configuration.getInstance().apply {
            load(this@CruiseApp, getSharedPreferences(OSMDROID_PREFS, Context.MODE_PRIVATE))
            userAgentValue = BuildConfig.APPLICATION_ID
        }

        container.notifications.createChannels()
        observeThemePreference()
        container.syncManager.schedulePeriodic()
        // Phase 9: message / friend request notifications and event reminders (SPEC §5.9).
        NotificationRouter.install(container)
        // Remote layer and position sharing follow the stored session, not the splash screen:
        // they also run when the system recreates the app after process death (no splash then).
        observeSessionForListeners()
        container.locationPublisher.start()
    }

    /**
     * Attaches the Firestore listeners whenever a session is stored (start() is idempotent for the
     * same uid, so login / restore calling it too is harmless) and detaches them when it is cleared.
     */
    private fun observeSessionForListeners() {
        container.appScope.launch {
            container.prefs.settings
                .map { it.sessionUid }
                .distinctUntilChanged()
                .collect { uid ->
                    if (uid == null) {
                        container.remoteListeners.stop()
                    } else if (!container.firebase.isConfigured || container.authDataSource.currentUid == uid) {
                        // With Firebase, only while FirebaseAuth still holds that account (else the rules refuse).
                        container.remoteListeners.start(uid)
                    }
                }
        }
    }

    /** Follows the "dark theme" preference for the whole lifetime of the process (main thread). */
    private fun observeThemePreference() {
        ProcessLifecycleOwner.get().lifecycleScope.launch {
            container.prefs.settings
                .map { it.darkTheme }
                .distinctUntilChanged()
                .collect { dark ->
                    val mode = if (dark) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
                    if (AppCompatDelegate.getDefaultNightMode() != mode) {
                        AppCompatDelegate.setDefaultNightMode(mode)
                    }
                }
        }
    }

    private companion object {
        const val OSMDROID_PREFS = "osmdroid"
    }
}
