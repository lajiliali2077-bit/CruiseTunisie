package tn.cruisetunisie.ui.groups

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.DateFormats
import tn.cruisetunisie.core.GenericListAdapter
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.databinding.FragmentGroupEventsBinding
import tn.cruisetunisie.databinding.ItemGroupEventBinding

/** "Événements" tab: events shared with this group (from Room), with their type tag and date. */
class GroupEventsFragment : BaseFragment<FragmentGroupEventsBinding>(FragmentGroupEventsBinding::inflate) {

    private val groupId: String by lazy { requireArguments().getString(ARG_GROUP_ID).orEmpty() }

    private val viewModel: GroupDetailViewModel by viewModels(
        ownerProducer = { requireParentFragment() },
        factoryProducer = { GroupsViewModelFactory(container, groupId) },
    )

    private val adapter = GenericListAdapter<EventEntity, ItemGroupEventBinding>(
        inflate = ItemGroupEventBinding::inflate,
        sameItem = { a, b -> a.id == b.id },
        bind = { b, event, _ -> bindEvent(b, event) },
        onClick = { openEvent(it.id) },
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.eventsList.adapter = adapter
        viewModel.events.collectWithLifecycle { events ->
            binding.eventsLoading.isVisible = events == null
            if (events == null) return@collectWithLifecycle
            adapter.submitList(events)
            binding.eventsEmpty.isVisible = events.isEmpty()
        }
    }

    /** The parent detail screen already handles the window insets. */
    override fun applyInsets(root: View) = Unit

    private fun bindEvent(b: ItemGroupEventBinding, event: EventEntity) {
        val ctx = b.root.context
        b.tagSortie.isVisible = event.type == EventType.SORTIE
        b.tagCarMeet.isVisible = event.type == EventType.CAR_MEET
        b.cancelled.isVisible = event.status == EventStatus.CANCELLED
        b.title.text = event.title
        b.date.text = DateFormats.formatDateTime(event.startAt)
        b.meeting.isVisible = event.meetingLabel.isNotBlank()
        b.meeting.text = ctx.getString(R.string.group_events_meeting, event.meetingLabel)
    }

    /** The nav destination is the parent GroupDetailFragment, so the group detail action is used. */
    private fun openEvent(eventId: String) {
        val nav = findNavController()
        if (nav.currentDestination?.id == R.id.groupDetailFragment) {
            nav.navigate(GroupDetailFragmentDirections.actionGroupDetailFragmentToEventDetailFragment(eventId))
        }
    }

    companion object {
        private const val ARG_GROUP_ID = "groupId"

        fun newInstance(groupId: String): GroupEventsFragment =
            GroupEventsFragment().apply { arguments = bundleOf(ARG_GROUP_ID to groupId) }
    }
}
