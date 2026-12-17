package tn.cruisetunisie.ui.profile

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.UiState
import tn.cruisetunisie.databinding.FragmentProfileBinding

/**
 * "Mon profil" tab (SPEC §5.5): header, stats, car plate and the entry points to friends,
 * settings, administration (admins only) and logout. The bottom [FragmentProfileBinding.syncSection]
 * is reserved for the sync indicator of Phase 9.
 */
class ProfileFragment : BaseFragment<FragmentProfileBinding>(FragmentProfileBinding::inflate) {

    private val viewModel: ProfileViewModel by viewModels { ProfileViewModelFactory(container) }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.profileToolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_edit_profile) {
                openEdit()
                true
            } else {
                false
            }
        }
        binding.friendsRow.setOnClickListener { navigate(R.id.action_profile_to_friends) }
        binding.settingsRow.setOnClickListener { navigate(R.id.action_profile_to_settings) }
        binding.adminRow.setOnClickListener { navigate(R.id.action_profile_to_admin) }
        binding.logoutButton.setOnClickListener { confirmLogout() }
        binding.errorLogoutButton.setOnClickListener { confirmLogout() }
        binding.retryButton.setOnClickListener { viewModel.refresh() }

        viewModel.state.collectWithLifecycle { render(it) }
        viewModel.loggingOut.collectWithLifecycle { busy ->
            binding.logoutButton.isEnabled = !busy
            binding.errorLogoutButton.isEnabled = !busy
        }
        viewModel.events.collectWithLifecycle { event ->
            when (event) {
                ProfileEvent.LoggedOut -> navigate(R.id.action_profile_to_login)
                is ProfileEvent.Message -> showMessage(event.res)
            }
        }
    }

    private fun render(state: UiState<ProfileUi>) {
        binding.profileProgress.isVisible = state is UiState.Loading
        binding.profileScroll.isVisible = state is UiState.Success
        binding.errorGroup.isVisible = state is UiState.Error || state is UiState.Empty
        binding.profileToolbar.menu.findItem(R.id.action_edit_profile)?.isVisible = state is UiState.Success
        when (state) {
            is UiState.Success -> bindProfile(state.data)
            is UiState.Error -> binding.errorText.setText(state.messageRes)
            UiState.Empty -> binding.errorText.setText(R.string.profile_load_error)
            UiState.Loading -> Unit
        }
    }

    private fun bindProfile(ui: ProfileUi) {
        binding.header.bind(ui.user, ui.stats)
        binding.plate.bind(ui.user, mine = true, onAddCar = ::openEdit)
        binding.bannedBanner.isVisible = ui.user.banned
        binding.adminGroup.isVisible = ui.isAdmin
        binding.pendingBadge.isVisible = ui.pendingRequests > 0
        binding.pendingBadge.text = resources.getQuantityString(
            R.plurals.profile_pending_requests,
            ui.pendingRequests,
            ui.pendingRequests,
        )
    }

    private fun openEdit() = navigate(R.id.action_profile_to_editProfile)

    /** Ignores double taps that would fire the same action twice. */
    private fun navigate(actionId: Int) {
        val nav = findNavController()
        if (nav.currentDestination?.id == R.id.profileFragment) nav.navigate(actionId)
    }

    private fun confirmLogout() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.profile_logout_title)
            .setMessage(R.string.profile_logout_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.profile_logout_confirm) { _, _ -> viewModel.logout() }
            .show()
    }
}
