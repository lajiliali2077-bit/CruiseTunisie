package tn.cruisetunisie.ui.forum.detail

import tn.cruisetunisie.core.RolePolicy
import tn.cruisetunisie.data.local.entities.CommentEntity
import tn.cruisetunisie.data.local.entities.PostEntity
import tn.cruisetunisie.data.local.entities.Role

/**
 * Who sees which action on the post detail screen (pure Kotlin, tested on the JVM).
 * The same rules are enforced by firestore.rules; the UI only hides what would be refused.
 */
object PostDetailLogic {

    data class PostActions(
        val canReport: Boolean = false,
        val canDelete: Boolean = false,
        val canPin: Boolean = false,
        val canUnpin: Boolean = false,
        val canHide: Boolean = false,
        val canShow: Boolean = false,
    )

    data class CommentActions(val canReport: Boolean, val canDelete: Boolean) {
        val hasAny: Boolean get() = canReport || canDelete
    }

    /**
     * Report: anyone not banned, on someone else's post. Delete: the author (not banned) or the admin.
     * Pin/unpin and hide/show: the admin only, one of each pair depending on the current state.
     */
    fun postActions(post: PostEntity?, myUid: String?, role: Role?, banned: Boolean): PostActions {
        if (post == null || myUid == null || role == null) return PostActions()
        val isAuthor = post.authorId == myUid
        val isAdmin = RolePolicy.canAccessAdmin(role)
        return PostActions(
            canReport = !isAuthor && RolePolicy.canWrite(banned),
            canDelete = RolePolicy.canModerateContent(role, isAuthor, banned),
            canPin = isAdmin && !post.pinned,
            canUnpin = isAdmin && post.pinned,
            canHide = isAdmin && !post.hidden,
            canShow = isAdmin && post.hidden,
        )
    }

    /** Report someone else's comment (not banned); delete my own comment (not banned) or any as admin. */
    fun commentActions(comment: CommentEntity, myUid: String?, role: Role?, banned: Boolean): CommentActions {
        if (myUid == null || role == null) return CommentActions(canReport = false, canDelete = false)
        val isAuthor = comment.authorId == myUid
        return CommentActions(
            canReport = !isAuthor && RolePolicy.canWrite(banned),
            canDelete = RolePolicy.canModerateContent(role, isAuthor, banned),
        )
    }

    /** First letter of a display name for the avatar placeholder (« ? » would be noise: blank instead). */
    fun initialOf(name: String): String =
        name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString().orEmpty()
}
