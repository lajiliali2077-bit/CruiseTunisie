package tn.cruisetunisie.ui.events.detail

import androidx.core.view.isVisible
import tn.cruisetunisie.R
import tn.cruisetunisie.core.GenericListAdapter
import tn.cruisetunisie.databinding.ItemParticipantBinding
import tn.cruisetunisie.ui.events.detail.EventDetailViewModel.ParticipantRow
import tn.cruisetunisie.ui.profile.bindAvatar

/** Participants of an event: avatar (or initials), name and an « Organisateur » / « Toi » badge. */
object ParticipantAdapter {

    fun create(): GenericListAdapter<ParticipantRow, ItemParticipantBinding> = GenericListAdapter(
        inflate = ItemParticipantBinding::inflate,
        sameItem = { a, b -> a.uid == b.uid },
        bind = { b, row, _ -> bind(b, row) },
    )

    private fun bind(b: ItemParticipantBinding, row: ParticipantRow) {
        b.participantName.text = row.name
        bindAvatar(b.participantAvatar, b.participantInitials, row.avatarUrl, row.name)
        val badge = when {
            row.isOrganizer -> R.string.event_detail_badge_organizer
            row.isMe -> R.string.event_detail_badge_me
            else -> null
        }
        b.participantBadge.isVisible = badge != null
        if (badge != null) b.participantBadge.setText(badge)
    }
}
