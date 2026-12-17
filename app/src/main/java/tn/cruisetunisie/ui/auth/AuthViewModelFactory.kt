package tn.cruisetunisie.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import tn.cruisetunisie.AppContainer

/** Manual dependency injection: builds the auth ViewModels from the [AppContainer]. */
class AuthViewModelFactory(private val container: AppContainer) : ViewModelProvider.Factory {

    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val vm: ViewModel = when {
            modelClass.isAssignableFrom(SplashViewModel::class.java) -> SplashViewModel(container.authRepo)
            modelClass.isAssignableFrom(LoginViewModel::class.java) -> LoginViewModel(container.authRepo)
            modelClass.isAssignableFrom(SignupViewModel::class.java) -> SignupViewModel(container.authRepo)
            else -> throw IllegalArgumentException("Unknown ViewModel ${modelClass.name}")
        }
        return modelClass.cast(vm)!!
    }
}
