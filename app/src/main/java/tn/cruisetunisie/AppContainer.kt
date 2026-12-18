package tn.cruisetunisie

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import tn.cruisetunisie.data.local.AppDatabase
import tn.cruisetunisie.data.local.AppPreferences
import tn.cruisetunisie.data.location.ForegroundLocationPublisher
import tn.cruisetunisie.data.location.LocationTracker
import tn.cruisetunisie.data.remote.AuthDataSource
import tn.cruisetunisie.data.remote.FirebaseAvailability
import tn.cruisetunisie.data.remote.FirestoreDataSource
import tn.cruisetunisie.data.remote.OsrmApi
import tn.cruisetunisie.data.remote.media.CloudinaryMediaStorage
import tn.cruisetunisie.data.remote.media.LocalMediaStorage
import tn.cruisetunisie.data.remote.media.MediaStorage
import tn.cruisetunisie.data.repo.AdminRepo
import tn.cruisetunisie.data.repo.AuthRepo
import tn.cruisetunisie.data.repo.ChatRepo
import tn.cruisetunisie.data.repo.EventRepo
import tn.cruisetunisie.data.repo.ForumRepo
import tn.cruisetunisie.data.repo.FriendRepo
import tn.cruisetunisie.data.repo.GroupRepo
import tn.cruisetunisie.data.repo.LocationRepo
import tn.cruisetunisie.data.repo.UserRepo
import tn.cruisetunisie.data.seed.DemoSeeder
import tn.cruisetunisie.data.sync.SyncStatusRepo
import tn.cruisetunisie.notif.NotificationHelper
import tn.cruisetunisie.sync.RemoteListeners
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

    /** OSRM road routing (public demo server, no key). */
    val osrmApi: OsrmApi by lazy { OsrmApi() }

    /** Live GPS fixes (fused provider), collected by the map and the ongoing sortie screens. */
    val locationTracker: LocationTracker by lazy { LocationTracker(appContext) }

    /** Shares my position every 60 s while the app is in the foreground (SPEC §5.4), started by CruiseApp. */
    val locationPublisher: ForegroundLocationPublisher by lazy { ForegroundLocationPublisher(this) }

    /** Snapshot listeners Firestore -> Room, started at login and stopped at logout. */
    val remoteListeners: RemoteListeners by lazy { RemoteListeners(this) }

    /** Cloudinary when both keys are set in local.properties, else a private local copy (offline demo). */
    val mediaStorage: MediaStorage by lazy {
        val cloud = BuildConfig.CLOUDINARY_CLOUD_NAME
        val preset = BuildConfig.CLOUDINARY_UPLOAD_PRESET
        if (cloud.isNotBlank() && preset.isNotBlank()) CloudinaryMediaStorage(appContext, cloud, preset)
        else LocalMediaStorage(appContext)
    }

    // Repositories (lazy: created on first use)
    val authRepo: AuthRepo by lazy { AuthRepo(this) }
    val userRepo: UserRepo by lazy { UserRepo(this) }
    val friendRepo: FriendRepo by lazy { FriendRepo(this) }
    val groupRepo: GroupRepo by lazy { GroupRepo(this) }
    val chatRepo: ChatRepo by lazy { ChatRepo(this) }
    val eventRepo: EventRepo by lazy { EventRepo(this) }
    val locationRepo: LocationRepo by lazy { LocationRepo(this) }
    val forumRepo: ForumRepo by lazy { ForumRepo(this) }
    val adminRepo: AdminRepo by lazy { AdminRepo(this) }
    val demoSeeder: DemoSeeder by lazy { DemoSeeder(this) }

    /** Sync indicator of the profile: pending ops, last sync, « Synchroniser maintenant ». */
    val syncStatus: SyncStatusRepo by lazy { SyncStatusRepo(this) }
}
