package tn.cruisetunisie

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import tn.cruisetunisie.data.local.AppDatabase
import tn.cruisetunisie.data.local.AppPreferences
import tn.cruisetunisie.data.remote.AuthDataSource
import tn.cruisetunisie.data.remote.FirebaseAvailability
import tn.cruisetunisie.data.remote.FirestoreDataSource
import tn.cruisetunisie.data.repo.AuthRepo
import tn.cruisetunisie.data.repo.UserRepo
import tn.cruisetunisie.data.seed.DemoSeeder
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

    // Remote data sources (Firebase is only touched when configured)
    val firestore: FirestoreDataSource by lazy { FirestoreDataSource(firebase) }
    val authDataSource: AuthDataSource by lazy { AuthDataSource(firebase) }

    // Repositories (lazy: created on first use)
    val authRepo: AuthRepo by lazy { AuthRepo(this) }
    val userRepo: UserRepo by lazy { UserRepo(this) }
    val demoSeeder: DemoSeeder by lazy { DemoSeeder(this) }
}
