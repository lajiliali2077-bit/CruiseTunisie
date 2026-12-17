package tn.cruisetunisie.ui.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tn.cruisetunisie.core.ValidationError

class AuthFormValidationTest {

    private val valid = SignupInput(
        username = "  Sami_B.92 ",
        displayName = " Sami B. ",
        email = " sami@example.tn ",
        password = "Cruise2026",
        confirmPassword = "Cruise2026",
    )

    @Test
    fun login_requiresValidEmailAndNonEmptyPassword() {
        val errors = AuthFormValidation.login("pas-un-email", "")
        assertEquals(ValidationError.INVALID_EMAIL, errors.email)
        assertEquals(ValidationError.REQUIRED, errors.password)
        assertFalse(errors.isValid)
    }

    @Test
    fun login_doesNotApplySignupStrengthRules() {
        assertTrue(AuthFormValidation.login("membre@cruisetunisie.tn", "abc").isValid)
    }

    @Test
    fun signup_validInputWithoutCar_hasNoError() {
        assertTrue(AuthFormValidation.signup(valid).isValid)
    }

    @Test
    fun signup_reportsEachInvalidField() {
        val errors = AuthFormValidation.signup(
            SignupInput(username = "a!", displayName = "", email = "x@", password = "court", confirmPassword = "autre"),
        )
        assertEquals(ValidationError.INVALID_USERNAME, errors.username)
        assertEquals(ValidationError.REQUIRED, errors.displayName)
        assertEquals(ValidationError.INVALID_EMAIL, errors.email)
        assertEquals(ValidationError.PASSWORD_TOO_SHORT, errors.password)
        assertEquals(ValidationError.PASSWORDS_MISMATCH, errors.confirmPassword)
    }

    @Test
    fun signup_closedCarSection_ignoresCarFields() {
        val input = valid.copy(carEnabled = false, carYear = "abcd")
        assertTrue(AuthFormValidation.signup(input).isValid)
        val form = AuthFormValidation.toForm(input)
        assertNull(form.carBrand)
        assertNull(form.carYear)
    }

    @Test
    fun signup_openButEmptyCarSection_meansNoCar() {
        val input = valid.copy(carEnabled = true)
        assertTrue(AuthFormValidation.signup(input).isValid)
        assertNull(AuthFormValidation.toForm(input).carModel)
    }

    @Test
    fun signup_partialCar_requiresBrandAndModel_andChecksYear() {
        val errors = AuthFormValidation.signup(valid.copy(carEnabled = true, carYear = "1890"))
        assertEquals(ValidationError.REQUIRED, errors.carBrand)
        assertEquals(ValidationError.REQUIRED, errors.carModel)
        assertEquals(ValidationError.OUT_OF_RANGE, errors.carYear)
    }

    @Test
    fun signup_nonNumericYear_isOutOfRange() {
        val errors = AuthFormValidation.signup(valid.copy(carEnabled = true, carBrand = "Golf", carModel = "GTI", carYear = "20x0"))
        assertEquals(ValidationError.OUT_OF_RANGE, errors.carYear)
    }

    @Test
    fun toForm_normalizesAndTrims() {
        val input = valid.copy(carEnabled = true, carBrand = " Volkswagen ", carModel = "Golf 7 GTI", carYear = " 2016 ", carColor = " ")
        val form = AuthFormValidation.toForm(input)
        assertEquals("sami_b.92", form.username)
        assertEquals("Sami B.", form.displayName)
        assertEquals("sami@example.tn", form.email)
        assertEquals("Volkswagen", form.carBrand)
        assertEquals(2016, form.carYear)
        assertNull(form.carColor)
    }
}
