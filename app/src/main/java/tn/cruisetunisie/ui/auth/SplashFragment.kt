package tn.cruisetunisie.ui.auth

import android.os.Bundle
import android.view.View
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import kotlinx.coroutines.flow.filterNotNull
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.databinding.FragmentSplashBinding

/** Start destination: wordmark + taillight streak while the session is restored, then Home or Login. */
class SplashFragment : BaseFragment<FragmentSplashBinding>(FragmentSplashBinding::inflate) {

    private val viewModel: SplashViewModel by viewModels { AuthViewModelFactory(container) }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewModel.destination.filterNotNull().collectWithLifecycle { destination ->
            val nav = findNavController()
            if (nav.currentDestination?.id != R.id.splashFragment) return@collectWithLifecycle
            when (destination) {
                SplashDestination.HOME -> nav.navigate(R.id.action_splash_to_home)
                SplashDestination.LOGIN -> nav.navigate(R.id.action_splash_to_login)
            }
        }
    }
}
