package tn.cruisetunisie.ui.chat

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import tn.cruisetunisie.data.local.entities.MessageEntity

/**
 * One shared Media3 ExoPlayer for all the voice notes of the chat: starting a note stops the previous one.
 * Created in onViewCreated and released in onDestroyView by [GroupChatFragment]. All calls and callbacks happen on
 * the main thread. Durations learned while playing are remembered so the row can show them afterwards
 * (the message model has no duration field).
 */
class VoicePlayer(
    context: Context,
    private val onChange: (State) -> Unit,
    private val onError: () -> Unit,
) {

    data class State(
        val messageId: String? = null,
        val playing: Boolean = false,
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
    )

    private val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext).build().apply {
        val attributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()
        setAudioAttributes(attributes, true)
    }

    private val handler = Handler(Looper.getMainLooper())
    private val durations = HashMap<String, Long>()
    private var released = false

    var state: State = State()
        private set

    private val ticker = object : Runnable {
        override fun run() {
            publish()
            if (player.isPlaying) handler.postDelayed(this, TICK_MS)
        }
    }

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            handler.removeCallbacks(ticker)
            if (isPlaying) handler.post(ticker) else publish()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_READY -> rememberDuration()
                Player.STATE_ENDED -> {
                    // Back to the start, paused: the row shows its full duration again.
                    player.pause()
                    player.seekTo(0L)
                }
                else -> Unit
            }
            publish()
        }

        override fun onPlayerError(error: PlaybackException) {
            handler.removeCallbacks(ticker)
            player.stop()
            player.clearMediaItems()
            state = State()
            onChange(state)
            onError()
        }
    }

    init {
        player.addListener(listener)
    }

    fun durationOf(messageId: String): Long? = durations[messageId]

    /** Plays [message], or pauses/resumes it when it is already the current note. */
    fun toggle(message: MessageEntity) {
        if (released) return
        val url = message.audioUrl?.takeIf { it.isNotBlank() } ?: return
        if (state.messageId == message.id) {
            if (player.isPlaying) {
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                player.play()
            }
        } else {
            player.stop()
            state = State(messageId = message.id, durationMs = durations[message.id] ?: 0L)
            player.setMediaItem(MediaItem.fromUri(url))
            player.prepare()
            player.play()
        }
        publish()
    }

    fun pause() {
        if (!released && player.isPlaying) player.pause()
    }

    fun release() {
        if (released) return
        released = true
        handler.removeCallbacks(ticker)
        player.removeListener(listener)
        player.release()
    }

    private fun rememberDuration() {
        val id = state.messageId ?: return
        val d = player.duration
        if (d != C.TIME_UNSET && d > 0L) durations[id] = d
    }

    private fun publish() {
        if (released) return
        val id = state.messageId
        state = if (id == null) {
            State()
        } else {
            val d = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: durations[id] ?: 0L
            State(
                messageId = id,
                playing = player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING),
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = d,
            )
        }
        onChange(state)
    }

    private companion object {
        const val TICK_MS = 200L
    }
}
