package tn.cruisetunisie.ui.auth

import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.textfield.TextInputLayout
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.Validators
import tn.cruisetunisie.databinding.FragmentSignupBinding

/** Sign-up form (SPEC §5.1): unique username, display name, email, password twice, optional car. */
class SignupFragment : BaseFragment<FragmentSignupBinding>(FragmentSignupBinding::inflate) {

    private val viewModel: SignupViewModel by viewModels { AuthViewModelFactory(container) }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        with(binding) {
            signupToolbar.setNavigationOnClickListener { findNavController().navigateUp() }
            goLoginButton.setOnClickListener { findNavController().navigateUp() }
            carYearLayout.helperText =
                getString(R.string.signup_car_year_helper, Validators.CAR_YEAR_MIN, Validators.CAR_YEAR_MAX)
            carToggleButton.setOnClickListener { viewModel.toggleCar() }
            signupButton.setOnClickListener { submit() }
            onDone(confirmInput)
            onDone(carColorInput)
        }
        viewModel.state.collectWithLifecycle(::render)
    }

    private fun onDone(input: EditText) {
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else {
                false
            }
        }
    }

    private fun submit() = with(binding) {
        viewModel.submit(
            SignupInput(
                username = usernameInput.value(),
                displayName = displayNameInput.value(),
                email = emailInput.value(),
                password = passwordInput.value(),
                confirmPassword = confirmInput.value(),
                carBrand = carBrandInput.value(),
                carModel = carModelInput.value(),
                carYear = carYearInput.value(),
                carColor = carColorInput.value(),
            ),
        )
    }

    private fun EditText.value(): String = text?.toString().orEmpty()

    private fun render(state: SignupUiState): Unit = with(binding) {
        val e = state.errors
        usernameLayout.showError(e.username)
        displayNameLayout.showError(e.displayName)
        emailLayout.showError(e.email)
        passwordLayout.showError(e.password)
        confirmLayout.showError(e.confirmPassword)
        carBrandLayout.showError(e.carBrand)
        carModelLayout.showError(e.carModel)
        carYearLayout.showError(e.carYear)
        carColorLayout.showError(e.carColor)

        carFields.isVisible = state.carExpanded
        carToggleButton.setText(if (state.carExpanded) R.string.signup_car_remove else R.string.signup_car_add)
        // The last field of the form submits on "done": the confirmation field when the car section is closed.
        confirmInput.imeOptions = if (state.carExpanded) EditorInfo.IME_ACTION_NEXT else EditorInfo.IME_ACTION_DONE

        val loading = state.loading
        listOf(
            usernameInput, displayNameInput, emailInput, passwordInput, confirmInput,
            carBrandInput, carModelInput, carYearInput, carColorInput,
        ).forEach { it.isEnabled = !loading }
        carToggleButton.isEnabled = !loading
        goLoginButton.isEnabled = !loading
        signupButton.isEnabled = !loading
        signupButton.text = if (loading) "" else getString(R.string.signup_action)
        signupProgress.isVisible = loading

        state.message?.let {
            showMessage(it)
            viewModel.onMessageShown()
        }
        if (state.success && findNavController().currentDestination?.id == R.id.signupFragment) {
            findNavController().navigate(R.id.action_signup_to_home)
        }
    }

    /** Keeps the helper text when there is no error (error replaces it while shown). */
    private fun TextInputLayout.showError(res: Int?) {
        error = res?.let { getString(it) }
        isErrorEnabled = res != null
    }

    /** Edge-to-edge: status bar above the toolbar, navigation bar or keyboard below the form. */
    override fun applyInsets(root: View) {
        val scroll = binding.signupScroll
        val bottom = scroll.paddingBottom
        val top = root.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.updatePadding(left = bars.left, top = top + bars.top, right = bars.right)
            scroll.updatePadding(bottom = bottom + bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }
}
