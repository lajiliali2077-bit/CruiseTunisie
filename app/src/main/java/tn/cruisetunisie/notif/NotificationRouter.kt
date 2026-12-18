package tn.cruisetunisie.notif

import android.net.Uri
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.R
import tn.cruisetunisie.core.NotificationRules
import tn.cruisetunisie.core.NotificationRules.PreviewKind
import tn.cruisetunisie.core.ReminderPlan
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.MessageEntity

/**
 * Turns local data changes into notifications (SPEC §5.9). Installed once from CruiseApp.
 *
 * - New group message: hooked on RemoteListeners.newMessageListener (server messages from others only).
 *   Suppressed while that chat is on screen: GroupChatFragment should set [visibleGroupId] to its group id
 *   in onResume and back to null in onPause (hook provided here, the fragment is wired separately).
 * - New friend request: Room friendships where I am the addressee, PENDING, updated after the observation
 *   started (requests already pending at login stay silent).
 * - Reminders: keeps the WorkManager reminders in sync with the events I joined (schedule / cancel).
 * Every notification respects the "Recevoir les notifications" preference.
 */
object NotificationRouter {

    /** Group whose chat is currently visible (null = none). Set by GroupChatFragment. */
    @Volatile
    var visibleGroupId: String? = null
        set(value) {
            field = value
            // Opening the chat clears its pending notification.
            if (value != null) container?.notifications?.cancel(NotificationRules.stableId(KIND_MESSAGE, value))
        }

    @Volatile
    private var container: AppContainer? = null

    private const val KIND_MESSAGE = "message"
    private const val KIND_FRIEND = "friend"

    fun install(container: AppContainer) {
        if (this.container != null) return
        this.container = container
        container.remoteListeners.newMessageListener = { message -> onNewMessage(container, message) }
        container.appScope.launch { observeSession(container) }
    }

    // ---------------------------------------------------------------- messages

    private fun onNewMessage(container: AppContainer, message: MessageEntity) {
        container.appScope.launch {
            val enabled = container.prefs.settings.first().notificationsEnabled
            if (!NotificationRules.shouldNotifyMessage(message.groupId, visibleGroupId, enabled)) return@launch
            val ctx = container.appContext
            val groupName = container.db.groupDao().getById(message.groupId)?.name
            val title = if (groupName.isNullOrBlank()) {
                ctx.getString(R.string.notif_message_title_fallback)
            } else {
                ctx.getString(R.string.notif_message_title, groupName)
            }
            val content = when (NotificationRules.previewKind(message.text, message.imageUrl, message.audioUrl)) {
                PreviewKind.PHOTO -> ctx.getString(R.string.notif_message_photo)
                PreviewKind.VOICE -> ctx.getString(R.string.notif_message_voice)
                PreviewKind.TEXT -> message.text.orEmpty()
            }
            container.notifications.notify(
                id = NotificationRules.stableId(KIND_MESSAGE, message.groupId),
                channel = NotificationHelper.CHANNEL_MESSAGES,
                title = title,
                text = ctx.getString(R.string.notif_message_text, message.senderName, content),
                deepLink = Uri.parse("cruisetunisie://group/${message.groupId}"),
            )
        }
    }

    // ---------------------------------------------------------------- per session

    private suspend fun observeSession(container: AppContainer) {
        container.prefs.settings
            .map { it.sessionUid }
            .distinctUntilChanged()
            .collectLatest { uid ->
                if (uid == null) {
                    ReminderScheduler.cancelAll(container.appContext)
                } else {
                    coroutineScope {
                        launch { syncReminders(container, uid) }
                        launch { observeFriendRequests(container, uid) }
                    }
                }
            }
    }

    /** Schedules reminders for joined upcoming events, cancels those I left or that were cancelled. */
    private suspend fun syncReminders(container: AppContainer, uid: String) {
        val ctx = container.appContext
        val scheduled = mutableMapOf<String, Long>() // eventId -> startAt already scheduled in this process
        container.db.eventDao().observeAll().collect { events ->
            val now = System.currentTimeMillis()
            val eligible: Map<String, EventEntity> = events
                .filter { ReminderPlan.isEligible(it.participantIds, it.status, it.startAt, uid, now) }
                .associateBy { it.id }
            val diff = ReminderPlan.diff(scheduled, eligible.mapValues { it.value.startAt })
            diff.toCancel.forEach { id ->
                ReminderScheduler.cancel(ctx, id)
                scheduled.remove(id)
            }
            diff.toSchedule.forEach { id ->
                val event = eligible.getValue(id)
                ReminderScheduler.schedule(ctx, event, now)
                scheduled[id] = event.startAt
            }
        }
    }

    private suspend fun observeFriendRequests(container: AppContainer, uid: String) {
        val ctx = container.appContext
        val since = System.currentTimeMillis()
        val known = mutableSetOf<String>()
        container.db.friendshipDao().observeForUser(uid).collect { list ->
            val fresh = NotificationRules.newFriendRequests(list, uid, known, since)
            // Everything seen once is known: a request is notified at most once per session.
            known += list.map { it.id }
            if (fresh.isEmpty()) return@collect
            if (!container.prefs.settings.first().notificationsEnabled) return@collect
            fresh.forEach { request ->
                val name = container.db.userDao().getById(request.requesterId)?.displayName
                val text = if (name.isNullOrBlank()) {
                    ctx.getString(R.string.notif_friend_request_text_unknown)
                } else {
                    ctx.getString(R.string.notif_friend_request_text, name)
                }
                container.notifications.notify(
                    id = NotificationRules.stableId(KIND_FRIEND, request.id),
                    channel = NotificationHelper.CHANNEL_MESSAGES,
                    title = R.string.notif_friend_request_title,
                    text = text,
                    deepLink = Uri.parse("cruisetunisie://friends"),
                )
            }
        }
    }
}
