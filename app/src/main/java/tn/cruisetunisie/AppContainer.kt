package tn.cruisetunisie

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import tn.cruisetunisie.data.local.AppDatabase
import tn.cruisetunisie.data.local.AppPreferences
import tn.cruisetunisie.data.remote.FirebaseAvailability
import tn.cruisetunisie.notif.NotificationHelper
import tn.cruisetunisie.sync.SyncManager

/**
 * Manual dependency injection: one instance per process, created by [CruiseApp].
 * Fragments reach it through BaseFragment.container.
 */
class AppContainer(context: Context) {

    val appContext: Context = context.applicationContext

    /** Scope for work that must outlive a screen (e.g. writes that finish after navigation). */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val db: AppDatabase = AppDatabase.getInstance(appContext)
    val prefs: AppPreferences = AppPreferences(appContext)
    val firebase: FirebaseAvailability = FirebaseAvailability(appContext)
    val syncManager: SyncManager = SyncManager(appContext, db)
    val notifications: NotificationHelper = NotificationHelper(appContext)

    // Repositories are added here in later phases (lazy)
}
