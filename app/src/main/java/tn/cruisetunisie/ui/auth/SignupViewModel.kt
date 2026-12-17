package tn.cruisetunisie.ui.auth

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tn.cruisetunisie.R
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.data.repo.AuthRepo
import tn.cruisetunisie.ui.common.toMessageRes

/** Field errors as French string resources (null = valid). */
data class SignupErrorMessages(
    @StringRes val username: Int? = null,
    @StringRes val displayName: Int? = null,
    @StringRes val email: Int? = null,
    @StringRes val password: Int? = null,
    @StringRes val confirmPassword: Int? = null,
    @StringRes val carBrand: Int? = null,
    @StringRes val carModel: Int? = null,
    @StringRes val carYear: Int? = null,
    @StringRes val carColor: Int? = null,
)

data class SignupUiState(
    val loading: Boolean = false,
    val carExpanded: Boolean = false,
    val errors: SignupErrorMessages = SignupErrorMessages(),
    @StringRes val message: Int? = null,
    val success: Boolean = false,
)

class SignupViewModel(private val authRepo: AuthRepo) : ViewModel() {

    private val _state = MutableStateFlow(SignupUiState())
    val state: StateFlow<SignupUiState> = _state.asStateFlow()

    fun toggleCar() = _state.update {
        val expanded = !it.carExpanded
        // Closing the section discards the car: its errors no longer apply.
        val errors = if (expanded) it.errors else it.errors.copy(carBrand = null, carModel = null, carYear = null, carColor = null)
        it.copy(carExpanded = expanded, errors = errors)
    }

    fun submit(input: SignupInput) {
        if (_state.value.loading) return
        val checked = input.copy(carEnabled = _state.value.carExpanded)
        val errors = AuthFormValidation.signup(checked)
        _state.update {
            it.copy(
                errors = SignupErrorMessages(
                    username = errors.username?.toMessageRes(),
                    displayName = errors.displayName?.toMessageRes(),
                    email = errors.email?.toMessageRes(),
                    password = errors.password?.toMessageRes(),
                    confirmPassword = errors.confirmPassword?.toMessageRes(),
                    carBrand = errors.carBrand?.toMessageRes(),
                    carModel = errors.carModel?.toMessageRes(),
                    carYear = errors.carYear?.toMessageRes(),
                    carColor = errors.carColor?.toMessageRes(),
                ),
            )
        }
        if (!errors.isValid) return
        _state.update { it.copy(loading = true) }
        viewModelScope.launch {
            when (val result = authRepo.signup(AuthFormValidation.toForm(checked))) {
                is Result.Success -> _state.update { it.copy(loading = false, success = true) }
                is Result.Failure -> _state.update { it.withFailure(result.messageRes) }
            }
        }
    }

    fun onMessageShown() = _state.update { it.copy(message = null) }

    /** Errors that belong to one field are shown under that field; the others as a global message. */
    private fun SignupUiState.withFailure(@StringRes res: Int): SignupUiState = when (res) {
        R.string.error_username_taken -> copy(loading = false, errors = errors.copy(username = res))
        R.string.error_email_in_use -> copy(loading = false, errors = errors.copy(email = res))
        R.string.error_weak_password -> copy(loading = false, errors = errors.copy(password = res))
        else -> copy(loading = false, message = res)
    }
}
