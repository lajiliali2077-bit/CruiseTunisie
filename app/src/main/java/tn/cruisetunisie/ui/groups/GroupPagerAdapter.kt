package tn.cruisetunisie.ui.groups

import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.viewpager2.adapter.FragmentStateAdapter
import tn.cruisetunisie.R
import tn.cruisetunisie.ui.chat.GroupChatFragment

/** The three tabs of a group (SPEC §5.2): Chat, Membres, Événements. Hosted by [GroupDetailFragment] with its child FragmentManager and view lifecycle. */
class GroupPagerAdapter(
    fragmentManager: FragmentManager,
    lifecycle: Lifecycle,
    private val groupId: String,
) : FragmentStateAdapter(fragmentManager, lifecycle) {

    override fun getItemCount(): Int = TABS.size

    override fun createFragment(position: Int): Fragment = when (position) {
        TAB_CHAT -> GroupChatFragment.newInstance(groupId)
        TAB_MEMBERS -> GroupMembersFragment.newInstance(groupId)
        else -> GroupEventsFragment.newInstance(groupId)
    }

    companion object {
        const val TAB_CHAT = 0
        const val TAB_MEMBERS = 1
        const val TAB_EVENTS = 2

        /** Tab titles (string resources), in pager order. */
        val TABS: List<Int> = listOf(
            R.string.group_detail_tab_chat,
            R.string.group_detail_tab_members,
            R.string.group_detail_tab_events,
        )
    }
}
