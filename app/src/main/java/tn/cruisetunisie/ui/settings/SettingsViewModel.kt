package tn.cruisetunisie.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.data.local.AppPreferences
import tn.cruisetunisie.data.local.Settings
import tn.cruisetunisie.data.local.Units

/**
 * Preferences screen (SPEC §5.5). DataStore is the single source of truth: the screen renders [settings]
 * and every change is written back. Writes run in the application scope so that a theme switch (which
 * recreates the activity) or leaving the screen never cancels a write half-way.
 */
class SettingsViewModel(
    private val prefs: AppPreferences,
    private val writeScope: CoroutineScope,
) : ViewModel() {

    /** null until DataStore has answered once (the screen then binds its controls). */
    val settings: StateFlow<Settings?> = prefs.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    fun setDarkTheme(value: Boolean) = write { prefs.setDarkTheme(value) }

    fun setGhostMode(value: Boolean) = write { prefs.setGhostMode(value) }

    fun setRadiusKm(value: Int) = write { prefs.setRadiusKm(DistanceFormat.snapRadius(value)) }

    fun setNotificationsEnabled(value: Boolean) = write { prefs.setNotificationsEnabled(value) }

    fun setUnits(value: Units) = write { prefs.setUnits(value) }

    private fun write(block: suspend () -> Unit) {
        writeScope.launch { block() }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        fun factory(container: AppContainer) = viewModelFactory {
            initializer { SettingsViewModel(container.prefs, container.appScope) }
        }
    }
}
