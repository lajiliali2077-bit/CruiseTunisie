package tn.cruisetunisie.core

import tn.cruisetunisie.data.local.entities.GroupRole
import tn.cruisetunisie.data.local.entities.Role

/**
 * Who may do what (pure Kotlin, tested on the JVM). The UI hides forbidden actions with these
 * rules and firestore.rules enforces the same rules on the server.
 */
object RolePolicy {

    /** Admin menu and admin actions: global ADMIN only. */
    fun canAccessAdmin(role: Role): Boolean = role == Role.ADMIN

    /** A banned user is read-only. */
    fun canWrite(banned: Boolean): Boolean = !banned

    /** Accept/remove members of a group: owner or moderator. */
    fun canManageMembers(groupRole: GroupRole?): Boolean =
        groupRole == GroupRole.OWNER || groupRole == GroupRole.MODERATOR

    /** Promote/demote moderators: owner only. */
    fun canPromote(groupRole: GroupRole?): Boolean = groupRole == GroupRole.OWNER

    /** Edit/delete/hide a post or comment: an admin, or its author if not banned. */
    fun canModerateContent(role: Role, isAuthor: Boolean, banned: Boolean): Boolean =
        role == Role.ADMIN || (isAuthor && !banned)

    /** Edit/cancel an event: an admin, or its organizer if not banned. */
    fun canEditEvent(role: Role, isOrganizer: Boolean, banned: Boolean): Boolean =
        role == Role.ADMIN || (isOrganizer && !banned)

    /** Role given when a profile is created: ADMIN only for the demo admin e-mail (rules check it too). */
    fun roleForEmail(email: String, adminEmail: String): Role =
        if (email.trim().equals(adminEmail.trim(), ignoreCase = true)) Role.ADMIN else Role.MEMBER
}
