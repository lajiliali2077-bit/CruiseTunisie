package tn.cruisetunisie.ui.sortie

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.AttrRes
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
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
import tn.cruisetunisie.core.SortieProgress
import tn.cruisetunisie.data.local.Units
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.EventStatus
import tn.cruisetunisie.data.local.entities.FriendLocationEntity
import tn.cruisetunisie.databinding.FragmentOngoingSortieBinding
import tn.cruisetunisie.service.CruiseForegroundService
import tn.cruisetunisie.ui.common.LocationPermission
import tn.cruisetunisie.ui.sortie.OngoingSortieViewModel.SortieUi
import java.util.Timer
import java.util.TimerTask
import kotlin.math.roundToInt

/**
 * Ongoing sortie (SPEC §5.3): live osmdroid map (route, stops turning green once reached, me and the
 * participants), session stopwatch driven by java.util.Timer (1 s tick), stop progress bar, next stop
 * and distance, start tracking (foreground service) and finish.
 */
class OngoingSortieFragment : BaseFragment<FragmentOngoingSortieBinding>(FragmentOngoingSortieBinding::inflate) {

    private val args: OngoingSortieFragmentArgs by navArgs()

    private val viewModel: OngoingSortieViewModel by viewModels {
        OngoingSortieViewModel.Factory(container, args.eventId, CruiseForegroundService.session)
    }

    /** Must be a property: registers its ActivityResult launcher before the fragment is created. */
    private val locationPermission = LocationPermission(this) { granted ->
        if (granted) askNotificationsThenStart() else viewModel.message(R.string.sortie_location_denied)
    }

    /** API 33+: the tracking notification needs POST_NOTIFICATIONS; tracking starts either way. */
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { startTracking() }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var stopwatch: Timer? = null

    private var drawnRouteKey: String? = null
    private var routeFitted = false
    private val stopMarkers = mutableListOf<Marker>()
    private val liveMarkers = mutableListOf<Marker>()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        drawnRouteKey = null
        routeFitted = false
        stopMarkers.clear()
        liveMarkers.clear()
        with(binding) {
            sortieToolbar.setNavigationOnClickListener { findNavController().navigateUp() }
            startTrackingButton.setOnClickListener { locationPermission.request() }
            finishButton.setOnClickListener { confirmFinish() }
            recenterButton.setOnClickListener { recenter() }
        }
        setupMap()
        startStopwatch()
        viewModel.ui.collectWithLifecycle { render(it) }
        viewModel.busy.collectWithLifecycle { busy -> binding.finishButton.isEnabled = !busy }
        viewModel.messages.collectWithLifecycle { showMessage(it) }
    }

    override fun onResume() {
        super.onResume()
        binding.sortieMap.onResume()
    }

    override fun onPause() {
        binding.sortieMap.onPause()
        super.onPause()
    }

    override fun onDestroyView() {
        stopwatch?.cancel()
        stopwatch = null
        mainHandler.removeCallbacksAndMessages(null)
        binding.sortieMap.onDetach()
        stopMarkers.clear()
        liveMarkers.clear()
        super.onDestroyView()
    }

    /** Status bar on top, navigation bar under the dashboard. */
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

    // --- Stopwatch (java.util.Timer, 1 s tick) ---------------------------------------------------

    private fun startStopwatch() {
        stopwatch?.cancel()
        stopwatch = Timer(STOPWATCH_THREAD, true).apply {
            scheduleAtFixedRate(
                object : TimerTask() {
                    // Timer thread: UI updates are posted to the main thread.
                    override fun run() {
                        mainHandler.post { if (view != null) renderStopwatch() }
                    }
                },
                0L,
                TICK_MS,
            )
        }
    }

    private fun renderStopwatch() {
        val tracking = viewModel.ui.value.tracking
        val elapsed = tracking?.let { System.currentTimeMillis() - it.startedAtMs } ?: 0L
        binding.stopwatchValue.text = DateFormats.formatStopwatch(elapsed)
    }

    // --- Rendering -------------------------------------------------------------------------------

    private fun render(ui: SortieUi) = with(binding) {
        val event = ui.event
        sortieLoading.isVisible = !ui.loaded
        notFoundText.isVisible = ui.loaded && event == null
        dashboard.isVisible = event != null
        if (event == null) return@with

        eventTitle.text = event.title
        renderBanner(event)
        renderStopwatch()
        stopwatchHint.text = when {
            ui.tracking == null -> getString(R.string.sortie_stopwatch_idle)
            ui.settings.ghostMode -> getString(R.string.sortie_ghost_note)
            else -> getString(R.string.sortie_stopwatch_running)
        }
        renderProgress(ui)
        renderNextStop(ui)
        renderActions(ui)
        participantsCount.text = if (ui.participants.isEmpty()) {
            getString(R.string.sortie_participants_none)
        } else {
            resources.getQuantityString(R.plurals.sortie_participants_visible, ui.participants.size, ui.participants.size)
        }
        recenterButton.isVisible = ui.myPosition != null
        drawRoute(event)
        updateStopMarkers(ui)
        drawLive(ui)
    }

    private fun renderBanner(event: EventEntity) = with(binding) {
        val res = when (event.status) {
            EventStatus.DONE -> R.string.sortie_ended_banner
            EventStatus.CANCELLED -> R.string.sortie_cancelled_banner
            EventStatus.PLANNED -> R.string.sortie_not_started_banner
            EventStatus.ONGOING -> null
        }
        statusBanner.isVisible = res != null
        if (res != null) statusBanner.setText(res)
    }

    private fun renderProgress(ui: SortieUi) = with(binding) {
        val total = ui.stops.size
        if (total == 0) {
            progressText.setText(R.string.sortie_progress_none)
            progressBar.setProgressCompat(0, false)
            return@with
        }
        val reached = ui.reached.count { it in 0 until total }
        progressText.text = resources.getQuantityString(R.plurals.sortie_progress_steps, reached, reached, total)
        val percent = (SortieProgress.fraction(ui.reached, total) * progressBar.max).roundToInt()
        progressBar.setProgressCompat(percent, true)
    }

    private fun renderNextStop(ui: SortieUi) = with(binding) {
        val index = ui.nextStopIndex
        nextStopBlock.isVisible = ui.stops.isNotEmpty()
        if (index == null) {
            nextStopName.setText(R.string.sortie_all_reached)
            nextStopName.maxLines = 2
            nextStopDistance.isVisible = false
            return@with
        }
        nextStopName.maxLines = 1
        nextStopName.text = ui.stops[index].label
        val meters = ui.nextStopMeters
        nextStopDistance.isVisible = true
        if (meters == null) {
            nextStopDistance.setText(R.string.sortie_next_unknown)
            nextStopDistance.setTextAppearance(R.style.TextAppearance_Cruise_Caption)
            nextStopDistance.setTextColor(themeColor(R.attr.colorTextSecondary))
        } else {
            nextStopDistance.text = formatDistance(meters, ui.settings.units)
            nextStopDistance.setTextAppearance(R.style.TextAppearance_Cruise_Number_Small)
            nextStopDistance.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
        }
    }

    private fun renderActions(ui: SortieUi) = with(binding) {
        val tracking = ui.tracking != null
        startTrackingButton.isVisible = ui.canTrack && !tracking
        // Organizer: ends the sortie for everyone. Participant: only stops his own tracking.
        finishButton.isVisible = (ui.isOrganizer && ui.isOngoing && ui.session?.banned != true) || tracking
        finishButton.setText(if (ui.isOrganizer) R.string.sortie_finish else R.string.sortie_stop_tracking)
    }

    private fun formatDistance(meters: Double, units: Units): String = when {
        units == Units.MILES ->
            getString(R.string.sortie_distance_mi, DateFormats.formatKm(GeoUtils.kmToMiles(meters / 1000.0)))
        meters < 1000.0 -> getString(R.string.sortie_distance_m, ((meters / 10).roundToInt() * 10))
        else -> getString(R.string.sortie_distance_km, DateFormats.formatKm(meters / 1000.0))
    }

    // --- Actions ---------------------------------------------------------------------------------

    private fun askNotificationsThenStart() {
        val ctx = context ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startTracking()
        }
    }

    private fun startTracking() {
        val ctx = context ?: return
        if (!viewModel.ui.value.canTrack) return
        if (CruiseForegroundService.start(ctx, args.eventId)) {
            viewModel.message(R.string.sortie_tracking_started)
        } else {
            viewModel.message(R.string.sortie_location_denied)
        }
    }

    private fun confirmFinish() {
        val organizer = viewModel.ui.value.isOrganizer
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(if (organizer) R.string.sortie_finish_title else R.string.sortie_stop_tracking)
            .setMessage(
                if (organizer) R.string.sortie_finish_message_organizer else R.string.sortie_stop_message_participant,
            )
            .setNegativeButton(R.string.sortie_finish_keep, null)
            .setPositiveButton(if (organizer) R.string.sortie_finish_confirm else R.string.sortie_stop_confirm) { _, _ ->
                viewModel.finish { context?.let { CruiseForegroundService.stop(it) } }
            }
            .show()
    }

    // --- Map -------------------------------------------------------------------------------------

    private fun setupMap() = with(binding.sortieMap) {
        setTileSource(TileSourceFactory.MAPNIK)
        zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        setMultiTouchControls(true)
        setTilesScaledToDpi(true)
        setMinZoomLevel(MIN_ZOOM)
    }

    /** Route polyline and meeting point: drawn once per route (they don't move). */
    private fun drawRoute(event: EventEntity) {
        val stops = SortieProgress.stopsOf(event)
        val key = "${event.routePolyline}|$stops|${event.meetingLat},${event.meetingLng}"
        if (key == drawnRouteKey) return
        drawnRouteKey = key

        val map = binding.sortieMap
        map.overlays.clear()
        stopMarkers.clear()
        liveMarkers.clear()

        val meeting = LatLng(event.meetingLat, event.meetingLng)
        val decoded = event.routePolyline?.takeIf { it.isNotBlank() }
            ?.let { runCatching { PolylineCodec.decode(it) }.getOrNull() }
            .orEmpty()
        val path = if (decoded.size >= 2) decoded else listOf(meeting) + stops.map { it.point }
        if (path.size >= 2) {
            map.overlays.add(
                Polyline(map).apply {
                    setPoints(path.map { GeoPoint(it.lat, it.lng) })
                    outlinePaint.color = ContextCompat.getColor(requireContext(), R.color.tag_sortie)
                    outlinePaint.strokeWidth = resources.getDimension(R.dimen.space_4)
                    outlinePaint.strokeCap = Paint.Cap.ROUND
                    outlinePaint.strokeJoin = Paint.Join.ROUND
                    setOnClickListener { _, _, _ -> true }
                },
            )
        }
        map.overlays.add(
            marker(meeting, event.meetingLabel, dot(R.dimen.space_16, ContextCompat.getColor(requireContext(), R.color.tag_sortie))),
        )
        stops.forEach { stop ->
            val m = marker(stop.point, stop.label, null)
            stopMarkers += m
            map.overlays.add(m)
        }
        if (!routeFitted) {
            routeFitted = true
            fitMap(path)
        }
        map.invalidate()
    }

    /** Reached stops turn success green; pending waypoints amber, the destination a red ring. */
    private fun updateStopMarkers(ui: SortieUi) {
        val last = stopMarkers.lastIndex
        stopMarkers.forEachIndexed { index, m ->
            m.setIcon(when {
                index in ui.reached -> dot(R.dimen.space_16, themeColor(R.attr.colorSuccess))
                index == last -> ring(R.dimen.space_16, ContextCompat.getColor(requireContext(), R.color.tag_sortie))
                else -> dot(R.dimen.space_12, themeColor(R.attr.colorAccentAmber))
            })
        }
        binding.sortieMap.invalidate()
    }

    /** Me and the participants (live positions): replaced on every update. */
    private fun drawLive(ui: SortieUi) {
        val map = binding.sortieMap
        map.overlays.removeAll(liveMarkers.toSet())
        liveMarkers.clear()
        val now = System.currentTimeMillis()
        ui.participants.forEach { p -> liveMarkers += participantMarker(p, now) }
        ui.myPosition?.let { me ->
            liveMarkers += marker(
                me,
                getString(R.string.sortie_me),
                dot(R.dimen.space_16, themeColor(com.google.android.material.R.attr.colorOnSurface), R.attr.colorAccentAmber),
            )
        }
        map.overlays.addAll(liveMarkers)
        map.invalidate()
    }

    private fun participantMarker(p: FriendLocationEntity, now: Long): Marker =
        marker(
            LatLng(p.lat, p.lng),
            p.displayName,
            dot(R.dimen.space_12, themeColor(com.google.android.material.R.attr.colorSecondary)),
        ).apply { snippet = agoText(now, p.updatedAt) }

    private fun marker(point: LatLng, label: String, icon: Drawable?): Marker =
        Marker(binding.sortieMap).apply {
            position = GeoPoint(point.lat, point.lng)
            title = label
            if (icon != null) setIcon(icon)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
        }

    private fun recenter() {
        val me = viewModel.ui.value.myPosition ?: return
        binding.sortieMap.controller.animateTo(GeoPoint(me.lat, me.lng), FOLLOW_ZOOM, ANIMATION_MS)
    }

    private fun fitMap(points: List<LatLng>) {
        val map = binding.sortieMap
        val geo = points.map { GeoPoint(it.lat, it.lng) }.distinctBy { it.latitude to it.longitude }
        if (geo.isEmpty()) return
        if (geo.size == 1) {
            map.controller.setZoom(FOLLOW_ZOOM)
            map.controller.setCenter(geo.first())
            return
        }
        val box = BoundingBox.fromGeoPoints(geo)
        val padding = resources.getDimensionPixelSize(R.dimen.space_48)
        if (map.width > 0 && map.height > 0) {
            map.zoomToBoundingBox(box, false, padding)
        } else {
            map.controller.setCenter(GeoPoint(box.centerLatitude, box.centerLongitude))
            map.addOnFirstLayoutListener { _, _, _, _, _ -> map.zoomToBoundingBox(box, false, padding) }
        }
    }

    private fun dot(sizeRes: Int, color: Int, @AttrRes strokeAttr: Int = com.google.android.material.R.attr.colorSurface): Drawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            val size = resources.getDimensionPixelSize(sizeRes)
            setSize(size, size)
            setColor(color)
            setStroke(resources.getDimensionPixelSize(R.dimen.stroke_hairline) * 2, themeColor(strokeAttr))
        }

    private fun ring(sizeRes: Int, color: Int): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        val size = resources.getDimensionPixelSize(sizeRes)
        setSize(size, size)
        setColor(themeColor(com.google.android.material.R.attr.colorSurface))
        setStroke(resources.getDimensionPixelSize(R.dimen.space_4), color)
    }

    private fun agoText(now: Long, then: Long): String = when (val ago = DateFormats.ago(now, then)) {
        DateFormats.Ago.JustNow -> getString(R.string.friends_ago_just_now)
        is DateFormats.Ago.Minutes -> resources.getQuantityString(R.plurals.friends_ago_minutes, ago.n, ago.n)
        is DateFormats.Ago.Hours -> resources.getQuantityString(R.plurals.friends_ago_hours, ago.n, ago.n)
        is DateFormats.Ago.Days -> resources.getQuantityString(R.plurals.friends_ago_days, ago.n, ago.n)
    }

    private fun themeColor(@AttrRes attr: Int): Int = MaterialColors.getColor(binding.root, attr)

    private companion object {
        const val TICK_MS = 1_000L
        const val STOPWATCH_THREAD = "sortie-stopwatch"
        const val MIN_ZOOM = 4.0
        const val FOLLOW_ZOOM = 15.0
        const val ANIMATION_MS = 600L
    }
}
