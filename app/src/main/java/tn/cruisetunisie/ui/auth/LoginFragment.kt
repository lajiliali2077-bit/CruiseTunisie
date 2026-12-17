package tn.cruisetunisie.ui.auth

import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.databinding.FragmentLoginBinding

/** Email/password login, link to sign-up, and the two demo accounts required by SPEC §5.1. */
class LoginFragment : BaseFragment<FragmentLoginBinding>(FragmentLoginBinding::inflate) {

    private val viewModel: LoginViewModel by viewModels { AuthViewModelFactory(container) }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        with(binding) {
            emailInput.doAfterTextChanged { if (emailLayout.error != null) viewModel.clearEmailError() }
            passwordInput.doAfterTextChanged { if (passwordLayout.error != null) viewModel.clearPasswordError() }
            passwordInput.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    submit()
                    true
                } else {
                    false
                }
            }
            loginButton.setOnClickListener { submit() }
            goSignupButton.setOnClickListener {
                if (findNavController().currentDestination?.id == R.id.loginFragment) {
                    findNavController().navigate(R.id.action_login_to_signup)
                }
            }
            demoMemberButton.setOnClickListener { viewModel.loginDemo(DemoAccount.MEMBER) }
            demoAdminButton.setOnClickListener { viewModel.loginDemo(DemoAccount.ADMIN) }
        }
        viewModel.state.collectWithLifecycle(::render)
    }

    private fun submit() {
        viewModel.login(
            email = binding.emailInput.text?.toString().orEmpty(),
            password = binding.passwordInput.text?.toString().orEmpty(),
        )
    }

    private fun render(state: LoginUiState): Unit = with(binding) {
        emailLayout.error = state.emailError?.let { getString(it) }
        passwordLayout.error = state.passwordError?.let { getString(it) }

        val busy = state.busy
        emailInput.isEnabled = !busy
        passwordInput.isEnabled = !busy
        goSignupButton.isEnabled = !busy

        loginButton.isEnabled = !busy
        loginButton.text = if (state.loading) "" else getString(R.string.login_action)
        loginProgress.isVisible = state.loading

        val memberLoading = state.demoLoading == DemoAccount.MEMBER
        val adminLoading = state.demoLoading == DemoAccount.ADMIN
        demoMemberButton.isEnabled = !busy
        demoAdminButton.isEnabled = !busy
        demoMemberButton.text = if (memberLoading) "" else getString(R.string.login_demo_member)
        demoAdminButton.text = if (adminLoading) "" else getString(R.string.login_demo_admin)
        demoMemberProgress.isVisible = memberLoading
        demoAdminProgress.isVisible = adminLoading

        state.message?.let {
            showMessage(it)
            viewModel.onMessageShown()
        }
        if (state.success && findNavController().currentDestination?.id == R.id.loginFragment) {
            findNavController().navigate(R.id.action_login_to_home)
        }
    }

    /** Edge-to-edge: status bar on top, navigation bar or keyboard at the bottom (no bottom nav on this screen). */
    override fun applyInsets(root: View) {
        val scroll = binding.loginScroll
        val top = scroll.paddingTop
        val bottom = scroll.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            scroll.setPadding(bars.left, top + bars.top, bars.right, bottom + bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }
}
