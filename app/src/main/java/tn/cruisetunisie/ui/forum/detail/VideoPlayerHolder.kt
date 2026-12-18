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
 * [clear] is for content changes (no post yet, post without video): it frees the player and the URL but
 * keeps the lifecycle flag, so the next [setUrl] still creates the player. The decisions live in the pure
 * [VideoSession] (JVM-tested). Never autoplays; starts muted. The position is kept across stop/start.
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
    private val session = VideoSession()
    private var player: ExoPlayer? = null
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
    fun setUrl(newUrl: String) = perform(session.setUrl(newUrl))

    fun start() = perform(session.start())

    fun pause() {
        player?.pause()
    }

    /** Lifecycle release (onStop / onDestroyView): frees the player, keeps the URL and the position. */
    fun release() = perform(session.stop())

    /** Content release (no post, or a post without video): frees the player and the URL, stays started. */
    fun clear() = perform(session.clear())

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

    private fun perform(action: VideoSession.Action) {
        when (action) {
            VideoSession.Action.NONE -> Unit
            VideoSession.Action.CREATE -> if (player == null) createPlayer()
            VideoSession.Action.RECREATE -> {
                releasePlayer(keepPosition = false)
                createPlayer()
            }
            VideoSession.Action.RELEASE -> releasePlayer(keepPosition = true)
            VideoSession.Action.DISCARD -> releasePlayer(keepPosition = false)
        }
    }

    private fun createPlayer() {
        val source = session.url ?: return
        val p = ExoPlayer.Builder(appContext).build().apply {
            volume = if (state.muted) 0f else 1f
            addListener(listener)
            setMediaItem(MediaItem.fromUri(source), session.positionMs)
            playWhenReady = false
            prepare()
        }
        player = p
        playerView.player = p
        update { it.copy(playing = false, buffering = false, error = false) }
    }

    private fun releasePlayer(keepPosition: Boolean) {
        val p = player ?: return
        if (keepPosition) session.savePosition(p.currentPosition)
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
