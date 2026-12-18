package tn.cruisetunisie.data.sync

import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.sync.SyncManager
import kotlin.coroutines.cancellation.CancellationException

/**
 * Read model of the sync indicator shown in the profile (SPEC §5.8): pending operations, last successful
 * sync, sync in progress, and the « Synchroniser maintenant » action.
 */
class SyncStatusRepo(private val container: AppContainer) {

    private val workManager = WorkManager.getInstance(container.appContext)

    /** Local changes not yet acknowledged by the server. */
    val pendingCount: Flow<Int> = container.syncManager.pendingCount.distinctUntilChanged()

    /** Time of the last full sync (written by SyncWorker), null if never synced. */
    val lastSyncAt: Flow<Long?> = container.prefs.lastSyncAt

    /** True while the one-time sync work is RUNNING, or ENQUEUED (waiting for the network or its backoff). */
    val isSyncing: Flow<Boolean> = combine(
        workManager.getWorkInfosForUniqueWorkFlow(SyncManager.WORK_SYNC_NOW),
        workManager.getWorkInfosForUniqueWorkFlow(SyncManager.WORK_SYNC_PERIODIC),
    ) { now, periodic ->
        now.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED } ||
            periodic.any { it.state == WorkInfo.State.RUNNING }
    }.distinctUntilChanged()

    /** Pushes the queue now and pulls fresh events and posts (best effort, errors ignored). */
    fun syncNow() {
        container.syncManager.syncNow()
        container.appScope.launch {
            refreshQuietly { container.eventRepo.refresh() }
            refreshQuietly { container.forumRepo.refresh() }
        }
    }

    private suspend fun refreshQuietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Offline or refused: the snapshot listeners will catch up later.
        }
    }
}
