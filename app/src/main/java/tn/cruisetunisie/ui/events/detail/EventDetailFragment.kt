package tn.cruisetunisie.ui.events.detail

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.CountDownTimer
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import androidx.annotation.AttrRes
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.flow.combine
import java.util.Locale
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.DateFormats
import tn.cruisetunisie.core.GeoUtils
import tn.cruisetunisie.core.LatLng
import tn.cruisetunisie.core.PolylineCodec
import tn.cruisetunisie.data.local.Units
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.data.local.entities.WaypointKind
import tn.cruisetunisie.databinding.FragmentEventDetailBinding
import tn.cruisetunisie.databinding.ItemDetailStopBinding
import tn.cruisetunisie.ui.events.detail.EventDetailLogic.JoinAction
import tn.cruisetunisie.ui.events.detail.EventDetailLogic.Phase
import tn.cruisetunisie.ui.events.detail.EventDetailLogic.StopRole

/**
 * Event detail (SPEC §5.3): osmdroid map of the route or meeting point, countdown to departure
 * (CountDownTimer, 1 s tick), implicit intents (navigation, call, SMS, share, calendar), stops,
 * participants and Join / Leave. Organizer: start the SORTIE; organizer or admin: cancel; admin: hide.
 */
class EventDetailFragment : BaseFragment<FragmentEventDetailBinding>(FragmentEventDetailBinding::inflate) {

    private val args: EventDetailFragmentArgs by navArgs()

    private val viewModel: EventDetailViewModel by viewModels {
        EventDetailViewModel.Factory(container, args.eventId)
    }

    private val participantAdapter = ParticipantAdapter.create()

    private var timer: CountDownTimer? = null
    private var timerTarget: Long? = null
    private var drawnMapKey: String? = null
    private var drawnStopsKey: String? = null

    /** Set by « Démarrer la sortie »: open the live screen as soon as the event turns ONGOING. */
    private var openLiveAfterStart = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        drawnMapKey = null
        drawnStopsKey = null
        with(binding) {
            detailToolbar.setNavigationOnClickListener { findNavController().navigateUp() }
            detailToolbar.setOnMenuItemClickListener { item -> onMenuItem(item.itemId) }
            participantsList.adapter = participantAdapter
            joinButton.setOnClickListener { viewModel.join() }
            leaveButton.setOnClickListener { viewModel.leave() }
            notFoundRetry.setOnClickListener { viewModel.retry() }
            startButton.setOnClickListener { onStartButton() }
            actionRoute.setOnClickListener { openNavigation() }
            actionCall.setOnClickListener { currentEvent()?.organizerPhone?.let { launch(EventIntents.dial(it)) } }
            actionSms.setOnClickListener { sendSms() }
            actionShare.setOnClickListener { share() }
            actionCalendar.setOnClickListener { addToCalendar() }
        }
        setupMap()
        combine(viewModel.ui, viewModel.busy) { ui, busy -> ui to busy }
            .collectWithLifecycle { (ui, busy) -> render(ui, busy) }
        viewModel.messages.collectWithLifecycle { showMessage(it) }
    }

    override fun onResume() {
        super.onResume()
        binding.eventMap.onResume()
    }

    override fun onPause() {
        binding.eventMap.onPause()
        super.onPause()
    }

    override fun onStop() {
        // The countdown restarts when the UI state is collected again (STARTED).
        stopTimer()
        super.onStop()
    }

    override fun onDestroyView() {
        stopTimer()
        binding.participantsList.adapter = null
        binding.eventMap.onDetach()
        super.onDestroyView()
    }

    /** Status bar on top, navigation bar under the bottom action bar. */
    override fun applyInsets(root: View) {
        val top = root.paddingTop
        val bottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, top + bars.top, v.paddingRight, bottom + bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun currentEvent(): EventEntity? = viewModel.ui.value.event

    // --- Rendering -------------------------------------------------------------------------------

    private fun render(ui: EventDetailViewModel.DetailUi, busy: Boolean): Unit = with(binding) {
        val event = ui.event
        val waiting = !ui.loaded || (event == null && ui.fetching)
        detailLoading.isVisible = waiting
        notFoundGroup.isVisible = !waiting && event == null
        if (event == null && !waiting) {
            notFoundText.setText(ui.fetchError ?: R.string.event_detail_not_found)
            notFoundRetry.isVisible = ui.fetchError != null
        }
        detailScroll.isVisible = event != null
        bottomBar.isVisible = event != null
        renderMenu(ui)
        if (event == null) {
            stopTimer()
            return@with
        }

        tagSortie.isVisible = event.type == EventType.SORTIE
        tagCarMeet.isVisible = event.type == EventType.CAR_MEET
        eventTitle.text = event.title
        eventDate.text = DateFormats.formatDateTime(event.startAt)
        eventOrganizer.text = getString(R.string.event_detail_organizer, event.organizerName)
        hiddenBanner.isVisible = event.hidden

        val hasPhone = !event.organizerPhone.isNullOrBlank()
        actionCall.isVisible = hasPhone
        actionSms.isVisible = hasPhone

        eventDescription.text = event.description
        aboutSection.isVisible = event.description.isNotBlank()

        drawMap(event)
        renderStops(event, ui.units)
        renderCountdown(event, ui)
        renderParticipants(ui, event)
        renderJoin(ui, event, busy)
        startButton.isEnabled = !busy
        renderFollow(ui, busy)
    }

    // --- Ongoing sortie (phase 6) ----------------------------------------------------------------

    /** Once ONGOING, the organizer and the participants open the live screen from the same button. */
    private fun renderFollow(ui: EventDetailViewModel.DetailUi, busy: Boolean) {
        val event = ui.event ?: return
        val follow = canFollow(ui)
        val button = binding.startButton
        button.setText(if (follow) R.string.sortie_follow_live else R.string.event_detail_start)
        if (follow) {
            button.isVisible = true
            button.isEnabled = true
            if (openLiveAfterStart) {
                openLiveAfterStart = false
                openLive(event.id)
            }
        } else if (!busy) {
            // The start request ended without the ONGOING status (refused, offline error...).
            openLiveAfterStart = false
        }
    }

    private fun canFollow(ui: EventDetailViewModel.DetailUi): Boolean {
        val event = ui.event ?: return false
        val uid = ui.myUid ?: return false
        return event.status == EventStatus.ONGOING && (event.organizerId == uid || uid in event.participantIds)
    }

    private fun onStartButton() {
        val ui = viewModel.ui.value
        val event = ui.event ?: return
        if (canFollow(ui)) {
            openLive(event.id)
        } else {
            openLiveAfterStart = true
            viewModel.start()
        }
    }

    private fun openLive(eventId: String) {
        val nav = findNavController()
        if (nav.currentDestination?.id != R.id.eventDetailFragment) return
        nav.navigate(EventDetailFragmentDirections.actionEventDetailFragmentToOngoingSortieFragment(eventId))
    }

    private fun renderMenu(ui: EventDetailViewModel.DetailUi) {
        val menu = binding.detailToolbar.menu
        val event = ui.event
        val admin = EventDetailLogic.canModerate(ui.role)
        menu.findItem(R.id.action_event_waze)?.isVisible = event != null
        menu.findItem(R.id.action_event_cancel)?.isVisible =
            event != null && EventDetailLogic.canCancel(event, ui.myUid, ui.role, ui.banned)
        menu.findItem(R.id.action_event_hide)?.isVisible = event != null && admin && !event.hidden
        menu.findItem(R.id.action_event_show)?.isVisible = event != null && admin && event.hidden
    }

    private fun renderCountdown(event: EventEntity, ui: EventDetailViewModel.DetailUi) = with(binding) {
        val now = System.currentTimeMillis()
        val phase = EventDetailLogic.phase(event, now)
        cancelledBanner.isVisible = phase == Phase.CANCELLED
        countdownCard.isVisible = phase != Phase.CANCELLED
        statusLabel.isVisible = phase == Phase.ONGOING
        startButton.isVisible = EventDetailLogic.canStart(event, ui.myUid, ui.banned, now)

        when (phase) {
            Phase.UPCOMING -> {
                countdownLabel.isVisible = true
                countdownHint.isVisible = false
                countdownValue.setTextColor(themeColor(R.attr.colorAccentAmber))
                ensureTimer(event.startAt)
            }
            Phase.STARTED -> showPhase(
                getString(R.string.event_detail_phase_started),
                getString(R.string.event_detail_phase_started_hint, DateFormats.formatTime(event.startAt)),
                R.attr.colorAccentAmber,
            )
            Phase.ONGOING -> showPhase(
                getString(R.string.event_detail_phase_ongoing),
                getString(R.string.event_detail_phase_ongoing_hint),
                R.attr.colorSuccess,
            )
            Phase.DONE -> showPhase(
                getString(R.string.event_detail_phase_done),
                getString(R.string.event_detail_phase_done_hint),
                R.attr.colorTextSecondary,
            )
            Phase.CANCELLED -> stopTimer()
        }
    }

    private fun showPhase(value: String, hint: String, @AttrRes colorAttr: Int) = with(binding) {
        stopTimer()
        countdownLabel.isVisible = false
        countdownValue.text = value
        countdownValue.setTextColor(themeColor(colorAttr))
        countdownHint.text = hint
        countdownHint.isVisible = true
    }

    private fun ensureTimer(startAt: Long) {
        if (timer != null && timerTarget == startAt) return
        stopTimer()
        val remaining = startAt - System.currentTimeMillis()
        showRemaining(remaining)
        timerTarget = startAt
        timer = object : CountDownTimer(remaining.coerceAtLeast(0L), TICK_MS) {
            override fun onTick(millisUntilFinished: Long) {
                showRemaining(millisUntilFinished)
                refreshStartButton()
            }

            override fun onFinish() {
                timer = null
                timerTarget = null
                val ui = viewModel.ui.value
                val event = ui.event ?: return
                if (view != null) renderCountdown(event, ui)
            }
        }.start()
    }

    private fun stopTimer() {
        timer?.cancel()
        timer = null
        timerTarget = null
    }

    private fun showRemaining(remainingMs: Long) {
        val c = DateFormats.countdown(remainingMs)
        val clock = DateFormats.formatClock(c.hours, c.minutes, c.seconds)
        binding.countdownValue.text =
            if (c.days > 0) getString(R.string.event_detail_countdown_days, c.days, clock) else clock
    }

    /** The « Démarrer la sortie » window opens 2 h before the start: re-check on every tick. */
    private fun refreshStartButton() {
        val ui = viewModel.ui.value
        val event = ui.event ?: return
        binding.startButton.isVisible =
            EventDetailLogic.canStart(event, ui.myUid, ui.banned, System.currentTimeMillis())
    }

    private fun renderParticipants(ui: EventDetailViewModel.DetailUi, event: EventEntity) = with(binding) {
        val count = event.participantIds.size
        capacityText.text = resources.getQuantityString(R.plurals.event_detail_capacity, count, count, event.capacity)
        capacityBar.setProgressCompat((EventDetailLogic.fillRatio(event) * capacityBar.max).toInt(), false)
        participantsEmpty.isVisible = count == 0
        participantAdapter.submitList(ui.participants)
        participantsList.isVisible = ui.participants.isNotEmpty()
        val more = ui.unknownCount
        participantsMore.isVisible = more > 0
        if (more > 0) {
            participantsMore.text = resources.getQuantityString(R.plurals.event_detail_participants_more, more, more)
        }
    }

    private fun renderJoin(ui: EventDetailViewModel.DetailUi, event: EventEntity, busy: Boolean) = with(binding) {
        val action = EventDetailLogic.joinAction(event, ui.myUid)
        leaveButton.isVisible = action == JoinAction.LEAVE
        joinButton.isVisible = action != JoinAction.LEAVE
        joinButton.setText(
            when (action) {
                JoinAction.FULL -> R.string.event_detail_full
                JoinAction.CLOSED -> R.string.event_detail_closed
                else -> R.string.event_detail_join
            },
        )
        joinButton.isEnabled = action == JoinAction.JOIN && !busy && !ui.banned
        leaveButton.isEnabled = !busy && !ui.banned
        val hint = when {
            ui.banned -> R.string.error_banned
            action == JoinAction.FULL -> R.string.event_detail_full_hint
            else -> null
        }
        joinHint.isVisible = hint != null
        if (hint != null) joinHint.setText(hint)
    }

    // --- Stops (route line) ----------------------------------------------------------------------

    private fun renderStops(event: EventEntity, units: Units) = with(binding) {
        val isSortie = event.type == EventType.SORTIE
        routeTitle.setText(if (isSortie) R.string.event_detail_section_route else R.string.event_detail_section_meet)
        val km = event.distanceKm
        val minutes = event.durationMin
        routeStats.isVisible = isSortie && (km != null || minutes != null)
        distanceValue.text = km?.let { formatDistance(it, units) } ?: ""
        durationValue.text = minutes?.let { formatDuration(it) } ?: ""

        val stops = EventDetailLogic.stops(event)
        val key = "${event.type}|$stops"
        if (key == drawnStopsKey) return@with
        drawnStopsKey = key
        stopsContainer.removeAllViews()
        val inflater = LayoutInflater.from(stopsContainer.context)
        stops.forEachIndexed { index, stop ->
            val row = ItemDetailStopBinding.inflate(inflater, stopsContainer, false)
            row.stopLabel.text = stop.label.ifBlank { formatCoords(stop.point) }
            row.stopLineTop.visibility = if (isSortie && index > 0) View.VISIBLE else View.INVISIBLE
            row.stopLineBottom.visibility = if (isSortie && index < stops.lastIndex) View.VISIBLE else View.INVISIBLE
            row.stopKind.setText(stopKindLabel(stop, isSortie))
            row.stopKind.setTextColor(
                themeColor(if (stop.role == StopRole.WAYPOINT) R.attr.colorAccentAmber else R.attr.colorTextSecondary),
            )
            row.stopMarker.setImageDrawable(railMarker(stop.role, isSortie))
            stopsContainer.addView(row.root)
        }
    }

    private fun stopKindLabel(stop: EventDetailLogic.Stop, isSortie: Boolean): Int = when (stop.role) {
        StopRole.MEETING -> if (isSortie) R.string.event_detail_stop_departure else R.string.event_detail_stop_carmeet
        StopRole.DESTINATION -> R.string.event_detail_stop_arrival
        StopRole.WAYPOINT -> when (stop.kind) {
            WaypointKind.PHOTO -> R.string.event_detail_stop_photo
            WaypointKind.MEET -> R.string.event_detail_stop_meet
            else -> R.string.event_detail_stop_repos
        }
    }

    private fun railMarker(role: StopRole, isSortie: Boolean): Drawable? = when {
        !isSortie -> ContextCompat.getDrawable(requireContext(), R.drawable.meet_pin)
        role == StopRole.WAYPOINT -> ContextCompat.getDrawable(requireContext(), R.drawable.route_stop_dot)
        role == StopRole.DESTINATION -> ContextCompat.getDrawable(requireContext(), R.drawable.route_end_ring)
        else -> dot(R.dimen.route_end_size, ContextCompat.getColor(requireContext(), R.color.tag_sortie))
    }

    private fun formatDistance(km: Double, units: Units): String = when (units) {
        Units.KM -> getString(R.string.event_detail_distance_km, DateFormats.formatKm(km))
        Units.MILES -> getString(R.string.event_detail_distance_mi, DateFormats.formatKm(GeoUtils.kmToMiles(km)))
    }

    private fun formatDuration(totalMin: Int): String {
        val (h, m) = EventDetailLogic.splitDuration(totalMin)
        return when {
            h == 0 -> getString(R.string.event_detail_duration_min, m)
            m == 0 -> getString(R.string.event_detail_duration_h, h)
            else -> getString(R.string.event_detail_duration_hm, h, m)
        }
    }

    private fun formatCoords(p: LatLng): String =
        String.format(Locale.FRANCE, "%.5f ; %.5f", p.lat, p.lng)

    // --- Map -------------------------------------------------------------------------------------

    private fun setupMap() = with(binding) {
        eventMap.setTileSource(TileSourceFactory.MAPNIK)
        eventMap.zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        eventMap.setMultiTouchControls(true)
        eventMap.setTilesScaledToDpi(true)
        eventMap.setMinZoomLevel(MIN_ZOOM)
        eventMap.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.parent?.requestDisallowInterceptTouchEvent(true)
                MotionEvent.ACTION_UP -> v.performClick()
            }
            false
        }
        // Until tapped, a transparent shield keeps the map still so the page scrolls normally.
        mapShield.setOnClickListener {
            mapShield.isVisible = false
            mapHint.isVisible = false
        }
    }

    private fun drawMap(event: EventEntity) {
        val stops = EventDetailLogic.stops(event)
        val key = "${event.type}|${event.routePolyline}|$stops"
        if (key == drawnMapKey) return
        drawnMapKey = key

        val map = binding.eventMap
        map.overlays.clear()
        val isSortie = event.type == EventType.SORTIE
        val path: List<LatLng> = if (isSortie) {
            val decoded = event.routePolyline?.takeIf { it.isNotBlank() }
                ?.let { runCatching { PolylineCodec.decode(it) }.getOrNull() }
                .orEmpty()
            if (decoded.size >= 2) decoded else stops.map { it.point }
        } else {
            emptyList()
        }
        if (path.size >= 2) {
            val line = Polyline(map).apply {
                setPoints(path.map { GeoPoint(it.lat, it.lng) })
                outlinePaint.color = ContextCompat.getColor(requireContext(), R.color.tag_sortie)
                outlinePaint.strokeWidth = resources.getDimension(R.dimen.space_4)
                outlinePaint.strokeCap = Paint.Cap.ROUND
                outlinePaint.strokeJoin = Paint.Join.ROUND
                setOnClickListener { _, _, _ -> true }
            }
            map.overlays.add(line)
        }
        stops.forEach { stop ->
            val marker = Marker(map).apply {
                position = GeoPoint(stop.point.lat, stop.point.lng)
                title = stop.label
                setIcon(mapMarker(stop.role, isSortie))
                if (isSortie) {
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                } else {
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                }
                setOnMarkerClickListener { _, _ -> true }
            }
            map.overlays.add(marker)
        }
        fitMap(path.ifEmpty { stops.map { it.point } })
        map.invalidate()
    }

    private fun fitMap(points: List<LatLng>) {
        val map = binding.eventMap
        val geo = points.map { GeoPoint(it.lat, it.lng) }
        if (geo.isEmpty()) return
        val distinct = geo.distinctBy { it.latitude to it.longitude }
        if (distinct.size == 1) {
            map.controller.setZoom(SINGLE_POINT_ZOOM)
            map.controller.setCenter(distinct.first())
            return
        }
        val box = BoundingBox.fromGeoPoints(geo)
        val padding = resources.getDimensionPixelSize(R.dimen.space_32)
        // zoomToBoundingBox needs the view size: wait for the first layout when necessary.
        if (map.width > 0 && map.height > 0) {
            map.zoomToBoundingBox(box, false, padding)
        } else {
            map.controller.setCenter(GeoPoint(box.centerLatitude, box.centerLongitude))
            map.addOnFirstLayoutListener { _, _, _, _, _ -> map.zoomToBoundingBox(box, false, padding) }
        }
    }

    private fun mapMarker(role: StopRole, isSortie: Boolean): Drawable {
        val ctx = requireContext()
        if (!isSortie) {
            val pin = checkNotNull(ContextCompat.getDrawable(ctx, R.drawable.meet_pin))
            val w = resources.getDimensionPixelSize(R.dimen.meet_pin_width) * MAP_PIN_SCALE
            val h = resources.getDimensionPixelSize(R.dimen.meet_pin_height) * MAP_PIN_SCALE
            return BitmapDrawable(resources, pin.toBitmap(w, h))
        }
        return when (role) {
            StopRole.MEETING -> dot(R.dimen.space_16, ContextCompat.getColor(ctx, R.color.tag_sortie))
            StopRole.WAYPOINT -> dot(R.dimen.space_12, themeColor(R.attr.colorAccentAmber))
            StopRole.DESTINATION -> ring(R.dimen.space_16, ContextCompat.getColor(ctx, R.color.tag_sortie))
        }
    }

    /** Filled dot with a surface-colored outline (punched out of the map like on the cards). */
    private fun dot(sizeRes: Int, color: Int): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        val size = resources.getDimensionPixelSize(sizeRes)
        setSize(size, size)
        setColor(color)
        setStroke(resources.getDimensionPixelSize(R.dimen.stroke_hairline) * 2, themeColor(com.google.android.material.R.attr.colorSurface))
    }

    private fun ring(sizeRes: Int, color: Int): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        val size = resources.getDimensionPixelSize(sizeRes)
        setSize(size, size)
        setColor(themeColor(com.google.android.material.R.attr.colorSurface))
        setStroke(resources.getDimensionPixelSize(R.dimen.space_4), color)
    }

    private fun themeColor(@AttrRes attr: Int): Int = MaterialColors.getColor(binding.root, attr)

    // --- Menu and implicit intents ---------------------------------------------------------------

    private fun onMenuItem(id: Int): Boolean {
        val event = currentEvent() ?: return false
        when (id) {
            R.id.action_event_waze -> launch(EventIntents.waze(event.meetingLat, event.meetingLng))
            R.id.action_event_cancel -> confirmCancel()
            R.id.action_event_hide -> viewModel.setHidden(true)
            R.id.action_event_show -> viewModel.setHidden(false)
            else -> return false
        }
        return true
    }

    private fun confirmCancel() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.event_detail_cancel_title)
            .setMessage(R.string.event_detail_cancel_message)
            .setNegativeButton(R.string.event_detail_cancel_keep, null)
            .setPositiveButton(R.string.event_detail_cancel_confirm) { _, _ -> viewModel.cancel() }
            .show()
    }

    /** Google Maps turn-by-turn to the meeting point, else any map app through geo:. */
    private fun openNavigation() {
        val event = currentEvent() ?: return
        try {
            startActivity(EventIntents.navigation(event.meetingLat, event.meetingLng))
        } catch (_: ActivityNotFoundException) {
            launch(EventIntents.geo(event.meetingLat, event.meetingLng, event.meetingLabel))
        }
    }

    private fun sendSms() {
        val event = currentEvent() ?: return
        val phone = event.organizerPhone?.takeIf { it.isNotBlank() } ?: return
        launch(EventIntents.sms(phone, getString(R.string.event_detail_sms_body, event.title)))
    }

    private fun share() {
        val event = currentEvent() ?: return
        val text = getString(
            R.string.event_detail_share_text,
            event.title,
            DateFormats.formatDateTime(event.startAt),
            event.meetingLabel,
            EventIntents.deepLink(event.id),
        )
        launch(
            EventIntents.share(
                subject = getString(R.string.event_detail_share_subject, event.title),
                text = text,
                chooserTitle = getString(R.string.event_detail_share_chooser),
            ),
        )
    }

    private fun addToCalendar() {
        val event = currentEvent() ?: return
        val description = getString(R.string.event_detail_calendar_description, event.description, event.organizerName)
        launch(
            EventIntents.calendar(
                title = event.title,
                beginMs = event.startAt,
                endMs = EventDetailLogic.calendarEnd(event),
                location = event.meetingLabel,
                description = description.trim(),
            ),
        )
    }

    private fun launch(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            showMessage(R.string.event_detail_no_app)
        }
    }

    private companion object {
        const val TICK_MS = 1_000L
        const val MIN_ZOOM = 4.0
        const val SINGLE_POINT_ZOOM = 15.0
        const val MAP_PIN_SCALE = 2
    }
}
