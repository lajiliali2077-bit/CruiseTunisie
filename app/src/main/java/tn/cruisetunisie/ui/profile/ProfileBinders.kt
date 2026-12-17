package tn.cruisetunisie.ui.profile

import android.widget.ImageView
import androidx.core.view.isVisible
import coil3.load
import tn.cruisetunisie.R
import tn.cruisetunisie.core.RolePolicy
import tn.cruisetunisie.data.local.entities.UserEntity
import tn.cruisetunisie.data.repo.ProfileStats
import tn.cruisetunisie.databinding.ViewCarPlateBinding
import tn.cruisetunisie.databinding.ViewProfileHeaderBinding
import java.util.Locale

/** Up to two initials shown while there is no avatar ("Sami Belhaj" -> "SB"). */
internal fun initialsOf(name: String): String =
    name.trim().split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
        .take(2)
        .joinToString("") { it.first().uppercaseChar().toString() }

/** Loads [model] (URL, file or content Uri) into a circular avatar, falling back to the initials. */
internal fun bindAvatar(image: ImageView, initials: android.widget.TextView, model: Any?, name: String) {
    if (model == null || (model is String && model.isBlank())) {
        image.setImageDrawable(null)
        initials.text = initialsOf(name)
        initials.isVisible = true
    } else {
        initials.isVisible = false
        image.load(model)
    }
}

/** Header shared by "Mon profil" and the profile of another member. */
internal fun ViewProfileHeaderBinding.bind(user: UserEntity, stats: ProfileStats) {
    val ctx = root.context
    bindAvatar(avatarImage, avatarInitials, user.avatarUrl, user.displayName)
    displayNameText.text = user.displayName
    usernameText.text = ctx.getString(R.string.profile_username_format, user.username)
    roleText.isVisible = RolePolicy.canAccessAdmin(user.role)
    if (user.bio.isBlank()) {
        bioText.text = ctx.getString(R.string.profile_bio_empty)
        bioText.setTextColor(usernameText.currentTextColor)
    } else {
        bioText.text = user.bio
        bioText.setTextColor(displayNameText.currentTextColor)
    }
    statSortiesValue.text = formatCount(stats.sortiesJoined)
    statPostsValue.text = formatCount(stats.postsCount)
    statFriendsValue.text = formatCount(stats.friendsCount)
}

/** The car as a plate. [mine] switches the titles and shows the "add my car" shortcut when empty. */
internal fun ViewCarPlateBinding.bind(user: UserEntity, mine: Boolean, onAddCar: (() -> Unit)? = null) {
    val ctx = root.context
    carSectionTitle.setText(if (mine) R.string.profile_car_section_mine else R.string.profile_car_section)
    val hasCar = !user.carBrand.isNullOrBlank() || !user.carModel.isNullOrBlank()
    plateCard.isVisible = hasCar
    carEmptyText.isVisible = !hasCar
    carEmptyText.setText(if (mine) R.string.profile_car_empty else R.string.profile_car_empty_other)
    carAddButton.isVisible = !hasCar && mine && onAddCar != null
    carAddButton.setOnClickListener { onAddCar?.invoke() }
    if (!hasCar) return

    carBrandText.text = user.carBrand.orEmpty()
    carBrandText.isVisible = !user.carBrand.isNullOrBlank()
    carModelText.text = user.carModel.orEmpty()
    val color = user.carColor
    carColorText.isVisible = !color.isNullOrBlank()
    if (!color.isNullOrBlank()) carColorText.text = ctx.getString(R.string.profile_car_color_format, color)
    carYearText.text = user.carYear?.let { formatYear(it) } ?: ctx.getString(R.string.profile_car_year_unknown)

    val photo = user.carPhotoUrl
    carPhotoFrame.isVisible = !photo.isNullOrBlank()
    if (!photo.isNullOrBlank()) carPhoto.load(photo)
}

private fun formatCount(n: Int): String = String.format(Locale.FRANCE, "%d", n)

/** Years are printed without the French thousands separator ("2016", not "2 016"). */
private fun formatYear(y: Int): String = y.toString()
