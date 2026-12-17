package tn.cruisetunisie.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ValidatorsTest {

    @Test fun email() {
        assertNull(Validators.email("ali@cruise.tn"))
        assertNull(Validators.email("  a.b+c@mail.example.com "))
        assertEquals(ValidationError.REQUIRED, Validators.email(""))
        assertEquals(ValidationError.REQUIRED, Validators.email(null))
        assertEquals(ValidationError.INVALID_EMAIL, Validators.email("ali@"))
        assertEquals(ValidationError.INVALID_EMAIL, Validators.email("ali.cruise.tn"))
        assertEquals(ValidationError.INVALID_EMAIL, Validators.email("ali@cruise"))
    }

    @Test fun password() {
        assertNull(Validators.password("abcdefg1"))
        assertEquals(ValidationError.REQUIRED, Validators.password(""))
        assertEquals(ValidationError.PASSWORD_TOO_SHORT, Validators.password("abc12"))
        assertEquals(ValidationError.PASSWORD_TOO_SHORT, Validators.password("abcdefgh"))
        assertEquals(ValidationError.PASSWORD_TOO_SHORT, Validators.password("12345678"))
    }

    @Test fun passwordsMatch() {
        assertNull(Validators.passwordsMatch("abcdefg1", "abcdefg1"))
        assertEquals(ValidationError.PASSWORDS_MISMATCH, Validators.passwordsMatch("abcdefg1", "abcdefg2"))
        assertEquals(ValidationError.REQUIRED, Validators.passwordsMatch("abcdefg1", ""))
    }

    @Test fun username() {
        assertNull(Validators.username("ali_92"))
        assertNull(Validators.username("  Ali.Turbo "))
        assertNull(Validators.username("abc"))
        assertNull(Validators.username("a".repeat(20)))
        assertEquals(ValidationError.REQUIRED, Validators.username("  "))
        assertEquals(ValidationError.INVALID_USERNAME, Validators.username("ab"))
        assertEquals(ValidationError.INVALID_USERNAME, Validators.username("a".repeat(21)))
        assertEquals(ValidationError.INVALID_USERNAME, Validators.username("ali-92"))
        assertEquals(ValidationError.INVALID_USERNAME, Validators.username("ali 92"))
        assertEquals(ValidationError.INVALID_USERNAME, Validators.username("élodie"))
        assertEquals("ali.turbo", Validators.normalizeUsername("  Ali.Turbo "))
    }

    @Test fun displayName() {
        assertNull(Validators.displayName("Ali Ben Salah"))
        assertEquals(ValidationError.REQUIRED, Validators.displayName(" "))
        assertNull(Validators.displayName("x".repeat(40)))
        assertEquals(ValidationError.TOO_LONG, Validators.displayName("x".repeat(41)))
    }

    @Test fun requiredAndMaxLength() {
        assertEquals(ValidationError.REQUIRED, Validators.required(null))
        assertEquals(ValidationError.REQUIRED, Validators.required(" "))
        assertNull(Validators.required("ok"))
        assertNull(Validators.maxLength("abc", 3))
        assertEquals(ValidationError.TOO_LONG, Validators.maxLength("abcd", 3))
        assertNull(Validators.maxLength(null, 3))
    }

    @Test fun intRangeAndCarYear() {
        assertNull(Validators.intRange(5, 1, 10))
        assertNull(Validators.intRange(1, 1, 10))
        assertNull(Validators.intRange(10, 1, 10))
        assertEquals(ValidationError.OUT_OF_RANGE, Validators.intRange(11, 1, 10))
        assertEquals(ValidationError.REQUIRED, Validators.intRange(null, 1, 10))
        assertNull(Validators.carYear(null))
        assertNull(Validators.carYear(1950))
        assertNull(Validators.carYear(2027))
        assertEquals(ValidationError.OUT_OF_RANGE, Validators.carYear(1949))
        assertEquals(ValidationError.OUT_OF_RANGE, Validators.carYear(2028))
    }
}
