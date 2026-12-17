package tn.cruisetunisie.ui.groups

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.navigation.fragment.findNavController
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.databinding.FragmentVoiceRoomBinding

/**
 * "Salon vocal & musique" (SPEC §5.2 and §7): placeholder « Bientôt disponible » until the owner
 * picks the feature. Shows the group name when it is already in Room.
 */
class VoiceRoomFragment : BaseFragment<FragmentVoiceRoomBinding>(FragmentVoiceRoomBinding::inflate) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.voiceToolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        val groupId = arguments?.getString(GroupDetailFragment.ARG_GROUP_ID).orEmpty()
        if (groupId.isNotEmpty()) {
            container.groupRepo.observeGroup(groupId).collectWithLifecycle { group ->
                binding.voiceGroupName.text = group?.name.orEmpty()
                binding.voiceGroupName.isVisible = group != null
            }
        }
    }
}
