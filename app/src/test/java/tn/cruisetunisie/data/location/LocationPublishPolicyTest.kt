package tn.cruisetunisie.data.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationPublishPolicyTest {

    private fun decide(
        foreground: Boolean = true,
        session: Boolean = true,
        permission: Boolean = true,
        ghost: Boolean = false,
        banned: Boolean = false,
        sortie: Boolean = false,
    ) = LocationPublishPolicy.shouldPublish(foreground, session, permission, ghost, banned, sortie)

    @Test
    fun publishesWhenEverythingAllowsIt() {
        assertTrue(decide())
    }

    @Test
    fun backgroundAppDoesNotPublish() {
        assertFalse(decide(foreground = false))
    }

    @Test
    fun noSessionDoesNotPublish() {
        assertFalse(decide(session = false))
    }

    @Test
    fun missingPermissionDoesNotPublish() {
        assertFalse(decide(permission = false))
    }

    @Test
    fun ghostModeDoesNotPublish() {
        assertFalse(decide(ghost = true))
    }

    @Test
    fun bannedUserDoesNotPublish() {
        assertFalse(decide(banned = true))
    }

    @Test
    fun ongoingSortieLetsTheServicePublishInstead() {
        assertFalse(decide(sortie = true))
    }

    @Test
    fun intervalIsSixtySeconds() {
        assertEquals(60_000L, LocationPublishPolicy.FOREGROUND_INTERVAL_MS)
    }
}
