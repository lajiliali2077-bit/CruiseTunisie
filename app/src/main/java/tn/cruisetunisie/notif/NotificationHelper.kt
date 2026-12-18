package tn.cruisetunisie.notif

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import tn.cruisetunisie.MainActivity
import tn.cruisetunisie.R

/** Creates the notification channels (French names) and shows notifications safely. */
class NotificationHelper(context: Context) {

    private val appContext = context.applicationContext
    private val manager = NotificationManagerCompat.from(appContext)

    fun createChannels() {
        val channels = listOf(
            channel(CHANNEL_REMINDERS, R.string.channel_reminders_name, R.string.channel_reminders_desc, NotificationManager.IMPORTANCE_HIGH),
            channel(CHANNEL_MESSAGES, R.string.channel_messages_name, R.string.channel_messages_desc, NotificationManager.IMPORTANCE_DEFAULT),
            channel(CHANNEL_SORTIES, R.string.channel_sorties_name, R.string.channel_sorties_desc, NotificationManager.IMPORTANCE_LOW),
        )
        appContext.getSystemService(NotificationManager::class.java)?.createNotificationChannels(channels)
    }

    /** True when a notification can actually be shown (system switch on and, on API 33+, permission granted). */
    fun canPost(): Boolean {
        if (!manager.areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    /**
     * Shows a notification; silently does nothing when notifications are disabled or the
     * POST_NOTIFICATIONS permission is not granted (never crashes).
     */
    fun notify(id: Int, channel: String, @StringRes title: Int, text: String, deepLink: Uri? = null) {
        notify(id, channel, appContext.getString(title), text, deepLink)
    }

    /** Same as above with an already formatted title (e.g. « Nouveau message dans <groupe> »). */
    fun notify(id: Int, channel: String, title: String, text: String, deepLink: Uri? = null) {
        if (!canPost()) return

        val intent = Intent(appContext, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = deepLink
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            id,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(appContext, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setColor(ContextCompat.getColor(appContext, R.color.cruise_red))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(id, notification)
        } catch (_: SecurityException) {
            // Permission revoked between the check and the call: ignore.
        }
    }

    /** Removes a notification already shown (e.g. the group chat was opened). */
    fun cancel(id: Int) {
        manager.cancel(id)
    }

    private fun channel(id: String, @StringRes name: Int, @StringRes desc: Int, importance: Int) =
        NotificationChannel(id, appContext.getString(name), importance).apply {
            description = appContext.getString(desc)
        }

    companion object {
        const val CHANNEL_REMINDERS = "reminders"
        const val CHANNEL_MESSAGES = "messages"
        const val CHANNEL_SORTIES = "sorties"
    }
}
