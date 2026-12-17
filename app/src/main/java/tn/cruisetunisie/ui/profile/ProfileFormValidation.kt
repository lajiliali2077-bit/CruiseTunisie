package tn.cruisetunisie.ui.profile

import tn.cruisetunisie.core.ValidationError
import tn.cruisetunisie.core.Validators
import tn.cruisetunisie.data.local.entities.FriendStatus
import tn.cruisetunisie.data.local.entities.UserEntity
import tn.cruisetunisie.data.repo.Relation

/** Raw text typed in the edit-profile screen (no Android types: validated on the JVM). */
data class ProfileInput(
    val displayName: String,
    val bio: String,
    val carBrand: String = "",
    val carModel: String = "",
    val carYear: String = "",
    val carColor: String = "",
)

data class ProfileFieldErrors(
    val displayName: ValidationError? = null,
    val bio: ValidationError? = null,
    val carBrand: ValidationError? = null,
    val carModel: ValidationError? = null,
    val carYear: ValidationError? = null,
    val carColor: ValidationError? = null,
) {
    val isValid: Boolean
        get() = listOf(displayName, bio, carBrand, carModel, carYear, carColor).all { it == null }
}

/** Pure rules of the edit-profile form, built on core [Validators]. */
object ProfileFormValidation {

    const val BIO_MAX = 160
    const val CAR_TEXT_MAX = 30

    /**
     * The car is optional: all four fields empty means "no car". As soon as one field is filled,
     * brand and model become required (same rule as sign-up).
     */
    fun validate(input: ProfileInput): ProfileFieldErrors {
        val car = hasCar(input)
        return ProfileFieldErrors(
            displayName = Validators.displayName(input.displayName),
            bio = Validators.maxLength(input.bio.trim(), BIO_MAX),
            carBrand = if (car) Validators.required(input.carBrand) ?: Validators.maxLength(input.carBrand.trim(), CAR_TEXT_MAX) else null,
            carModel = if (car) Validators.required(input.carModel) ?: Validators.maxLength(input.carModel.trim(), CAR_TEXT_MAX) else null,
            carYear = if (car) yearError(input.carYear) else null,
            carColor = if (car) Validators.maxLength(input.carColor.trim(), CAR_TEXT_MAX) else null,
        )
    }

    fun hasCar(input: ProfileInput): Boolean =
        listOf(input.carBrand, input.carModel, input.carYear, input.carColor).any { it.isNotBlank() }

    /** Pre-fills the form from the stored profile. */
    fun fromUser(user: UserEntity): ProfileInput = ProfileInput(
        displayName = user.displayName,
        bio = user.bio,
        carBrand = user.carBrand.orEmpty(),
        carModel = user.carModel.orEmpty(),
        carYear = user.carYear?.toString().orEmpty(),
        carColor = user.carColor.orEmpty(),
    )

    /**
     * Applies a valid input (and optional new photo URLs) to [user]. Without a car, the car photo is
     * dropped too. Role, banned, username and e-mail are never touched here.
     */
    fun applyTo(user: UserEntity, input: ProfileInput, avatarUrl: String? = user.avatarUrl, carPhotoUrl: String? = user.carPhotoUrl): UserEntity {
        val car = hasCar(input)
        return user.copy(
            displayName = input.displayName.trim(),
            bio = input.bio.trim(),
            carBrand = if (car) input.carBrand.trim() else null,
            carModel = if (car) input.carModel.trim() else null,
            carYear = if (car) input.carYear.trim().toIntOrNull() else null,
            carColor = if (car) input.carColor.trim().ifBlank { null } else null,
            carPhotoUrl = if (car) carPhotoUrl else null,
            avatarUrl = avatarUrl,
        )
    }

    /** Blank year is allowed; anything that is not a number in range is OUT_OF_RANGE. */
    private fun yearError(raw: String): ValidationError? {
        if (raw.isBlank()) return null
        val year = raw.trim().toIntOrNull() ?: return ValidationError.OUT_OF_RANGE
        return Validators.carYear(year)
    }
}

/** Relation between me and the profile I am looking at, from our friendship document (if any). */
object ProfileRelation {

    /**
     * Null when [otherUid] is me. No friendship: NONE; ACCEPTED: FRIEND; PENDING: REQUEST_SENT when I am
     * the requester, REQUEST_RECEIVED otherwise.
     */
    fun resolve(myUid: String, otherUid: String, status: FriendStatus?, requesterId: String?): Relation? = when {
        otherUid == myUid -> null
        status == null -> Relation.NONE
        status == FriendStatus.ACCEPTED -> Relation.FRIEND
        requesterId == myUid -> Relation.REQUEST_SENT
        else -> Relation.REQUEST_RECEIVED
    }
}
