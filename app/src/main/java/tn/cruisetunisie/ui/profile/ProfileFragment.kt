package tn.cruisetunisie.ui.profile

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.DateFormats
import tn.cruisetunisie.core.UiState
import tn.cruisetunisie.databinding.FragmentProfileBinding

/**
 * "Mon profil" tab (SPEC §5.5): header, stats, car plate and the entry points to friends,
 * settings, administration (admins only) and logout. The bottom [FragmentProfileBinding.syncSection]
 * is the sync indicator (SPEC §5.8): pending changes, last sync and "Synchroniser maintenant".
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

        binding.syncNowButton.setOnClickListener { viewModel.syncNow() }
        binding.syncSection.isVisible = false

        viewModel.state.collectWithLifecycle { render(it) }
        viewModel.sync.collectWithLifecycle { renderSync(it) }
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

    /** Sync indicator (SPEC §5.8): status dot + text, last sync, spinner while the worker runs. */
    private fun renderSync(sync: SyncUi?) {
        binding.syncSection.isVisible = sync != null
        if (sync == null) return
        val dotAttr = if (sync.upToDate) R.attr.colorSuccess else R.attr.colorAccentAmber
        ViewCompat.setBackgroundTintList(
            binding.syncDot,
            ColorStateList.valueOf(MaterialColors.getColor(binding.syncDot, dotAttr)),
        )
        binding.syncStatusText.text = if (sync.upToDate) {
            getString(R.string.sync_up_to_date)
        } else {
            resources.getQuantityString(R.plurals.sync_pending, sync.pendingCount, sync.pendingCount)
        }
        binding.syncLastText.text = if (sync.showOffline) {
            getString(R.string.sync_offline)
        } else {
            lastSyncText(sync)
        }
        binding.syncProgress.visibility = if (sync.showProgress) View.VISIBLE else View.INVISIBLE
        binding.syncNowButton.isEnabled = !sync.showProgress
    }

    private fun lastSyncText(sync: SyncUi): String {
        val last = sync.lastSyncAt ?: return getString(R.string.sync_never)
        return when (val ago = DateFormats.ago(sync.nowMs, last)) {
            DateFormats.Ago.JustNow -> getString(R.string.sync_last_just_now)
            is DateFormats.Ago.Minutes -> resources.getQuantityString(R.plurals.sync_last_minutes, ago.n, ago.n)
            is DateFormats.Ago.Hours -> resources.getQuantityString(R.plurals.sync_last_hours, ago.n, ago.n)
            is DateFormats.Ago.Days -> resources.getQuantityString(R.plurals.sync_last_days, ago.n, ago.n)
        }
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
