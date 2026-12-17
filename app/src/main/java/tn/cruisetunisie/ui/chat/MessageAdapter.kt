package tn.cruisetunisie.ui.chat

import android.content.res.ColorStateList
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import com.google.android.material.color.MaterialColors
import tn.cruisetunisie.R
import tn.cruisetunisie.core.ChatFormat
import tn.cruisetunisie.core.ChatFormat.ChatItem
import tn.cruisetunisie.core.DateFormats
import tn.cruisetunisie.data.local.entities.MessageEntity
import tn.cruisetunisie.databinding.ItemMessageAudioBinding
import tn.cruisetunisie.databinding.ItemMessageDayBinding
import tn.cruisetunisie.databinding.ItemMessageImageBinding
import tn.cruisetunisie.databinding.ItemMessageTextMineBinding
import tn.cruisetunisie.databinding.ItemMessageTextOtherBinding

/**
 * Rows of the group chat: day separators, text (mine / others), photos and voice notes.
 * Runs of messages from the same sender are tightened: the name shows on the first one, the time on the last one.
 * Voice rows follow [playback] through a partial rebind (payload) so the list does not flicker while a note plays.
 */
class MessageAdapter(
    private val onTogglePlay: (MessageEntity) -> Unit,
) : ListAdapter<ChatItem, RecyclerView.ViewHolder>(DIFF) {

    /** Known duration of a voice note (learned by the player), or null. */
    var durationLookup: (String) -> Long? = { null }

    var playback: VoicePlayer.State = VoicePlayer.State()
        set(value) {
            val old = field
            field = value
            refreshAudio(old.messageId)
            if (value.messageId != old.messageId) refreshAudio(value.messageId)
        }

    override fun getItemViewType(position: Int): Int = when (val item = getItem(position)) {
        is ChatItem.DayHeader -> TYPE_DAY
        is ChatItem.Bubble -> when (item.kind) {
            ChatFormat.Kind.TEXT -> if (item.mine) TYPE_TEXT_MINE else TYPE_TEXT_OTHER
            ChatFormat.Kind.IMAGE -> TYPE_IMAGE
            ChatFormat.Kind.AUDIO -> TYPE_AUDIO
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_DAY -> DayHolder(ItemMessageDayBinding.inflate(inflater, parent, false))
            TYPE_TEXT_MINE -> TextMineHolder(ItemMessageTextMineBinding.inflate(inflater, parent, false))
            TYPE_TEXT_OTHER -> TextOtherHolder(ItemMessageTextOtherBinding.inflate(inflater, parent, false))
            TYPE_IMAGE -> ImageHolder(ItemMessageImageBinding.inflate(inflater, parent, false))
            else -> AudioHolder(ItemMessageAudioBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val item = getItem(position)
        when (holder) {
            is DayHolder -> holder.bind(item as ChatItem.DayHeader)
            is TextMineHolder -> holder.bind(item as ChatItem.Bubble)
            is TextOtherHolder -> holder.bind(item as ChatItem.Bubble)
            is ImageHolder -> holder.bind(item as ChatItem.Bubble)
            is AudioHolder -> holder.bind(item as ChatItem.Bubble)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int, payloads: MutableList<Any>) {
        if (holder is AudioHolder && payloads.isNotEmpty() && payloads.all { it == PAYLOAD_PLAYBACK }) {
            holder.bindPlayback((getItem(position) as ChatItem.Bubble).message)
        } else {
            onBindViewHolder(holder, position)
        }
    }

    private fun refreshAudio(messageId: String?) {
        if (messageId == null) return
        val index = currentList.indexOfFirst { it is ChatItem.Bubble && it.message.id == messageId }
        if (index >= 0) notifyItemChanged(index, PAYLOAD_PLAYBACK)
    }

    // --- Shared run layout ------------------------------------------------------------------------

    /** Gap above, sender name (others, first of run) and time (last of run). */
    private fun bindRun(root: View, name: TextView?, time: TextView, bubble: ChatItem.Bubble) {
        val res = root.resources
        root.updatePadding(
            top = res.getDimensionPixelSize(if (bubble.firstOfRun) R.dimen.chat_new_run_gap else R.dimen.chat_run_gap),
        )
        if (name != null) {
            val showName = !bubble.mine && bubble.firstOfRun
            name.isVisible = showName
            if (showName) name.text = bubble.message.senderName
        }
        time.isVisible = bubble.lastOfRun
        if (bubble.lastOfRun) time.text = DateFormats.formatTime(bubble.message.createdAt)
    }

    private fun align(root: LinearLayout, mine: Boolean) {
        root.gravity = if (mine) Gravity.END else Gravity.START
    }

    // --- Holders ----------------------------------------------------------------------------------

    private class DayHolder(val b: ItemMessageDayBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: ChatItem.DayHeader) {
            b.dayLabel.text = when (val label = item.label) {
                ChatFormat.DayLabel.Today -> b.root.context.getString(R.string.chat_today)
                ChatFormat.DayLabel.Yesterday -> b.root.context.getString(R.string.chat_yesterday)
                is ChatFormat.DayLabel.Date -> label.text
            }
        }
    }

    private inner class TextMineHolder(val b: ItemMessageTextMineBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: ChatItem.Bubble) {
            bindRun(b.root, null, b.messageTime, item)
            b.messageText.text = item.message.text.orEmpty()
        }
    }

    private inner class TextOtherHolder(val b: ItemMessageTextOtherBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: ChatItem.Bubble) {
            bindRun(b.root, b.senderName, b.messageTime, item)
            b.messageText.text = item.message.text.orEmpty()
        }
    }

    private inner class ImageHolder(val b: ItemMessageImageBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: ChatItem.Bubble) {
            bindRun(b.root, b.senderName, b.messageTime, item)
            align(b.root, item.mine)
            val strokeAttr = if (item.mine) androidx.appcompat.R.attr.colorPrimary else
                com.google.android.material.R.attr.colorOutlineVariant
            b.messageImage.strokeColor = ColorStateList.valueOf(
                MaterialColors.getColor(b.messageImage, strokeAttr),
            )
            b.messageImage.contentDescription = if (item.mine) {
                b.root.context.getString(R.string.chat_image_description_mine)
            } else {
                b.root.context.getString(R.string.chat_image_description, item.message.senderName)
            }
            b.messageImage.load(item.message.imageUrl)
        }
    }

    private inner class AudioHolder(val b: ItemMessageAudioBinding) : RecyclerView.ViewHolder(b.root) {

        init {
            b.playButton.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION) return@setOnClickListener
                val item = getItem(pos) as? ChatItem.Bubble ?: return@setOnClickListener
                onTogglePlay(item.message)
            }
        }

        fun bind(item: ChatItem.Bubble) {
            bindRun(b.root, b.senderName, b.messageTime, item)
            align(b.root, item.mine)
            b.audioBubble.setBackgroundResource(if (item.mine) R.drawable.bg_chat_mine else R.drawable.bg_chat_other)
            bindPlayback(item.message)
        }

        fun bindPlayback(message: MessageEntity) {
            val ctx = b.root.context
            val state = playback
            val active = state.messageId == message.id
            val playing = active && state.playing
            b.playButton.setImageResource(if (playing) R.drawable.ic_chat_pause else R.drawable.ic_chat_play)
            b.playButton.contentDescription =
                ctx.getString(if (playing) R.string.chat_audio_pause else R.string.chat_audio_play)

            val duration = if (active && state.durationMs > 0L) state.durationMs else durationLookup(message.id)
            b.audioProgress.progress = if (active) ChatFormat.progressPermille(state.positionMs, state.durationMs) else 0
            b.audioClock.text = when {
                active && (playing || state.positionMs > 0L) -> ChatFormat.formatDuration(state.positionMs)
                duration != null && duration > 0L -> ChatFormat.formatDuration(duration)
                else -> ctx.getString(R.string.chat_audio_label)
            }
        }
    }

    private companion object {
        const val TYPE_DAY = 0
        const val TYPE_TEXT_MINE = 1
        const val TYPE_TEXT_OTHER = 2
        const val TYPE_IMAGE = 3
        const val TYPE_AUDIO = 4
        const val PAYLOAD_PLAYBACK = "playback"

        val DIFF = object : DiffUtil.ItemCallback<ChatItem>() {
            override fun areItemsTheSame(oldItem: ChatItem, newItem: ChatItem): Boolean = oldItem.key == newItem.key
            override fun areContentsTheSame(oldItem: ChatItem, newItem: ChatItem): Boolean = oldItem == newItem
        }
    }
}
