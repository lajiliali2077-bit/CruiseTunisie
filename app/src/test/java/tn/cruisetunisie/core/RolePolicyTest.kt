package tn.cruisetunisie.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tn.cruisetunisie.data.local.entities.GroupRole
import tn.cruisetunisie.data.local.entities.Role

class RolePolicyTest {

    @Test fun onlyAdminReachesAdmin() {
        assertTrue(RolePolicy.canAccessAdmin(Role.ADMIN))
        assertFalse(RolePolicy.canAccessAdmin(Role.MEMBER))
    }

    @Test fun bannedUserCannotWrite() {
        assertFalse(RolePolicy.canWrite(banned = true))
        assertTrue(RolePolicy.canWrite(banned = false))
    }

    @Test fun manageMembers_ownerAndModerator() {
        assertTrue(RolePolicy.canManageMembers(GroupRole.OWNER))
        assertTrue(RolePolicy.canManageMembers(GroupRole.MODERATOR))
        assertFalse(RolePolicy.canManageMembers(GroupRole.MEMBER))
        assertFalse(RolePolicy.canManageMembers(null))
    }

    @Test fun promote_ownerOnly() {
        assertTrue(RolePolicy.canPromote(GroupRole.OWNER))
        assertFalse(RolePolicy.canPromote(GroupRole.MODERATOR))
        assertFalse(RolePolicy.canPromote(GroupRole.MEMBER))
        assertFalse(RolePolicy.canPromote(null))
    }

    @Test fun moderateContent() {
        assertTrue(RolePolicy.canModerateContent(Role.ADMIN, isAuthor = false, banned = false))
        assertTrue(RolePolicy.canModerateContent(Role.MEMBER, isAuthor = true, banned = false))
        assertFalse(RolePolicy.canModerateContent(Role.MEMBER, isAuthor = true, banned = true))
        assertFalse(RolePolicy.canModerateContent(Role.MEMBER, isAuthor = false, banned = false))
    }

    @Test fun editEvent() {
        assertTrue(RolePolicy.canEditEvent(Role.ADMIN, isOrganizer = false, banned = false))
        assertTrue(RolePolicy.canEditEvent(Role.MEMBER, isOrganizer = true, banned = false))
        assertFalse(RolePolicy.canEditEvent(Role.MEMBER, isOrganizer = true, banned = true))
        assertFalse(RolePolicy.canEditEvent(Role.MEMBER, isOrganizer = false, banned = false))
    }

    @Test fun adminRoleOnlyForAdminEmail() {
        val admin = "admin@cruisetunisie.tn"
        assertEquals(Role.ADMIN, RolePolicy.roleForEmail("admin@cruisetunisie.tn", admin))
        assertEquals(Role.ADMIN, RolePolicy.roleForEmail(" Admin@CruiseTunisie.tn ", admin))
        assertEquals(Role.MEMBER, RolePolicy.roleForEmail("membre@cruisetunisie.tn", admin))
        assertEquals(Role.MEMBER, RolePolicy.roleForEmail("admin@cruisetunisie.tn.evil.com", admin))
    }
}
