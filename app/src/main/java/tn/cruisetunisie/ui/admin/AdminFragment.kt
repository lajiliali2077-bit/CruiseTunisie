package tn.cruisetunisie.ui.admin

import android.os.Bundle
import android.view.View
import androidx.navigation.fragment.findNavController
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.RolePolicy
import tn.cruisetunisie.databinding.FragmentPlaceholderBinding

/** Administration entry point: placeholder until the admin dashboard of Phase 8 (SPEC §5.7). */
class AdminFragment : BaseFragment<FragmentPlaceholderBinding>(FragmentPlaceholderBinding::inflate) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // Defense in depth: the entry is hidden for non-admins, but a deep link or a stale back stack must not open it.
        val role = container.authRepo.currentSession.value?.role
        if (role == null || !RolePolicy.canAccessAdmin(role)) {
            findNavController().navigateUp()
            return
        }
        binding.placeholderText.setText(R.string.admin_placeholder)
    }
}
