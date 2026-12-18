package tn.cruisetunisie.ui.forum.detail

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/**
 * Owns at most one Media3 [ExoPlayer] for the post video. The fragment calls [start] in onStart,
 * [pause] in onPause and [release] in onStop / onDestroyView, so no decoder is held in the background.
 * Never autoplays; starts muted (the user turns the sound on). The position is kept across stop/start.
 */
class VideoPlayerHolder(
    context: Context,
    private val playerView: PlayerView,
    private val onStateChanged: (State) -> Unit,
) {

    data class State(
        val playing: Boolean = false,
        val muted: Boolean = true,
        val buffering: Boolean = false,
        val error: Boolean = false,
    )

    private val appContext = context.applicationContext
    private var player: ExoPlayer? = null
    private var url: String? = null
    private var started = false
    private var positionMs = 0L
    private var state = State()

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = update { it.copy(playing = isPlaying) }

        override fun onPlaybackStateChanged(playbackState: Int) = update {
            it.copy(buffering = playbackState == Player.STATE_BUFFERING, error = false)
        }

        override fun onPlayerError(error: PlaybackException) = update {
            it.copy(playing = false, buffering = false, error = true)
        }
    }

    /** Sets the video to play; a new URL resets the position. Creates the player if already started. */
    fun setUrl(newUrl: String) {
        if (newUrl == url) return
        url = newUrl
        positionMs = 0L
        releasePlayer()
        if (started) createPlayer()
    }

    fun start() {
        started = true
        if (player == null && url != null) createPlayer()
    }

    fun pause() {
        player?.pause()
    }

    fun release() {
        started = false
        releasePlayer()
    }

    fun togglePlay() {
        val p = player ?: return
        if (p.isPlaying) {
            p.pause()
        } else {
            if (p.playbackState == Player.STATE_ENDED) p.seekTo(0L)
            if (p.playbackState == Player.STATE_IDLE) p.prepare()
            p.play()
        }
    }

    fun toggleMute() {
        val muted = !state.muted
        player?.volume = if (muted) 0f else 1f
        update { it.copy(muted = muted) }
    }

    private fun createPlayer() {
        val source = url ?: return
        val p = ExoPlayer.Builder(appContext).build().apply {
            volume = if (state.muted) 0f else 1f
            addListener(listener)
            setMediaItem(MediaItem.fromUri(source), positionMs)
            playWhenReady = false
            prepare()
        }
        player = p
        playerView.player = p
        update { it.copy(playing = false, buffering = false, error = false) }
    }

    private fun releasePlayer() {
        val p = player ?: return
        positionMs = p.currentPosition.coerceAtLeast(0L)
        p.removeListener(listener)
        p.release()
        player = null
        playerView.player = null
        update { it.copy(playing = false, buffering = false) }
    }

    private fun update(transform: (State) -> State) {
        val next = transform(state)
        if (next != state) {
            state = next
            onStateChanged(next)
        }
    }
}
