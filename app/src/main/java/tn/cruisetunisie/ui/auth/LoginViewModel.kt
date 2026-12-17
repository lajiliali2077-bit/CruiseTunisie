package tn.cruisetunisie.ui.auth

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tn.cruisetunisie.core.Result
import tn.cruisetunisie.data.local.entities.UserEntity
import tn.cruisetunisie.data.repo.AuthRepo
import tn.cruisetunisie.ui.common.toMessageRes

enum class DemoAccount { MEMBER, ADMIN }

data class LoginUiState(
    val loading: Boolean = false,
    /** Demo account being created/seeded, null when no demo login is running. */
    val demoLoading: DemoAccount? = null,
    @StringRes val emailError: Int? = null,
    @StringRes val passwordError: Int? = null,
    /** One-shot global message (Snackbar); cleared with [LoginViewModel.onMessageShown]. */
    @StringRes val message: Int? = null,
    val success: Boolean = false,
) {
    val busy: Boolean get() = loading || demoLoading != null
}

class LoginViewModel(private val authRepo: AuthRepo) : ViewModel() {

    private val _state = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    fun login(email: String, password: String) {
        if (_state.value.busy) return
        val errors = AuthFormValidation.login(email, password)
        _state.update {
            it.copy(emailError = errors.email?.toMessageRes(), passwordError = errors.password?.toMessageRes())
        }
        if (!errors.isValid) return
        _state.update { it.copy(loading = true) }
        viewModelScope.launch {
            handle(authRepo.login(email.trim(), password))
        }
    }

    fun loginDemo(account: DemoAccount) {
        if (_state.value.busy) return
        _state.update { it.copy(demoLoading = account, emailError = null, passwordError = null) }
        viewModelScope.launch {
            handle(authRepo.loginDemo(admin = account == DemoAccount.ADMIN))
        }
    }

    /** Clears a field error as soon as the user edits that field. */
    fun clearEmailError() = _state.update { it.copy(emailError = null) }

    fun clearPasswordError() = _state.update { it.copy(passwordError = null) }

    fun onMessageShown() = _state.update { it.copy(message = null) }

    private fun handle(result: Result<UserEntity>) {
        _state.update {
            when (result) {
                is Result.Success -> it.copy(loading = false, demoLoading = null, success = true)
                is Result.Failure -> it.copy(loading = false, demoLoading = null, message = result.messageRes)
            }
        }
    }
}
