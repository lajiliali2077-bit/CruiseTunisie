package tn.cruisetunisie.notif

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import tn.cruisetunisie.core.ReminderPlan
import tn.cruisetunisie.data.local.entities.EventEntity
import java.util.concurrent.TimeUnit

/**
 * Local reminders 1 h and 15 min before a joined event (SPEC §5.9), with WorkManager:
 * one unique OneTimeWorkRequest per (event, reminder), REPLACE so that rescheduling is idempotent
 * (a moved event simply replaces its pending reminders). No network constraint: it is a local reminder.
 */
object ReminderScheduler {

    const val TAG_REMINDER = "reminder"

    fun schedule(context: Context, event: EventEntity, now: Long = System.currentTimeMillis()) {
        val workManager = WorkManager.getInstance(context.applicationContext)
        val planned = ReminderPlan.delays(event.startAt, now)
        val plannedMinutes = planned.map { it.first }.toSet()
        planned.forEach { (minutes, delayMs) ->
            val request = OneTimeWorkRequestBuilder<ReminderWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setInputData(
                    workDataOf(
                        ReminderWorker.KEY_EVENT_ID to event.id,
                        ReminderWorker.KEY_MINUTES to minutes,
                    ),
                )
                .addTag(TAG_REMINDER)
                .build()
            workManager.enqueueUniqueWork(workName(event.id, minutes), ExistingWorkPolicy.REPLACE, request)
        }
        // A reminder whose time has passed (event moved closer) must not fire from an older schedule.
        ReminderPlan.MINUTES_BEFORE.filterNot { it in plannedMinutes }.forEach {
            workManager.cancelUniqueWork(workName(event.id, it))
        }
    }

    fun cancel(context: Context, eventId: String) {
        val workManager = WorkManager.getInstance(context.applicationContext)
        ReminderPlan.MINUTES_BEFORE.forEach { workManager.cancelUniqueWork(workName(eventId, it)) }
    }

    /** Logout: no reminder of the previous account may fire. */
    fun cancelAll(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelAllWorkByTag(TAG_REMINDER)
    }

    fun workName(eventId: String, minutes: Int): String = "reminder_${eventId}_$minutes"
}
