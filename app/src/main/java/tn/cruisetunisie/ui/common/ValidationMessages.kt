package tn.cruisetunisie.ui.common

import androidx.annotation.StringRes
import tn.cruisetunisie.R
import tn.cruisetunisie.core.ValidationError

/** Maps a pure [ValidationError] (core, JVM-testable) to its French message in strings_validation.xml. */
@StringRes
fun ValidationError.toMessageRes(): Int = when (this) {
    ValidationError.REQUIRED -> R.string.validation_required
    ValidationError.INVALID_EMAIL -> R.string.validation_invalid_email
    ValidationError.PASSWORD_TOO_SHORT -> R.string.validation_password_too_short
    ValidationError.PASSWORDS_MISMATCH -> R.string.validation_passwords_mismatch
    ValidationError.INVALID_USERNAME -> R.string.validation_invalid_username
    ValidationError.TOO_LONG -> R.string.validation_too_long
    ValidationError.OUT_OF_RANGE -> R.string.validation_out_of_range
}
