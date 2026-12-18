package tn.cruisetunisie.ui.map

import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.View
import androidx.annotation.AttrRes
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import coil3.load
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.DateFormats
import tn.cruisetunisie.core.EventListItem
import tn.cruisetunisie.core.LatLng
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.data.location.LastKnownLocation
import tn.cruisetunisie.databinding.FragmentMapBinding
import tn.cruisetunisie.databinding.MapDialogRadiusBinding
import tn.cruisetunisie.ui.common.LocationPermission
import tn.cruisetunisie.ui.map.MapViewModel.MapUi
import tn.cruisetunisie.ui.map.MapViewModel.Selection
import tn.cruisetunisie.ui.profile.UserProfileFragmentArgs

/**
 * Snap Map style screen (SPEC §5.4): osmdroid map centered on me, friends and group co-members with
 * avatar and « il y a X min », nearby events within the radius from settings, ghost mode, and a
 * position update every 60 s while the screen is in the foreground (STARTED).
 */
class MapFragment : BaseFragment<FragmentMapBinding>(FragmentMapBinding::inflate) {

    private val viewModel: MapViewModel by viewModels { MapViewModel.Factory(container) }

    private val locationPermission = LocationPermission(this) { granted -> onPermissionResult(granted) }

    private var markerFactory: FriendMarkerFactory? = null
    private var tapOverlay: MapEventsOverlay? = null
    private val eventMarkers = mutableListOf<Marker>()
    private val personMarkers = mutableListOf<Marker>()
    private var meMarker: Marker? = null

    /** True once location permission is granted; drives the 60 s tracking flow. */
    private val permissionGranted = MutableStateFlow(false)
    private var centeredOnMe = false
    private var lastUi: MapUi? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        markerFactory = FriendMarkerFactory(requireContext())
        centeredOnMe = false
        setupMap()
        with(binding) {
            ghostChip.setOnClickListener { onGhostClicked() }
            radiusChip.setOnClickListener { showRadiusDialog() }
            recenterFab.setOnClickListener { recenter() }
            permissionButton.setOnClickListener { locationPermission.request() }
            personClose.setOnClickListener { viewModel.select(null) }
            eventClose.setOnClickListener { viewModel.select(null) }
            personProfile.setOnClickListener { openProfile() }
            eventOpen.setOnClickListener { openEvent() }
        }
        observeTracking()
        viewModel.ui.collectWithLifecycle { render(it) }
        viewModel.messages.collectWithLifecycle { showMessage(it) }
    }

    override fun onStart() {
        super.onStart()
        // The permission may have been granted from the system settings meanwhile.
        refreshPermissionState()
    }

    override fun onResume() {
        super.onResume()
        binding.mapView.onResume()
    }

    override fun onPause() {
        binding.mapView.onPause()
        super.onPause()
    }

    override fun onDestroyView() {
        eventMarkers.clear()
        personMarkers.clear()
        meMarker = null
        tapOverlay = null
        markerFactory = null
        lastUi = null
        binding.mapView.onDetach()
        super.onDestroyView()
    }

    /** The map runs under the status bar; only the floating controls are pushed down. */
    override fun applyInsets(root: View) {
        val top = binding.topOverlay
        val initialTop = top.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            top.setPadding(top.paddingLeft, initialTop + bars.top, top.paddingRight, top.paddingBottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    // --- Location -------------------------------------------------------------------------------

    private fun refreshPermissionState() {
        val granted = locationPermission.isGranted()
        binding.permissionBanner.isVisible = !granted
        permissionGranted.value = granted
        container.locationPublisher.onPermissionChanged()
    }

    private fun onPermissionResult(granted: Boolean) {
        if (view == null) return
        binding.permissionBanner.isVisible = !granted
        permissionGranted.value = granted
        container.locationPublisher.onPermissionChanged()
    }

    /** Updates every 60 s while the view is STARTED, to draw my dot (sharing is app-wide, SPEC §5.4). */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeTracking() {
        val appContext = requireContext().applicationContext
        permissionGranted
            .flatMapLatest { granted ->
                if (granted) {
                    viewModel.onLastKnown(LastKnownLocation.get(appContext))
                    container.locationTracker.updates(UPDATE_INTERVAL_MS)
                } else {
                    emptyFlow()
                }
            }
            .collectWithLifecycle { fix -> viewModel.onFix(fix) }
    }

    // --- Map setup ------------------------------------------------------------------------------

    private fun setupMap() {
        val map = binding.mapView
        map.setTileSource(TileSourceFactory.MAPNIK)
        map.zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        map.setMultiTouchControls(true)
        map.setTilesScaledToDpi(true)
        map.setMinZoomLevel(MIN_ZOOM)
        map.controller.setZoom(DEFAULT_ZOOM)
        map.controller.setCenter(GeoPoint(TUNIS.lat, TUNIS.lng))
        // A tap on the map itself (not on a marker) closes the bottom card.
        val receiver = object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean {
                viewModel.select(null)
                return false
            }

            override fun longPressHelper(p: GeoPoint?): Boolean = false
        }
        tapOverlay = MapEventsOverlay(receiver).also { map.overlays.add(0, it) }
    }

    // --- Rendering ------------------------------------------------------------------------------

    private fun render(ui: MapUi) {
        lastUi = ui
        with(binding) {
            ghostChip.isChecked = ui.ghost
            radiusChip.text = getString(R.string.map_radius_chip, ui.radiusKm)
        }
        drawMarkers(ui)
        renderBottom(ui)
        val me = ui.me
        if (me != null && !centeredOnMe) {
            centeredOnMe = true
            binding.mapView.controller.setZoom(ME_ZOOM)
            binding.mapView.controller.setCenter(GeoPoint(me.lat, me.lng))
        }
    }

    /** Rebuilds the overlays: events under people, people under my own dot. */
    private fun drawMarkers(ui: MapUi) {
        val map = binding.mapView
        val factory = markerFactory ?: return
        map.overlays.removeAll(eventMarkers.toSet())
        map.overlays.removeAll(personMarkers.toSet())
        meMarker?.let { map.overlays.remove(it) }
        eventMarkers.clear()
        personMarkers.clear()

        val surface = themeColor(com.google.android.material.R.attr.colorSurface)
        ui.events.forEach { item -> eventMarkers += eventMarker(item, factory, surface) }

        val friendRing = ContextCompat.getColor(requireContext(), R.color.cruise_red)
        val memberRing = themeColor(R.attr.colorCarMeet)
        val raised = themeColor(R.attr.colorSurfaceRaised)
        val onSurface = themeColor(com.google.android.material.R.attr.colorOnSurface)
        // Stale first so live markers are drawn on top.
        ui.people.sortedByDescending { it.stale }.forEach { pin ->
            val loc = pin.location
            val icon = factory.person(
                name = loc.displayName,
                avatarUrl = loc.avatarUrl,
                ringColor = if (pin.isFriend) friendRing else memberRing,
                haloColor = surface,
                monogramBg = raised,
                monogramFg = onSurface,
                labelBg = surface,
                labelFg = onSurface,
            )
            personMarkers += Marker(map).apply {
                position = GeoPoint(loc.lat, loc.lng)
                setIcon(icon)
                setAnchor(Marker.ANCHOR_CENTER, factory.personAnchorV(icon.intrinsicHeight))
                alpha = if (pin.stale) STALE_ALPHA else 1f
                setOnMarkerClickListener { m, _ ->
                    viewModel.select(Selection.Person(loc.uid))
                    map.controller.animateTo(m.position)
                    true
                }
            }
            loadAvatarIfNeeded(factory, loc.avatarUrl)
        }

        meMarker = ui.me?.let { me ->
            Marker(map).apply {
                position = GeoPoint(me.lat, me.lng)
                setIcon(factory.me(surface))
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                setOnMarkerClickListener { _, _ -> true }
            }
        }

        map.overlays.addAll(eventMarkers)
        map.overlays.addAll(personMarkers)
        meMarker?.let { map.overlays.add(it) }
        map.invalidate()
    }

    private fun eventMarker(item: EventListItem, factory: FriendMarkerFactory, surface: Int): Marker {
        val map = binding.mapView
        val event = item.event
        val isMeet = event.type == EventType.CAR_MEET
        val icon: Drawable = if (isMeet) factory.carMeet() else factory.sortie(surface)
        return Marker(map).apply {
            position = GeoPoint(event.meetingLat, event.meetingLng)
            setIcon(icon)
            if (isMeet) setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            else setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            setOnMarkerClickListener { m, _ ->
                viewModel.select(Selection.Event(event.id))
                map.controller.animateTo(m.position)
                true
            }
        }
    }

    private fun loadAvatarIfNeeded(factory: FriendMarkerFactory, url: String?) {
        if (url == null || !factory.needsAvatar(url)) return
        viewLifecycleOwner.lifecycleScope.launch {
            if (factory.loadAvatar(url) && view != null && markerFactory === factory) {
                lastUi?.let { drawMarkers(it) }
            }
        }
    }

    private fun renderBottom(ui: MapUi) = with(binding) {
        val person = ui.selectedPerson
        val event = if (person == null) ui.selectedEvent else null
        personCard.isVisible = person != null
        eventCard.isVisible = event != null
        summaryCard.isVisible = person == null && event == null

        if (ui.people.isEmpty()) {
            summaryTitle.text = getString(R.string.map_empty_title)
            summaryText.text = getString(R.string.map_empty_text)
        } else {
            summaryTitle.text = resources.getQuantityString(R.plurals.map_visible_count, ui.people.size, ui.people.size)
            summaryText.text = resources.getQuantityString(R.plurals.map_events_count, ui.events.size, ui.events.size)
        }
        if (ui.ghost) summaryText.text = getString(R.string.map_ghost_strip)

        person?.let { renderPerson(it, ui.nowMs) }
        event?.let { renderEvent(it) }
    }

    private fun renderPerson(pin: PersonPin, nowMs: Long) = with(binding) {
        val loc = pin.location
        personName.text = loc.displayName
        personRelation.text = getString(if (pin.isFriend) R.string.map_relation_friend else R.string.map_relation_member)
        personAgo.text = agoText(nowMs, loc.updatedAt)
        personAgo.setTextColor(themeColor(if (pin.stale) R.attr.colorTextSecondary else R.attr.colorAccentAmber))
        val speed = MapLogic.displaySpeed(loc.speedKmh)
        personSpeed.isVisible = speed != null || pin.stale
        personSpeed.text = when {
            pin.stale -> getString(R.string.map_stale)
            speed != null -> getString(R.string.map_speed, speed)
            else -> null
        }
        personAvatar.contentDescription = getString(R.string.map_avatar_description, loc.displayName)
        val url = loc.avatarUrl
        if (url.isNullOrBlank()) {
            personAvatar.setImageDrawable(null)
            personInitial.isVisible = true
            personInitial.text = MapLogic.monogram(loc.displayName)
        } else {
            personInitial.isVisible = false
            personAvatar.load(url)
        }
    }

    private fun renderEvent(item: EventListItem) = with(binding) {
        val event = item.event
        eventTagSortie.isVisible = event.type == EventType.SORTIE
        eventTagCarMeet.isVisible = event.type == EventType.CAR_MEET
        eventTitle.text = event.title
        eventDate.text = DateFormats.formatDateTime(event.startAt)
        val km = item.distanceKm
        eventDistance.isVisible = km != null
        if (km != null) eventDistance.text = getString(R.string.map_event_distance, DateFormats.formatKm(km))
    }

    private fun agoText(now: Long, then: Long): String = when (val ago = DateFormats.ago(now, then)) {
        DateFormats.Ago.JustNow -> getString(R.string.friends_ago_just_now)
        is DateFormats.Ago.Minutes -> resources.getQuantityString(R.plurals.friends_ago_minutes, ago.n, ago.n)
        is DateFormats.Ago.Hours -> resources.getQuantityString(R.plurals.friends_ago_hours, ago.n, ago.n)
        is DateFormats.Ago.Days -> resources.getQuantityString(R.plurals.friends_ago_days, ago.n, ago.n)
    }

    // --- Actions --------------------------------------------------------------------------------

    private fun recenter() {
        val me = lastUi?.me
        when {
            me != null -> {
                binding.mapView.controller.setZoom(ME_ZOOM)
                binding.mapView.controller.animateTo(GeoPoint(me.lat, me.lng))
            }
            !locationPermission.isGranted() -> locationPermission.request()
        }
    }

    private fun onGhostClicked() {
        val chip = binding.ghostChip
        val wantOn = chip.isChecked
        // Keep showing the real state until the change is confirmed (render() sets it from settings).
        chip.isChecked = !wantOn
        if (wantOn) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.map_ghost_title)
                .setMessage(R.string.map_ghost_message)
                .setNegativeButton(R.string.map_ghost_cancel, null)
                .setPositiveButton(R.string.map_ghost_confirm) { _, _ -> viewModel.setGhost(true) }
                .show()
        } else {
            viewModel.setGhost(false)
        }
    }

    private fun showRadiusDialog() {
        val dialog = MapDialogRadiusBinding.inflate(layoutInflater)
        val start = MapLogic.clampRadius(lastUi?.radiusKm ?: DEFAULT_RADIUS_KM)
        dialog.radiusSlider.valueFrom = MapLogic.MIN_RADIUS_KM.toFloat()
        dialog.radiusSlider.valueTo = MapLogic.MAX_RADIUS_KM.toFloat()
        dialog.radiusSlider.stepSize = MapLogic.RADIUS_STEP_KM.toFloat()
        dialog.radiusSlider.value = start.toFloat()
        dialog.radiusValue.text = getString(R.string.map_radius_value, start)
        dialog.radiusSlider.addOnChangeListener { _, value, _ ->
            dialog.radiusValue.text = getString(R.string.map_radius_value, value.toInt())
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.map_radius_title)
            .setView(dialog.root)
            .setNegativeButton(R.string.map_radius_cancel, null)
            .setPositiveButton(R.string.map_radius_apply) { _, _ ->
                viewModel.setRadius(dialog.radiusSlider.value.toInt())
            }
            .show()
    }

    private fun openProfile() {
        val uid = lastUi?.selectedPerson?.location?.uid ?: return
        viewModel.select(null)
        findNavController().navigate(R.id.userProfileFragment, UserProfileFragmentArgs(uid).toBundle())
    }

    private fun openEvent() {
        val id = lastUi?.selectedEvent?.event?.id ?: return
        viewModel.select(null)
        val nav = findNavController()
        if (nav.currentDestination?.id == R.id.mapFragment) {
            nav.navigate(MapFragmentDirections.actionMapFragmentToEventDetailFragment(id))
        }
    }

    private fun themeColor(@AttrRes attr: Int): Int = MaterialColors.getColor(binding.root, attr)

    private companion object {
        const val UPDATE_INTERVAL_MS = 60_000L
        const val MIN_ZOOM = 4.0
        const val DEFAULT_ZOOM = 12.0
        const val ME_ZOOM = 12.0
        const val STALE_ALPHA = 0.45f
        const val DEFAULT_RADIUS_KM = 50
        val TUNIS = LatLng(36.8065, 10.1815)
    }
}
