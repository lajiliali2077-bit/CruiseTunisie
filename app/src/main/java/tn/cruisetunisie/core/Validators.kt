package tn.cruisetunisie.core

/** Kind of input error; the UI maps each value to a French string resource. */
enum class ValidationError { REQUIRED, INVALID_EMAIL, PASSWORD_TOO_SHORT, PASSWORDS_MISMATCH, INVALID_USERNAME, TOO_LONG, OUT_OF_RANGE }

/** Pure input validators: each returns null when the value is valid. */
object Validators {

    const val PASSWORD_MIN = 8
    const val USERNAME_MIN = 3
    const val USERNAME_MAX = 20
    const val DISPLAY_NAME_MAX = 40
    const val CAR_YEAR_MIN = 1950
    const val CAR_YEAR_MAX = 2027

    private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}$")
    private val USERNAME_REGEX = Regex("^[a-z0-9_.]+$")

    fun normalizeUsername(s: String): String = s.trim().lowercase()

    fun required(s: String?): ValidationError? = if (s.isNullOrBlank()) ValidationError.REQUIRED else null

    fun email(s: String?): ValidationError? {
        if (s.isNullOrBlank()) return ValidationError.REQUIRED
        return if (EMAIL_REGEX.matches(s.trim())) null else ValidationError.INVALID_EMAIL
    }

    /** At least 8 characters, with at least one letter and one digit. */
    fun password(s: String?): ValidationError? {
        if (s.isNullOrEmpty()) return ValidationError.REQUIRED
        if (s.length < PASSWORD_MIN) return ValidationError.PASSWORD_TOO_SHORT
        if (s.none { it.isLetter() } || s.none { it.isDigit() }) return ValidationError.PASSWORD_TOO_SHORT
        return null
    }

    fun passwordsMatch(a: String?, b: String?): ValidationError? {
        if (b.isNullOrEmpty()) return ValidationError.REQUIRED
        return if (a == b) null else ValidationError.PASSWORDS_MISMATCH
    }

    /** 3–20 chars, only a-z 0-9 _ . after trim + lowercase. */
    fun username(s: String?): ValidationError? {
        if (s.isNullOrBlank()) return ValidationError.REQUIRED
        val u = normalizeUsername(s)
        if (u.length !in USERNAME_MIN..USERNAME_MAX) return ValidationError.INVALID_USERNAME
        return if (USERNAME_REGEX.matches(u)) null else ValidationError.INVALID_USERNAME
    }

    fun displayName(s: String?): ValidationError? {
        if (s.isNullOrBlank()) return ValidationError.REQUIRED
        return maxLength(s.trim(), DISPLAY_NAME_MAX)
    }

    fun maxLength(s: String?, n: Int): ValidationError? =
        if ((s?.length ?: 0) > n) ValidationError.TOO_LONG else null

    fun intRange(value: Int?, min: Int, max: Int): ValidationError? = when {
        value == null -> ValidationError.REQUIRED
        value !in min..max -> ValidationError.OUT_OF_RANGE
        else -> null
    }

    /** Optional: null is allowed, otherwise 1950..2027. */
    fun carYear(y: Int?): ValidationError? = if (y == null) null else intRange(y, CAR_YEAR_MIN, CAR_YEAR_MAX)
}
