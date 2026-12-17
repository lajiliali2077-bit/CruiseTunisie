package tn.cruisetunisie.ui.profile

import android.os.Bundle
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.UiState
import tn.cruisetunisie.data.repo.Relation
import tn.cruisetunisie.databinding.FragmentUserProfileBinding

/** Read-only profile of another member (SPEC §5.5) with the friend action that matches our relation. */
class UserProfileFragment : BaseFragment<FragmentUserProfileBinding>(FragmentUserProfileBinding::inflate) {

    private val args: UserProfileFragmentArgs by navArgs()

    private val viewModel: UserProfileViewModel by viewModels { ProfileViewModelFactory(container, args.uid) }

    /** Relation currently shown, so the two buttons know what they do. */
    private var relation: Relation? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.userProfileToolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        binding.retryButton.setOnClickListener { viewModel.refresh() }
        binding.friendPrimaryButton.setOnClickListener { viewModel.onPrimaryAction() }
        binding.friendSecondaryButton.setOnClickListener {
            when (relation) {
                Relation.REQUEST_SENT -> viewModel.onPrimaryAction()
                Relation.REQUEST_RECEIVED -> viewModel.declineReceived()
                Relation.FRIEND -> confirmRemove()
                Relation.NONE, null -> Unit
            }
        }

        viewModel.state.collectWithLifecycle { render(it) }
        viewModel.busy.collectWithLifecycle { busy ->
            binding.friendPrimaryButton.isEnabled = !busy
            binding.friendSecondaryButton.isEnabled = !busy
        }
        viewModel.messages.collectWithLifecycle { showMessage(it) }
    }

    /** No bottom nav on this screen: pad for the status bar and the navigation bar. */
    override fun applyInsets(root: View) {
        val top = root.paddingTop
        val bottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, top + bars.top, v.paddingRight, bottom + bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun render(state: UiState<UserProfileUi>) {
        binding.userProfileProgress.isVisible = state is UiState.Loading
        binding.userProfileScroll.isVisible = state is UiState.Success
        binding.errorGroup.isVisible = state is UiState.Error || state is UiState.Empty
        when (state) {
            is UiState.Success -> bindUser(state.data)
            is UiState.Error -> binding.errorText.setText(state.messageRes)
            UiState.Empty -> binding.errorText.setText(R.string.profile_user_not_found)
            UiState.Loading -> Unit
        }
    }

    private fun bindUser(ui: UserProfileUi) {
        binding.userProfileToolbar.title = ui.user.displayName
        binding.header.bind(ui.user, ui.stats)
        binding.plate.bind(ui.user, mine = ui.relation == null)
        bindRelation(ui.relation)
    }

    private fun bindRelation(rel: Relation?) {
        relation = rel
        val status: Int?
        val primary: Int?
        val secondary: Int?
        when (rel) {
            null -> { status = null; primary = null; secondary = null }
            Relation.NONE -> { status = null; primary = R.string.profile_friend_add; secondary = null }
            Relation.REQUEST_SENT -> {
                status = R.string.profile_friend_sent; primary = null; secondary = R.string.profile_friend_cancel
            }
            Relation.REQUEST_RECEIVED -> {
                status = R.string.profile_friend_received
                primary = R.string.profile_friend_accept
                secondary = R.string.profile_friend_decline
            }
            Relation.FRIEND -> {
                status = R.string.profile_friend_is_friend; primary = null; secondary = R.string.profile_friend_remove
            }
        }
        binding.friendStatusText.isVisible = status != null
        status?.let { binding.friendStatusText.setText(it) }
        binding.friendActions.isVisible = primary != null || secondary != null
        binding.friendPrimaryButton.isVisible = primary != null
        primary?.let { binding.friendPrimaryButton.setText(it) }
        binding.friendSecondaryButton.isVisible = secondary != null
        secondary?.let { binding.friendSecondaryButton.setText(it) }
        binding.friendActionsGap.isVisible = primary != null && secondary != null
    }

    private fun confirmRemove() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.profile_friend_remove_title)
            .setMessage(R.string.profile_friend_remove_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.profile_friend_remove) { _, _ -> viewModel.removeFriend() }
            .show()
    }
}
