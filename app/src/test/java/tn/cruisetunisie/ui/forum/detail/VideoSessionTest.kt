package tn.cruisetunisie.ui.forum.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tn.cruisetunisie.ui.forum.detail.VideoSession.Action

class VideoSessionTest {

    private val url = "https://example.test/v.mp4"

    @Test
    fun `first open - start then empty state then post still creates the player`() {
        val s = VideoSession()
        assertEquals(Action.NONE, s.start())
        // Initial DetailUi has no post yet: the fragment clears, the lifecycle flag must survive.
        assertEquals(Action.DISCARD, s.clear())
        assertTrue(s.started)
        assertEquals(Action.RECREATE, s.setUrl(url))
    }

    @Test
    fun `url set before start is created on start`() {
        val s = VideoSession()
        assertEquals(Action.DISCARD, s.setUrl(url))
        assertEquals(Action.CREATE, s.start())
    }

    @Test
    fun `same url twice does nothing`() {
        val s = VideoSession()
        s.start()
        s.setUrl(url)
        assertEquals(Action.NONE, s.setUrl(url))
    }

    @Test
    fun `background and back resumes the same url at the saved position`() {
        val s = VideoSession()
        s.start()
        s.setUrl(url)
        assertEquals(Action.RELEASE, s.stop())
        s.savePosition(4_200L)
        assertEquals(url, s.url)
        assertEquals(Action.CREATE, s.start())
        assertEquals(4_200L, s.positionMs)
    }

    @Test
    fun `clear forgets url and position but a new url while started recreates`() {
        val s = VideoSession()
        s.start()
        s.setUrl(url)
        s.savePosition(1_000L)
        s.clear()
        assertNull(s.url)
        assertEquals(0L, s.positionMs)
        assertEquals(Action.RECREATE, s.setUrl("https://example.test/other.mp4"))
        assertEquals(0L, s.positionMs)
    }

    @Test
    fun `stopped screen never creates a player on setUrl`() {
        val s = VideoSession()
        s.start()
        s.stop()
        assertEquals(Action.DISCARD, s.setUrl(url))
    }

    @Test
    fun `negative positions are clamped`() {
        val s = VideoSession()
        s.savePosition(-5L)
        assertEquals(0L, s.positionMs)
    }
}
