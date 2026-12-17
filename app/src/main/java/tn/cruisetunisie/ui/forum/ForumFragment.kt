package tn.cruisetunisie.ui.forum

import android.os.Bundle
import android.view.View
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.databinding.FragmentPlaceholderBinding

/** Placeholder for the "tab_forum" tab (replaced in a later phase). */
class ForumFragment : BaseFragment<FragmentPlaceholderBinding>(FragmentPlaceholderBinding::inflate) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.placeholderText.text = getString(R.string.placeholder_title_format, getString(R.string.tab_forum))
    }
}
