package tn.cruisetunisie.ui.home

import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.google.android.material.color.MaterialColors
import tn.cruisetunisie.R
import tn.cruisetunisie.core.DateFormats
import tn.cruisetunisie.core.EventListItem
import tn.cruisetunisie.core.GenericListAdapter
import tn.cruisetunisie.data.local.Units
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.databinding.ItemEventBinding

/** One card of the Home list: the filtered item plus the distance unit chosen in the settings. */
data class EventRow(val item: EventListItem, val units: Units)

/** Adapter of event cards (DiffUtil on the event id, contents compared with equals). */
fun eventAdapter(onClick: (EventEntity) -> Unit): GenericListAdapter<EventRow, ItemEventBinding> =
    GenericListAdapter(
        inflate = ItemEventBinding::inflate,
        sameItem = { a, b -> a.item.event.id == b.item.event.id },
        bind = { b, row, _ -> EventCardBinder.bind(b, row) },
        onClick = { onClick(it.item.event) },
    )

/**
 * Binds the signature event card (DESIGN §4): a route rail on the left (meeting dot, one amber dot per stop,
 * red line, destination ring for a SORTIE; a single blue pin for a CAR_MEET), then type, title, date, places,
 * distance and the capacity bar.
 */
object EventCardBinder {

    /** More dots than this would squeeze the line; the detail screen lists every stop. */
    private const val MAX_RAIL_STOPS = 3

    fun bind(b: ItemEventBinding, row: EventRow) {
        val item = row.item
        val event = item.event
        val ctx = b.root.context
        val res = ctx.resources
        val sortie = event.type == EventType.SORTIE

        b.tagSortie.isVisible = sortie
        b.tagCarMeet.isVisible = !sortie
        buildRail(b.routeRail, event)

        // Status: "Masqué" (only admins still see hidden events) wins over "En cours".
        when {
            event.hidden -> {
                b.statusLabel.isVisible = true
                b.statusLabel.setText(R.string.home_hidden)
                b.statusLabel.setTextColor(MaterialColors.getColor(b.statusLabel, R.attr.colorTextSecondary))
            }
            event.status == EventStatus.ONGOING -> {
                b.statusLabel.isVisible = true
                b.statusLabel.setText(R.string.home_ongoing)
                b.statusLabel.setTextColor(MaterialColors.getColor(b.statusLabel, R.attr.colorAccentAmber))
            }
            else -> b.statusLabel.isVisible = false
        }
        b.joinedLabel.isVisible = item.joined

        b.title.text = event.title
        b.date.text = DateFormats.formatDateTime(event.startAt)

        val meeting = event.meetingLabel.trim()
        val destination = event.destLabel?.trim().orEmpty()
        b.place.text = when {
            sortie && meeting.isNotEmpty() && destination.isNotEmpty() -> ctx.getString(R.string.home_route, meeting, destination)
            sortie && meeting.isNotEmpty() -> ctx.getString(R.string.home_meeting, meeting)
            !sortie && meeting.isNotEmpty() -> ctx.getString(R.string.home_meeting_car_meet, meeting)
            else -> destination
        }
        b.place.isVisible = b.place.text.isNotEmpty()

        val km = item.distanceKm
        b.distance.text = if (km == null) {
            ctx.getString(R.string.home_distance_unknown)
        } else {
            val number = HomeLogic.distanceNumber(km, row.units)
            ctx.getString(if (row.units == Units.MILES) R.string.home_distance_mi else R.string.home_distance_km, number)
        }

        val count = event.participantIds.size
        b.capacityText.text = if (item.isFull) {
            ctx.getString(R.string.home_full)
        } else {
            res.getQuantityString(R.plurals.home_participants, event.capacity, count, event.capacity)
        }
        b.capacityText.contentDescription = res.getQuantityString(R.plurals.home_participants, event.capacity, count, event.capacity)
        b.capacityBar.max = 100
        b.capacityBar.setProgressCompat(HomeLogic.fillPercent(count, event.capacity), false)
        // Joined: the bar turns green (confirmed); otherwise the brand red.
        val barColor = if (item.joined) R.attr.colorSuccess else androidx.appcompat.R.attr.colorPrimary
        b.capacityBar.setIndicatorColor(MaterialColors.getColor(b.capacityBar, barColor))
    }

    private fun buildRail(rail: LinearLayout, event: EventEntity) {
        rail.removeAllViews()
        val ctx = rail.context
        val res = ctx.resources
        if (event.type == EventType.CAR_MEET) {
            rail.updatePadding(top = res.getDimensionPixelSize(R.dimen.space_4))
            val pin = ImageView(ctx).apply {
                setImageResource(R.drawable.meet_pin)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            rail.addView(
                pin,
                LinearLayout.LayoutParams(
                    res.getDimensionPixelSize(R.dimen.meet_pin_width),
                    res.getDimensionPixelSize(R.dimen.meet_pin_height),
                ),
            )
            return
        }

        rail.updatePadding(top = res.getDimensionPixelSize(R.dimen.space_8))
        val stopSize = res.getDimensionPixelSize(R.dimen.route_stop_size)
        val endSize = res.getDimensionPixelSize(R.dimen.route_end_size)
        val lineWidth = res.getDimensionPixelSize(R.dimen.route_line_width)

        fun marker(drawable: Int, size: Int) = rail.addView(
            View(ctx).apply { setBackgroundResource(drawable) },
            LinearLayout.LayoutParams(size, size),
        )

        fun segment() = rail.addView(
            View(ctx).apply { setBackgroundResource(R.drawable.route_line_segment) },
            LinearLayout.LayoutParams(lineWidth, 0, 1f),
        )

        marker(R.drawable.route_stop_dot, stopSize) // meeting point
        repeat(event.waypoints.size.coerceAtMost(MAX_RAIL_STOPS)) {
            segment()
            marker(R.drawable.route_stop_dot, stopSize)
        }
        segment()
        marker(R.drawable.route_end_ring, endSize) // destination
    }
}
