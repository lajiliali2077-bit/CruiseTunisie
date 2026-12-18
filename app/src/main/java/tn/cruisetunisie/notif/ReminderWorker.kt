package tn.cruisetunisie.notif

import android.content.Context
import android.net.Uri
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.first
import tn.cruisetunisie.CruiseApp
import tn.cruisetunisie.R
import tn.cruisetunisie.core.NotificationRules
import tn.cruisetunisie.core.ReminderPlan

/**
 * Posts « Départ dans 1 h » / « Départ dans 15 min » for a joined event. The event is read again from Room
 * when the worker runs: if I left it, it was cancelled, or I logged out in the meantime, nothing is shown.
 */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val eventId = inputData.getString(KEY_EVENT_ID) ?: return Result.success()
        val minutes = inputData.getInt(KEY_MINUTES, 0)
        val container = (applicationContext as CruiseApp).container

        val settings = container.prefs.settings.first()
        val uid = settings.sessionUid ?: return Result.success()
        if (!settings.notificationsEnabled) return Result.success()

        val event = container.db.eventDao().getById(eventId) ?: return Result.success()
        val now = System.currentTimeMillis()
        if (!ReminderPlan.isEligible(event.participantIds, event.status, event.startAt, uid, now)) {
            return Result.success()
        }

        val title = if (minutes >= 60) R.string.notif_reminder_60_title else R.string.notif_reminder_15_title
        val text = applicationContext.getString(R.string.notif_reminder_text, event.title, event.meetingLabel)
        container.notifications.notify(
            id = NotificationRules.stableId("reminder_$minutes", eventId),
            channel = NotificationHelper.CHANNEL_REMINDERS,
            title = title,
            text = text,
            deepLink = Uri.parse("cruisetunisie://event/$eventId"),
        )
        return Result.success()
    }

    companion object {
        const val KEY_EVENT_ID = "eventId"
        const val KEY_MINUTES = "minutes"
    }
}
