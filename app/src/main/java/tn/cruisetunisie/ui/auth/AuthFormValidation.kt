package tn.cruisetunisie.ui.auth

import tn.cruisetunisie.core.ValidationError
import tn.cruisetunisie.core.Validators
import tn.cruisetunisie.data.repo.SignupForm

/** Raw text typed in the sign-up screen (no Android types: validated on the JVM). */
data class SignupInput(
    val username: String,
    val displayName: String,
    val email: String,
    val password: String,
    val confirmPassword: String,
    val carEnabled: Boolean = false,
    val carBrand: String = "",
    val carModel: String = "",
    val carYear: String = "",
    val carColor: String = "",
)

data class LoginFieldErrors(
    val email: ValidationError? = null,
    val password: ValidationError? = null,
) {
    val isValid: Boolean get() = email == null && password == null
}

data class SignupFieldErrors(
    val username: ValidationError? = null,
    val displayName: ValidationError? = null,
    val email: ValidationError? = null,
    val password: ValidationError? = null,
    val confirmPassword: ValidationError? = null,
    val carBrand: ValidationError? = null,
    val carModel: ValidationError? = null,
    val carYear: ValidationError? = null,
    val carColor: ValidationError? = null,
) {
    val isValid: Boolean
        get() = listOf(username, displayName, email, password, confirmPassword, carBrand, carModel, carYear, carColor)
            .all { it == null }
}

/** Pure form rules for login and sign-up, built on core [Validators]. */
object AuthFormValidation {

    const val CAR_TEXT_MAX = 30

    /** Login only checks the format: password strength rules apply at sign-up, not to existing accounts. */
    fun login(email: String, password: String): LoginFieldErrors = LoginFieldErrors(
        email = Validators.email(email),
        password = Validators.required(password),
    )

    /**
     * The car section is optional: when it is closed or left completely empty, no car is saved and no car error is
     * raised. As soon as one car field is filled, brand and model become required.
     */
    fun signup(input: SignupInput): SignupFieldErrors {
        val car = hasCar(input)
        return SignupFieldErrors(
            username = Validators.username(input.username),
            displayName = Validators.displayName(input.displayName),
            email = Validators.email(input.email),
            password = Validators.password(input.password),
            confirmPassword = Validators.passwordsMatch(input.password, input.confirmPassword),
            carBrand = if (car) Validators.required(input.carBrand) ?: Validators.maxLength(input.carBrand.trim(), CAR_TEXT_MAX) else null,
            carModel = if (car) Validators.required(input.carModel) ?: Validators.maxLength(input.carModel.trim(), CAR_TEXT_MAX) else null,
            carYear = if (car) yearError(input.carYear) else null,
            carColor = if (car) Validators.maxLength(input.carColor.trim(), CAR_TEXT_MAX) else null,
        )
    }

    fun hasCar(input: SignupInput): Boolean = input.carEnabled &&
        listOf(input.carBrand, input.carModel, input.carYear, input.carColor).any { it.isNotBlank() }

    /** Blank year is allowed; anything that is not a number in range is OUT_OF_RANGE. */
    private fun yearError(raw: String): ValidationError? {
        if (raw.isBlank()) return null
        val year = raw.trim().toIntOrNull() ?: return ValidationError.OUT_OF_RANGE
        return Validators.carYear(year)
    }

    /** Builds the repository form from a valid input (call only when [signup] returned no error). */
    fun toForm(input: SignupInput): SignupForm {
        val car = hasCar(input)
        return SignupForm(
            username = Validators.normalizeUsername(input.username),
            displayName = input.displayName.trim(),
            email = input.email.trim(),
            password = input.password,
            carBrand = if (car) input.carBrand.trim() else null,
            carModel = if (car) input.carModel.trim() else null,
            carYear = if (car) input.carYear.trim().toIntOrNull() else null,
            carColor = if (car) input.carColor.trim().ifBlank { null } else null,
        )
    }
}
