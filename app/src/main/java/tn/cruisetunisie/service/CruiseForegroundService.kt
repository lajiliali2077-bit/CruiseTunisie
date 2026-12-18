package tn.cruisetunisie.service

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import tn.cruisetunisie.CruiseApp
import tn.cruisetunisie.MainActivity
import tn.cruisetunisie.R
import tn.cruisetunisie.core.LatLng
import tn.cruisetunisie.core.SortieProgress
import tn.cruisetunisie.core.Stop
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.location.LastKnownLocation
import tn.cruisetunisie.notif.NotificationHelper

/**
 * Ongoing sortie (SPEC §5.3): location foreground service (type "location").
 * Every 10 s it publishes my position (LocationRepo, skipped in ghost mode), detects the stops
 * reached at < 300 m (SortieProgress), notifies each new stop and exposes the session through
 * [session] for the live screen. The ongoing notification shows the elapsed time with the system
 * chronometer (no extra wake-up) and a « Terminer » action.
 */
class CruiseForegroundService : LifecycleService() {

    /** Live state of the tracking session, observed by OngoingSortieFragment. */
    data class SortieSession(
        val eventId: String,
        val startedAtMs: Long,
        val reached: Set<Int>,
        val total: Int,
        val lastFix: LatLng?,
    )

    private val container by lazy { (application as CruiseApp).container }

    private var trackingJob: Job? = null
    private var sessionJob: Job? = null
    private var event: EventEntity? = null
    private var stops: List<Stop> = emptyList()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) {
            endSession()
            return START_NOT_STICKY
        }
        val eventId = intent?.getStringExtra(EXTRA_EVENT_ID)
        if (eventId.isNullOrBlank()) {
            endSession()
            return START_NOT_STICKY
        }

        val current = _session.value
        if (current?.eventId != eventId) {
            event = null
            stops = emptyList()
        }
        val startedAt = if (current?.eventId == eventId) current.startedAtMs else System.currentTimeMillis()
        if (!enterForeground(eventId, startedAt)) return START_NOT_STICKY
        watchSession()
        if (current?.eventId == eventId && trackingJob?.isActive == true) return START_NOT_STICKY

        trackingJob?.cancel()
        _session.value = SortieSession(eventId, startedAt, emptySet(), 0, null)
        trackingJob = lifecycleScope.launch { track(eventId) }
        // Not restarted by the system after a kill: the user starts the tracking again from the screen.
        return START_NOT_STICKY
    }

    /**
     * The tracking belongs to the account that started it: it ends on logout (session null) or when
     * another account signs in. Started only after startForeground() (stopping earlier would crash).
     */
    private fun watchSession() {
        if (sessionJob?.isActive == true) return
        sessionJob = lifecycleScope.launch {
            var owner: String? = null
            container.authRepo.session.map { it?.uid }.distinctUntilChanged().collect { uid ->
                if (uid == null || (owner != null && uid != owner)) {
                    endSession()
                } else {
                    owner = uid
                }
            }
        }
    }

    override fun onDestroy() {
        sessionJob?.cancel()
        trackingJob?.cancel()
        _session.value = null
        super.onDestroy()
    }

    /** startForeground() must run within seconds of startForegroundService(); false = stopped. */
    private fun enterForeground(eventId: String, startedAt: Long): Boolean {
        if (!LastKnownLocation.hasPermission(this)) {
            Log.w(TAG, "No location permission: ongoing sortie tracking not started")
        }
        return try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                0
            }
            ServiceCompat.startForeground(this, ONGOING_NOTIFICATION_ID, buildNotification(eventId, startedAt), type)
            if (!LastKnownLocation.hasPermission(this)) {
                endSession()
                false
            } else {
                true
            }
        } catch (e: SecurityException) {
            // Location permission missing or revoked (API 34+ refuses the location type).
            Log.w(TAG, "Foreground service refused", e)
            endSession()
            false
        } catch (e: IllegalStateException) {
            // ForegroundServiceStartNotAllowedException (API 31+): started from the background.
            Log.w(TAG, "Foreground service not allowed", e)
            endSession()
            false
        }
    }

    private suspend fun track(eventId: String) {
        val eventJob = lifecycleScope.launch {
            container.eventRepo.observeEvent(eventId).collect { e ->
                if (e == null) return@collect
                event = e
                stops = SortieProgress.stopsOf(e)
                _session.value = _session.value?.copy(total = stops.size)
                refreshNotification()
                // The organizer ended or cancelled the sortie: tracking stops for everyone.
                if (e.status == EventStatus.DONE || e.status == EventStatus.CANCELLED) endSession()
            }
        }
        try {
            container.locationTracker.updates(INTERVAL_MS).collect { fix ->
                val before = _session.value ?: return@collect
                val after = SortieProgress.update(before.reached, stops, fix.point)
                _session.value = before.copy(reached = after, total = stops.size, lastFix = fix.point)
                SortieProgress.newlyReached(before.reached, after).forEach { notifyStop(eventId, it, after.size) }
                if (after != before.reached) refreshNotification()
                // Banned users can't write (rules refuse it too): progress stays local.
                if (container.authRepo.canWrite()) container.locationRepo.publish(fix)
            }
        } finally {
            eventJob.cancel()
        }
    }

    private fun notifyStop(eventId: String, index: Int, reachedCount: Int) {
        val stop = stops.getOrNull(index) ?: return
        val progress = resources.getQuantityString(R.plurals.sortie_progress_steps, reachedCount, reachedCount, stops.size)
        container.notifications.notify(
            id = STOP_NOTIFICATION_BASE + index,
            channel = NotificationHelper.CHANNEL_SORTIES,
            title = R.string.sortie_notif_stop_title,
            text = getString(R.string.sortie_notif_stop_text, stop.label, progress),
            deepLink = deepLink(eventId),
        )
    }

    private fun refreshNotification() {
        val s = _session.value ?: return
        val manager = NotificationManagerCompat.from(this)
        if (!manager.areNotificationsEnabled()) return
        try {
            manager.notify(ONGOING_NOTIFICATION_ID, buildNotification(s.eventId, s.startedAtMs))
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS refused: the foreground service keeps running without visible updates.
        }
    }

    private fun buildNotification(eventId: String, startedAt: Long): Notification {
        val s = _session.value
        val title = event?.title
        val text = if (title == null) {
            getString(R.string.sortie_notif_loading)
        } else if (stops.isEmpty()) {
            title
        } else {
            val reached = s?.reached?.size ?: 0
            getString(
                R.string.sortie_notif_text,
                title,
                resources.getQuantityString(R.plurals.sortie_progress_steps, reached, reached, stops.size),
            )
        }
        val open = PendingIntent.getActivity(
            this,
            ONGOING_NOTIFICATION_ID,
            Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = deepLink(eventId)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val finish = PendingIntent.getService(
            this,
            ONGOING_NOTIFICATION_ID,
            Intent(this, CruiseForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, NotificationHelper.CHANNEL_SORTIES)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(this, R.color.cruise_red))
            .setContentTitle(getString(R.string.sortie_notif_title))
            .setContentText(text)
            .setContentIntent(open)
            // Elapsed time ticks every second, drawn by the system UI: no wake-up from the app.
            .setWhen(startedAt)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.sortie_notif_finish), finish)
            .build()
    }

    private fun endSession() {
        trackingJob?.cancel()
        trackingJob = null
        _session.value = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        private const val TAG = "CruiseFgService"
        private const val EXTRA_EVENT_ID = "eventId"
        private const val ACTION_STOP = "tn.cruisetunisie.action.STOP_SORTIE"
        private const val ONGOING_NOTIFICATION_ID = 4_100
        private const val STOP_NOTIFICATION_BASE = 4_200

        /** Position update period during an ongoing sortie (SPEC §5.4: every 10 s). */
        const val INTERVAL_MS = 10_000L

        private val _session = MutableStateFlow<SortieSession?>(null)

        /** Null when no sortie is being tracked on this device. */
        val session: StateFlow<SortieSession?> = _session.asStateFlow()

        fun deepLink(eventId: String): Uri = Uri.parse("cruisetunisie://sortie/$eventId")

        /** Starts (or switches) the tracking; false without location permission. Call from the foreground. */
        fun start(context: Context, eventId: String): Boolean {
            if (!LastKnownLocation.hasPermission(context)) return false
            val intent = Intent(context, CruiseForegroundService::class.java).putExtra(EXTRA_EVENT_ID, eventId)
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Cannot start the foreground service", e)
                false
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CruiseForegroundService::class.java))
        }
    }
}
