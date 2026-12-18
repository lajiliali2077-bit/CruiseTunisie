package tn.cruisetunisie.ui.forum.detail

/**
 * Pure state of the post video (no Android types, tested on the JVM): which URL is shown, whether the
 * screen is started (lifecycle flag) and the position to resume from. Each call returns what
 * [VideoPlayerHolder] must do with its ExoPlayer.
 *
 * Two different "release" calls on purpose:
 * - [stop] is the lifecycle one (onStop / onDestroyView): the player is freed and the flag goes down,
 *   the URL and position are kept so [start] can recreate the player where it was.
 * - [clear] is the content one (no post yet, or a post without video): the player and the URL are freed,
 *   but the lifecycle flag is kept, so a later [setUrl] still creates the player while the screen is visible.
 */
class VideoSession {

    enum class Action {
        /** Nothing to do. */
        NONE,

        /** Create the player if none exists. */
        CREATE,

        /** Free the current player (if any) and create a new one for the new URL. */
        RECREATE,

        /** Free the current player (if any), keeping the saved position. */
        RELEASE,

        /** Free the current player (if any) and forget the position (new or no content). */
        DISCARD,
    }

    var url: String? = null
        private set
    var started: Boolean = false
        private set
    var positionMs: Long = 0L
        private set

    fun setUrl(newUrl: String): Action {
        if (newUrl == url) return Action.NONE
        url = newUrl
        positionMs = 0L
        return if (started) Action.RECREATE else Action.DISCARD
    }

    fun start(): Action {
        started = true
        return if (url != null) Action.CREATE else Action.NONE
    }

    fun stop(): Action {
        started = false
        return Action.RELEASE
    }

    fun clear(): Action {
        url = null
        positionMs = 0L
        return Action.DISCARD
    }

    /** Remembers where the user was when the player is freed by [stop]. */
    fun savePosition(ms: Long) {
        positionMs = ms.coerceAtLeast(0L)
    }
}
