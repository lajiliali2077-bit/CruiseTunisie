package tn.cruisetunisie.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

enum class Units { KM, MILES }

/** Snapshot of the user's preferences; defaults = dark theme, 50 km radius, notifications on. */
data class Settings(
    val darkTheme: Boolean = true,
    val ghostMode: Boolean = false,
    val radiusKm: Int = 50,
    val notificationsEnabled: Boolean = true,
    val units: Units = Units.KM,
    val sessionUid: String? = null,
    val sessionRole: String? = null,
    val lastSyncAt: Long = 0L,
)

/** Typed wrapper around DataStore Preferences (asynchronous, Flow-based replacement of SharedPreferences). */
class AppPreferences(context: Context) {

    private val store: DataStore<Preferences> = context.applicationContext.dataStore

    val settings: Flow<Settings> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p ->
            Settings(
                darkTheme = p[DARK_THEME] ?: true,
                ghostMode = p[GHOST_MODE] ?: false,
                radiusKm = p[RADIUS_KM] ?: 50,
                notificationsEnabled = p[NOTIFICATIONS] ?: true,
                units = Units.entries.firstOrNull { it.name == p[UNITS] } ?: Units.KM,
                sessionUid = p[SESSION_UID],
                sessionRole = p[SESSION_ROLE],
                lastSyncAt = p[LAST_SYNC_AT] ?: 0L,
            )
        }

    /** Time of the last successful sync (written by SyncWorker), null when the app never synced. */
    val lastSyncAt: Flow<Long?> = settings
        .map { s -> s.lastSyncAt.takeIf { it > 0L } }
        .distinctUntilChanged()

    suspend fun setDarkTheme(value: Boolean) { store.edit { it[DARK_THEME] = value } }

    suspend fun setGhostMode(value: Boolean) { store.edit { it[GHOST_MODE] = value } }

    suspend fun setRadiusKm(value: Int) { store.edit { it[RADIUS_KM] = value } }

    suspend fun setNotificationsEnabled(value: Boolean) { store.edit { it[NOTIFICATIONS] = value } }

    suspend fun setUnits(value: Units) { store.edit { it[UNITS] = value.name } }

    /** Stores the logged-in user (null uid = logged out: both keys are removed). */
    suspend fun setSession(uid: String?, role: String?) {
        store.edit { p ->
            if (uid == null) {
                p.remove(SESSION_UID)
            } else {
                p[SESSION_UID] = uid
            }
            if (uid == null || role == null) {
                p.remove(SESSION_ROLE)
            } else {
                p[SESSION_ROLE] = role
            }
        }
    }

    suspend fun setLastSyncAt(value: Long) { store.edit { it[LAST_SYNC_AT] = value } }

    private companion object {
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val GHOST_MODE = booleanPreferencesKey("ghost_mode")
        val RADIUS_KM = intPreferencesKey("radius_km")
        val NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        val UNITS = stringPreferencesKey("units")
        val SESSION_UID = stringPreferencesKey("session_uid")
        val SESSION_ROLE = stringPreferencesKey("session_role")
        val LAST_SYNC_AT = longPreferencesKey("last_sync_at")
    }
}
