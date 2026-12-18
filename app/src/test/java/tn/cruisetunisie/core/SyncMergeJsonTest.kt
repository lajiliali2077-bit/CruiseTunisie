package tn.cruisetunisie.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** SyncLogic.mergeJson with the real org.json: newer keys win, older keys are kept. */
class SyncMergeJsonTest {

    @Test
    fun newerKeysOverrideOlderOnes() {
        val merged = JSONObject(SyncLogic.mergeJson("""{"title":"A","capacity":10}""", """{"title":"B"}"""))
        assertEquals("B", merged.getString("title"))
        assertEquals(10, merged.getInt("capacity"))
    }

    @Test
    fun newKeysAreAdded() {
        val merged = JSONObject(SyncLogic.mergeJson("""{"a":1}""", """{"b":2}"""))
        assertEquals(1, merged.getInt("a"))
        assertEquals(2, merged.getInt("b"))
    }

    @Test
    fun invalidOlderPayloadFallsBackToNewer() {
        assertEquals("""{"b":2}""", SyncLogic.mergeJson("not json", """{"b":2}"""))
    }
}
