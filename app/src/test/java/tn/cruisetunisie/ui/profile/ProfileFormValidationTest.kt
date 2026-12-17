package tn.cruisetunisie.ui.profile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tn.cruisetunisie.core.ValidationError
import tn.cruisetunisie.data.local.entities.FriendStatus
import tn.cruisetunisie.data.local.entities.Role
import tn.cruisetunisie.data.local.entities.UserEntity
import tn.cruisetunisie.data.repo.Relation

class ProfileFormValidationTest {

    private val user = UserEntity(
        uid = "u1",
        username = "sami",
        displayName = "Sami",
        email = "sami@example.tn",
        role = Role.MEMBER,
        carBrand = "Volkswagen",
        carModel = "Golf 7 GTI",
        carYear = 2016,
        carColor = "Blanc",
        carPhotoUrl = "https://img/golf.jpg",
        avatarUrl = "https://img/sami.jpg",
        createdAt = 1L,
        updatedAt = 1L,
    )

    @Test
    fun validProfileWithoutCar_isValid() {
        assertTrue(ProfileFormValidation.validate(ProfileInput(displayName = " Sami ", bio = "")).isValid)
    }

    @Test
    fun displayName_isRequired() {
        assertEquals(ValidationError.REQUIRED, ProfileFormValidation.validate(ProfileInput("  ", "")).displayName)
    }

    @Test
    fun bio_over160Chars_isTooLong() {
        val ok = ProfileFormValidation.validate(ProfileInput("Sami", "a".repeat(160)))
        val tooLong = ProfileFormValidation.validate(ProfileInput("Sami", "a".repeat(161)))
        assertNull(ok.bio)
        assertEquals(ValidationError.TOO_LONG, tooLong.bio)
    }

    @Test
    fun oneCarField_makesBrandAndModelRequired() {
        val errors = ProfileFormValidation.validate(ProfileInput("Sami", "", carColor = "Rouge"))
        assertEquals(ValidationError.REQUIRED, errors.carBrand)
        assertEquals(ValidationError.REQUIRED, errors.carModel)
        assertFalse(errors.isValid)
    }

    @Test
    fun carYear_mustBeNumberInRange() {
        fun yearError(y: String) =
            ProfileFormValidation.validate(ProfileInput("Sami", "", "Fiat", "Punto", carYear = y)).carYear
        assertNull(yearError(""))
        assertNull(yearError("2008"))
        assertEquals(ValidationError.OUT_OF_RANGE, yearError("1900"))
        assertEquals(ValidationError.OUT_OF_RANGE, yearError("deux mille"))
    }

    @Test
    fun fromUser_thenApplyTo_keepsProfileUnchanged() {
        val input = ProfileFormValidation.fromUser(user)
        assertEquals(user, ProfileFormValidation.applyTo(user, input))
    }

    @Test
    fun applyTo_trimsAndUsesNewPhotoUrls() {
        val input = ProfileInput(" Sami B. ", " Golf du Sahel ", " Seat ", " Leon Cupra ", " 2019 ", "  ")
        val result = ProfileFormValidation.applyTo(user, input, avatarUrl = "new-avatar", carPhotoUrl = "new-car")
        assertEquals("Sami B.", result.displayName)
        assertEquals("Golf du Sahel", result.bio)
        assertEquals("Seat", result.carBrand)
        assertEquals("Leon Cupra", result.carModel)
        assertEquals(2019, result.carYear)
        assertNull(result.carColor)
        assertEquals("new-avatar", result.avatarUrl)
        assertEquals("new-car", result.carPhotoUrl)
        assertEquals(Role.MEMBER, result.role)
        assertEquals("sami", result.username)
    }

    @Test
    fun applyTo_withoutCar_clearsCarAndItsPhoto() {
        val result = ProfileFormValidation.applyTo(user, ProfileInput("Sami", ""))
        assertNull(result.carBrand)
        assertNull(result.carModel)
        assertNull(result.carYear)
        assertNull(result.carPhotoUrl)
        assertEquals(user.avatarUrl, result.avatarUrl)
    }

    @Test
    fun relation_fromFriendship() {
        assertNull(ProfileRelation.resolve("me", "me", null, null))
        assertEquals(Relation.NONE, ProfileRelation.resolve("me", "a", null, null))
        assertEquals(Relation.FRIEND, ProfileRelation.resolve("me", "a", FriendStatus.ACCEPTED, "a"))
        assertEquals(Relation.REQUEST_SENT, ProfileRelation.resolve("me", "a", FriendStatus.PENDING, "me"))
        assertEquals(Relation.REQUEST_RECEIVED, ProfileRelation.resolve("me", "a", FriendStatus.PENDING, "a"))
    }
}
