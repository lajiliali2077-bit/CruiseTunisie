package tn.cruisetunisie.ui.groups

import android.content.res.Resources
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import coil3.util.CoilUtils
import coil3.load
import tn.cruisetunisie.R
import tn.cruisetunisie.data.local.entities.GroupRole

/** Small view helpers shared by the groups screens (cover, monogram, counts, role labels). */
internal object GroupBinders {

    /** "Sahel Night Cruisers" -> "SN"; one word -> its first letter; blank -> "?". */
    fun monogram(name: String): String =
        name.trim()
            .split(WHITESPACE)
            .filter { it.isNotEmpty() }
            .take(2)
            .joinToString("") { it.first().uppercase() }
            .ifEmpty { "?" }

    /** Loads the cover with Coil, or shows the monogram tile when there is none. */
    fun bindCover(image: ImageView, monogramView: TextView, url: String?, name: String) {
        if (url.isNullOrBlank()) {
            CoilUtils.dispose(image)
            image.setImageDrawable(null)
            monogramView.text = monogram(name)
            monogramView.isVisible = true
        } else {
            monogramView.isVisible = false
            image.load(url)
        }
    }

    fun memberCount(res: Resources, count: Int): String =
        res.getQuantityString(R.plurals.groups_member_count, count, count)

    /** Public = globe, private = padlock; the icon always carries a French contentDescription. */
    fun bindVisibility(icon: ImageView, isPublic: Boolean) {
        icon.setImageResource(if (isPublic) R.drawable.ic_group_public else R.drawable.ic_group_private)
        icon.contentDescription = icon.context.getString(
            if (isPublic) R.string.groups_visibility_public_description else R.string.groups_visibility_private_description,
        )
    }

    @StringRes
    fun roleLabel(role: GroupRole): Int = when (role) {
        GroupRole.OWNER -> R.string.group_role_owner
        GroupRole.MODERATOR -> R.string.group_role_moderator
        GroupRole.MEMBER -> R.string.group_role_member
    }

    private val WHITESPACE = Regex("\\s+")
}
