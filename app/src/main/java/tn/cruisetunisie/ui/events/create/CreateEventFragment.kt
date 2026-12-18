package tn.cruisetunisie.ui.events.create

import android.content.DialogInterface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.card.MaterialCardView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.color.MaterialColors
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.DateValidatorPointForward
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.LabelFormatter
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import org.osmdroid.util.GeoPoint
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.DateFormats
import tn.cruisetunisie.core.EventDraft
import tn.cruisetunisie.core.EventError
import tn.cruisetunisie.core.EventValidator
import tn.cruisetunisie.core.LatLng
import tn.cruisetunisie.core.hideKeyboard
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.data.local.entities.GroupEntity
import tn.cruisetunisie.data.local.entities.Visibility
import tn.cruisetunisie.data.local.entities.WaypointKind
import tn.cruisetunisie.data.remote.RouteResult
import tn.cruisetunisie.databinding.DialogWaypointBinding
import tn.cruisetunisie.databinding.FragmentCreateEventBinding
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.roundToInt

/**
 * "Nouvel événement" wizard (SPEC §5.3), one screen with 6 steps: type, details, date and time, places on an
 * osmdroid map (OSRM route for a SORTIE), visibility, capacity + summary, then "Publier".
 * Rendering only: the draft and the rules live in [CreateEventViewModel] / [EventValidator].
 */
class CreateEventFragment : BaseFragment<FragmentCreateEventBinding>(FragmentCreateEventBinding::inflate) {

    private val viewModel: CreateEventViewModel by viewModels { CreateEventViewModelFactory(container) }

    private var waypointAdapter: WaypointAdapter? = null
    private var mapController: PlacesMapController? = null
    private var backCallback: OnBackPressedCallback? = null
    private val segments = mutableListOf<View>()
    private var renderedStep: EventValidator.Step? = null
    private var renderedMapRevision = -1
    private var renderedRailStops = -1
    private var startDot: Drawable? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        renderedStep = null
        renderedMapRevision = -1
        renderedRailStops = -1

        setupHeaderAndActions()
        setupTypeStep()
        setupDetailsStep()
        setupDateStep()
        setupPlacesStep()
        setupVisibilityStep()
        setupCapacityStep()

        viewModel.state.collectWithLifecycle(::render)
        viewModel.myGroups.collectWithLifecycle(::renderGroups)
        viewModel.messages.collectWithLifecycle { showMessage(it) }
        viewModel.created.collectWithLifecycle(::openDetail)
        viewModel.centerOn.collectWithLifecycle { mapController?.moveTo(it, viewModel.mapZoom) }
    }

    override fun onResume() {
        super.onResume()
        binding.stepPlaces.placesMap.onResume()
    }

    override fun onPause() {
        val controller = mapController
        if (controller != null && viewModel.state.value.step == EventValidator.Step.PLACES) {
            viewModel.mapCenter = controller.center()
            viewModel.mapZoom = controller.zoom()
        }
        binding.stepPlaces.placesMap.onPause()
        super.onPause()
    }

    override fun onDestroyView() {
        binding.stepPlaces.placesMap.onDetach()
        mapController = null
        waypointAdapter = null
        backCallback = null
        segments.clear()
        super.onDestroyView()
    }

    // ---- Setup -----------------------------------------------------------------------------------------------

    private fun setupHeaderAndActions() = with(binding) {
        val count = EventValidator.Step.entries.size
        val gap = resources.getDimensionPixelSize(R.dimen.space_4)
        stepSegments.removeAllViews()
        segments.clear()
        repeat(count) { index ->
            val segment = View(requireContext())
            val params = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            if (index < count - 1) params.marginEnd = gap
            stepSegments.addView(segment, params)
            segments += segment
        }

        createEventToolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        backButton.setOnClickListener { viewModel.back() }
        nextButton.setOnClickListener {
            hideKeyboard()
            viewModel.next()
        }
        val callback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                viewModel.back()
            }
        }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, callback)
        backCallback = callback
    }

    private fun setupTypeStep() = with(binding.stepType) {
        typeSortieCard.setOnClickListener { viewModel.setType(EventType.SORTIE) }
        typeMeetCard.setOnClickListener { viewModel.setType(EventType.CAR_MEET) }
    }

    private fun setupDetailsStep() = with(binding.stepDetails) {
        val draft = viewModel.draft
        titleInput.setText(draft.title)
        descriptionInput.setText(draft.description)
        phoneInput.setText(draft.organizerPhone)
        titleInput.doAfterTextChanged { viewModel.setTitle(it?.toString().orEmpty()) }
        descriptionInput.doAfterTextChanged { viewModel.setDescription(it?.toString().orEmpty()) }
        phoneInput.doAfterTextChanged { viewModel.setOrganizerPhone(it?.toString().orEmpty()) }
    }

    private fun setupDateStep() = with(binding.stepDate) {
        pickDateButton.setOnClickListener { openDatePicker() }
        pickTimeButton.setOnClickListener { openTimePicker() }
        // After a rotation: the time picker gets its listener back; the date picker (generic type erased) is
        // closed and simply reopened by the user.
        (childFragmentManager.findFragmentByTag(TAG_TIME) as? MaterialTimePicker)?.let(::attachTimePicker)
        (childFragmentManager.findFragmentByTag(TAG_DATE) as? DialogFragment)?.dismiss()
    }

    private fun setupPlacesStep() = with(binding.stepPlaces) {
        val adapter = WaypointAdapter(onRemove = viewModel::removeStop, onReordered = viewModel::reorderStops)
        stopsList.adapter = adapter
        adapter.attachDragTo(stopsList)
        waypointAdapter = adapter

        val density = resources.displayMetrics.density
        val size = (START_DOT_DP * density).roundToInt()
        startDot = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(MaterialColors.getColor(root, androidx.appcompat.R.attr.colorPrimary))
            setSize(size, size)
        }

        val controller = PlacesMapController(placesMap) { point -> onMapLongPress(point) }
        val meeting = viewModel.draft.meeting
        val start = viewModel.mapCenter
            ?: meeting?.let { LatLng(it.lat, it.lng) }
            ?: CreateEventViewModel.TUNIS
        controller.moveTo(start, viewModel.mapZoom)
        mapController = controller

        placeModeGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            viewModel.setPlaceMode(
                when (checkedId) {
                    R.id.modeStop -> PlaceMode.STOP
                    R.id.modeDestination -> PlaceMode.DESTINATION
                    else -> PlaceMode.MEETING
                },
            )
        }
    }

    private fun setupVisibilityStep() = with(binding.stepVisibility) {
        visibilityPublicCard.setOnClickListener { viewModel.setVisibility(Visibility.PUBLIC) }
        visibilityGroupsCard.setOnClickListener { viewModel.setVisibility(Visibility.GROUPS) }
    }

    private fun setupCapacityStep() = with(binding.stepCapacity) {
        capacitySlider.labelBehavior = LabelFormatter.LABEL_GONE
        capacitySlider.value = viewModel.draft.capacity
            .coerceIn(EventValidator.CAPACITY_MIN, EventValidator.CAPACITY_MAX).toFloat()
        capacitySlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser) viewModel.setCapacity(value.roundToInt())
        }
    }

    // ---- Pickers and dialogs ---------------------------------------------------------------------------------

    private fun openDatePicker() {
        if (childFragmentManager.findFragmentByTag(TAG_DATE) != null) return
        val today = MaterialDatePicker.todayInUtcMilliseconds()
        val constraints = CalendarConstraints.Builder()
            .setStart(today)
            .setValidator(DateValidatorPointForward.from(today))
            .build()
        val picker = MaterialDatePicker.Builder.datePicker()
            .setTitleText(R.string.create_event_date_picker_title)
            .setSelection(viewModel.dateUtcMs ?: today)
            .setCalendarConstraints(constraints)
            .build()
        picker.addOnPositiveButtonClickListener { selection -> viewModel.setDate(selection) }
        picker.show(childFragmentManager, TAG_DATE)
    }

    private fun openTimePicker() {
        if (childFragmentManager.findFragmentByTag(TAG_TIME) != null) return
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(TimeFormat.CLOCK_24H)
            .setHour(viewModel.hour ?: DEFAULT_HOUR)
            .setMinute(viewModel.minute ?: 0)
            .setTitleText(R.string.create_event_time_picker_title)
            .build()
        attachTimePicker(picker)
        picker.show(childFragmentManager, TAG_TIME)
    }

    private fun attachTimePicker(picker: MaterialTimePicker) {
        picker.addOnPositiveButtonClickListener { viewModel.setTime(picker.hour, picker.minute) }
    }

    private fun onMapLongPress(point: GeoPoint) {
        showWaypointDialog(viewModel.effectiveMode(), point.latitude, point.longitude)
    }

    /** Names the long-pressed point (and, for a stop, its kind) before placing it. */
    private fun showWaypointDialog(mode: PlaceMode, lat: Double, lng: Double) {
        val draft = viewModel.draft
        val isMeet = draft.type == EventType.CAR_MEET
        val content = DialogWaypointBinding.inflate(layoutInflater)
        val title = when {
            isMeet -> R.string.create_event_dialog_meet_title
            mode == PlaceMode.MEETING -> R.string.create_event_dialog_meeting_title
            mode == PlaceMode.STOP -> R.string.create_event_dialog_stop_title
            else -> R.string.create_event_dialog_destination_title
        }
        val defaultLabel = when (mode) {
            PlaceMode.MEETING -> getString(R.string.create_event_default_meeting)
            PlaceMode.STOP -> getString(R.string.create_event_default_stop, draft.waypoints.size + 1)
            PlaceMode.DESTINATION -> getString(R.string.create_event_default_destination)
        }
        content.waypointLabelLayout.placeholderText = defaultLabel
        content.waypointKindSection.isVisible = mode == PlaceMode.STOP && !isMeet

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setView(content.root)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.create_event_dialog_confirm) { _, _ ->
                val label = content.waypointLabelInput.text?.toString()?.trim().orEmpty().ifEmpty { defaultLabel }
                val kind = when (content.waypointKindGroup.checkedChipId) {
                    R.id.kindPhoto -> WaypointKind.PHOTO
                    R.id.kindMeet -> WaypointKind.MEET
                    else -> WaypointKind.REPOS
                }
                viewModel.placePoint(mode, lat, lng, label, kind)
            }
            .create()
        content.waypointLabelInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.performClick()
            actionId == EditorInfo.IME_ACTION_DONE
        }
        dialog.setOnShowListener { content.waypointLabelInput.requestFocus() }
        dialog.show()
    }

    // ---- Rendering -------------------------------------------------------------------------------------------

    private fun render(ui: CreateEventUi) {
        val draft = viewModel.draft
        val step = ui.step
        val total = EventValidator.Step.entries.size
        with(binding) {
            stepCounter.text = getString(R.string.create_event_step_counter, step.ordinal + 1, total)
            stepTitle.setText(stepTitleRes(step, draft.type))
            val red = MaterialColors.getColor(root, androidx.appcompat.R.attr.colorPrimary)
            val track = MaterialColors.getColor(root, com.google.android.material.R.attr.colorOutlineVariant)
            segments.forEachIndexed { i, v -> v.setBackgroundColor(if (i <= step.ordinal) red else track) }
            bannedBanner.isVisible = ui.banned

            val onPlaces = step == EventValidator.Step.PLACES
            formScroll.isVisible = !onPlaces
            stepPlaces.root.isVisible = onPlaces
            stepType.root.isVisible = step == EventValidator.Step.TYPE
            stepDetails.root.isVisible = step == EventValidator.Step.DETAILS
            stepDate.root.isVisible = step == EventValidator.Step.DATE
            stepVisibility.root.isVisible = step == EventValidator.Step.VISIBILITY
            stepCapacity.root.isVisible = step == EventValidator.Step.CAPACITY
            if (renderedStep != step) {
                renderedStep = step
                formScroll.scrollTo(0, 0)
                if (onPlaces) viewModel.requestInitialCenter()
            }

            backButton.isVisible = step.ordinal > 0
            backButton.isEnabled = !ui.publishing
            val last = step.ordinal == total - 1
            nextButton.setText(
                when {
                    ui.publishing -> R.string.create_event_action_publishing
                    last -> R.string.create_event_action_publish
                    else -> R.string.create_event_action_next
                },
            )
            nextButton.isEnabled = !ui.publishing && !ui.banned
            backCallback?.isEnabled = step.ordinal > 0 || ui.publishing
        }
        renderType(draft, ui)
        renderDetails(ui)
        renderDate(draft, ui)
        renderPlaces(draft, ui)
        renderVisibility(draft, ui)
        renderCapacity(draft, ui)
    }

    private fun renderType(draft: EventDraft, ui: CreateEventUi) = with(binding.stepType) {
        styleTile(typeSortieCard, draft.type == EventType.SORTIE)
        styleTile(typeMeetCard, draft.type == EventType.CAR_MEET)
        bindError(typeError, ui, EventError.TYPE_REQUIRED)
    }

    private fun renderDetails(ui: CreateEventUi) = with(binding.stepDetails) {
        titleLayout.error = errorFor(ui, EventError.TITLE_REQUIRED, EventError.TITLE_TOO_LONG)
        descriptionLayout.error = errorFor(ui, EventError.DESCRIPTION_TOO_LONG)
        phoneLayout.error = errorFor(ui, EventError.PHONE_INVALID)
    }

    private fun renderDate(draft: EventDraft, ui: CreateEventUi) = with(binding.stepDate) {
        pickDateButton.text = viewModel.dateUtcMs?.let { DateFormats.formatDate(it, ZoneOffset.UTC) }
            ?: getString(R.string.create_event_date_pick)
        val h = viewModel.hour
        val m = viewModel.minute
        pickTimeButton.text = if (h != null && m != null) {
            String.format(Locale.FRANCE, "%02d:%02d", h, m)
        } else {
            getString(R.string.create_event_time_pick)
        }
        val start = draft.startAt
        dateSummary.isVisible = start != null
        if (start != null) dateSummary.text = getString(R.string.create_event_date_summary, DateFormats.formatDateTime(start))
        bindError(dateError, ui, EventError.DATE_REQUIRED, EventError.DATE_IN_PAST)
    }

    private fun renderPlaces(draft: EventDraft, ui: CreateEventUi) = with(binding.stepPlaces) {
        val isMeet = draft.type == EventType.CAR_MEET
        placeModeGroup.isVisible = !isMeet
        if (!isMeet) {
            val desired = when (ui.placeMode) {
                PlaceMode.MEETING -> R.id.modeMeeting
                PlaceMode.STOP -> R.id.modeStop
                PlaceMode.DESTINATION -> R.id.modeDestination
            }
            if (placeModeGroup.checkedButtonId != desired) placeModeGroup.check(desired)
        }
        placesHint.setText(
            when {
                isMeet -> R.string.create_event_places_hint_meet
                ui.placeMode == PlaceMode.STOP -> R.string.create_event_places_hint_stop
                ui.placeMode == PlaceMode.DESTINATION -> R.string.create_event_places_hint_destination
                else -> R.string.create_event_places_hint_meeting
            },
        )
        bindError(
            placesError, ui,
            EventError.MEETING_REQUIRED, EventError.DESTINATION_REQUIRED, EventError.CAR_MEET_HAS_ROUTE,
            EventError.TYPE_REQUIRED,
        )

        meetingRowLabel.setText(if (isMeet) R.string.create_event_row_meet else R.string.create_event_row_meeting)
        if (isMeet) meetingIcon.setImageResource(R.drawable.meet_pin) else meetingIcon.setImageDrawable(startDot)
        meetingValue.text = draft.meeting?.label ?: getString(R.string.create_event_row_not_set)

        stopsSection.isVisible = !isMeet
        destinationRow.isVisible = !isMeet
        stopsHint.setText(
            if (draft.waypoints.isEmpty()) R.string.create_event_stops_empty else R.string.create_event_stops_reorder_hint,
        )
        waypointAdapter?.submit(draft.waypoints.toList())
        destinationValue.text = draft.destination?.label ?: getString(R.string.create_event_row_not_set)

        routeProgress.isVisible = ui.routing
        val route = draft.route
        routeSection.isVisible = !isMeet && route != null && !ui.routing
        if (route != null) {
            routeSummary.text = routeText(route)
            routeNote.isVisible = route.isFallback
            routeNote.setText(R.string.create_event_route_fallback)
        }
        if (renderedMapRevision != ui.revision) {
            renderedMapRevision = ui.revision
            mapController?.render(draft)
        }
    }

    private fun renderVisibility(draft: EventDraft, ui: CreateEventUi) = with(binding.stepVisibility) {
        styleTile(visibilityPublicCard, draft.visibility == Visibility.PUBLIC)
        styleTile(visibilityGroupsCard, draft.visibility == Visibility.GROUPS)
        groupsSection.isVisible = draft.visibility == Visibility.GROUPS
        for (i in 0 until groupsContainer.childCount) {
            val box = groupsContainer.getChildAt(i) as? MaterialCheckBox ?: continue
            val checked = (box.tag as? String) in draft.groupIds
            if (box.isChecked != checked) box.isChecked = checked
        }
        bindError(visibilityError, ui, EventError.GROUPS_REQUIRED)
    }

    private fun renderGroups(groups: List<GroupEntity>) = with(binding.stepVisibility) {
        groupsContainer.removeAllViews()
        val minHeight = (TOUCH_TARGET_DP * resources.displayMetrics.density).roundToInt()
        groups.forEach { group ->
            val box = MaterialCheckBox(requireContext())
            box.text = group.name
            box.tag = group.id
            box.minHeight = minHeight
            TextViewCompat.setTextAppearance(box, R.style.TextAppearance_Cruise_Body)
            box.setTextColor(MaterialColors.getColor(box, com.google.android.material.R.attr.colorOnSurface))
            box.isChecked = group.id in viewModel.draft.groupIds
            box.setOnCheckedChangeListener { _, checked -> viewModel.setGroupChecked(group.id, checked) }
            groupsContainer.addView(box)
        }
        groupsEmpty.isVisible = groups.isEmpty()
    }

    private fun renderCapacity(draft: EventDraft, ui: CreateEventUi) = with(binding.stepCapacity) {
        val capacity = draft.capacity.coerceIn(EventValidator.CAPACITY_MIN, EventValidator.CAPACITY_MAX)
        if (capacitySlider.value.roundToInt() != capacity) capacitySlider.value = capacity.toFloat()
        capacityValue.text = String.format(Locale.FRANCE, "%d", draft.capacity)
        bindError(capacityError, ui, EventError.CAPACITY_RANGE)
        if (ui.step == EventValidator.Step.CAPACITY) renderSummary(draft)
    }

    /** Summary card in the same shape as the home event cards (route rail or car meet pin). */
    private fun renderSummary(draft: EventDraft) = with(binding.stepCapacity) {
        val isMeet = draft.type == EventType.CAR_MEET
        summaryTagSortie.isVisible = !isMeet
        summaryTagMeet.isVisible = isMeet
        summaryMeetRail.isVisible = isMeet
        summaryRouteRail.isVisible = !isMeet
        if (!isMeet) buildRail(summaryRouteRail, draft.waypoints.size)

        summaryEventTitle.text = draft.title.trim()
        val start = draft.startAt
        summaryDate.isVisible = start != null
        if (start != null) summaryDate.text = getString(R.string.create_event_date_summary, DateFormats.formatDateTime(start))
        val meeting = draft.meeting
        summaryMeeting.isVisible = meeting != null
        if (meeting != null) summaryMeeting.text = getString(R.string.create_event_summary_meeting, meeting.label)

        val stops = draft.waypoints.size
        summaryStops.isVisible = !isMeet && stops > 0
        summaryStops.text = resources.getQuantityString(R.plurals.create_event_summary_stops, stops, stops)
        val destination = draft.destination
        summaryDestination.isVisible = !isMeet && destination != null
        if (destination != null) {
            summaryDestination.text = getString(R.string.create_event_summary_destination, destination.label)
        }
        val route = draft.route
        summaryRoute.isVisible = !isMeet && route != null
        if (route != null) summaryRoute.text = routeText(route)

        summaryVisibility.text = if (draft.visibility == Visibility.PUBLIC) {
            getString(R.string.create_event_summary_public)
        } else {
            val n = draft.groupIds.size
            resources.getQuantityString(R.plurals.create_event_summary_groups, n, n)
        }
        val capacityText = resources.getQuantityString(
            R.plurals.create_event_summary_capacity, draft.capacity, draft.capacity,
        )
        // The organizer phone, when given, is shown under the capacity (same caption style).
        val phone = EventValidator.normalizePhone(draft.organizerPhone)
        summaryCapacity.text = if (phone == null) {
            capacityText
        } else {
            getString(R.string.create_event_summary_capacity_phone, capacityText, phone)
        }
    }

    /** Red line with one amber dot per stop and the destination ring at the bottom. */
    private fun buildRail(rail: LinearLayout, stops: Int) {
        if (renderedRailStops == stops && rail.childCount > 0) return
        renderedRailStops = stops
        rail.removeAllViews()
        val res = resources
        val lineWidth = res.getDimensionPixelSize(R.dimen.route_line_width)
        val dotSize = res.getDimensionPixelSize(R.dimen.route_stop_size)
        val endSize = res.getDimensionPixelSize(R.dimen.route_end_size)
        val gap = res.getDimensionPixelSize(R.dimen.space_4)
        fun segment() = View(requireContext()).apply { setBackgroundResource(R.drawable.route_line_segment) }
        fun image(drawable: Int) = ImageView(requireContext()).apply {
            setImageResource(drawable)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        rail.addView(segment(), LinearLayout.LayoutParams(lineWidth, 0, 1f))
        repeat(stops) {
            rail.addView(
                image(R.drawable.route_stop_dot),
                LinearLayout.LayoutParams(dotSize, dotSize).apply { setMargins(0, gap, 0, gap) },
            )
            rail.addView(segment(), LinearLayout.LayoutParams(lineWidth, 0, 1f))
        }
        rail.addView(image(R.drawable.route_end_ring), LinearLayout.LayoutParams(endSize, endSize))
    }

    private fun styleTile(card: MaterialCardView, checked: Boolean) {
        card.isChecked = checked
        card.strokeColor = MaterialColors.getColor(
            card,
            if (checked) androidx.appcompat.R.attr.colorPrimary else com.google.android.material.R.attr.colorOutlineVariant,
        )
        val widthDp = if (checked) SELECTED_STROKE_DP else 1f
        card.strokeWidth = (widthDp * resources.displayMetrics.density).roundToInt()
    }

    private fun bindError(view: android.widget.TextView, ui: CreateEventUi, vararg candidates: EventError) {
        val text = errorFor(ui, *candidates)
        view.isVisible = text != null
        view.text = text
    }

    private fun errorFor(ui: CreateEventUi, vararg candidates: EventError): String? =
        ui.errors.firstOrNull { it in candidates }?.let(::errorText)

    private fun errorText(error: EventError): String = when (error) {
        EventError.TYPE_REQUIRED -> getString(R.string.create_event_error_type)
        EventError.TITLE_REQUIRED -> getString(R.string.create_event_error_title_required)
        EventError.TITLE_TOO_LONG -> getString(R.string.create_event_error_title_long, EventValidator.TITLE_MAX)
        EventError.DESCRIPTION_TOO_LONG ->
            getString(R.string.create_event_error_description_long, EventValidator.DESCRIPTION_MAX)
        EventError.PHONE_INVALID -> getString(
            R.string.create_event_error_phone, EventValidator.PHONE_DIGITS_MIN, EventValidator.PHONE_DIGITS_MAX,
        )
        EventError.DATE_REQUIRED -> getString(R.string.create_event_error_date_required)
        EventError.DATE_IN_PAST -> getString(R.string.create_event_error_date_past)
        EventError.MEETING_REQUIRED -> getString(R.string.create_event_error_meeting_required)
        EventError.DESTINATION_REQUIRED -> getString(R.string.create_event_error_destination_required)
        EventError.CAR_MEET_HAS_ROUTE -> getString(R.string.create_event_error_car_meet_route)
        EventError.GROUPS_REQUIRED -> getString(R.string.create_event_error_groups_required)
        EventError.CAPACITY_RANGE -> getString(
            R.string.create_event_error_capacity, EventValidator.CAPACITY_MIN, EventValidator.CAPACITY_MAX,
        )
    }

    /** « 142 km, environ 1 h 55 » */
    private fun routeText(route: RouteResult): String {
        val (hours, minutes) = CreateEventRules.durationParts(route.durationMin)
        val duration = if (hours > 0) {
            getString(R.string.create_event_duration_hours, hours, minutes)
        } else {
            getString(R.string.create_event_duration_minutes, minutes)
        }
        return getString(R.string.create_event_route_summary, DateFormats.formatKm(route.distanceKm), duration)
    }

    private fun stepTitleRes(step: EventValidator.Step, type: EventType?): Int = when (step) {
        EventValidator.Step.TYPE -> R.string.create_event_step_type
        EventValidator.Step.DETAILS -> R.string.create_event_step_details
        EventValidator.Step.DATE -> R.string.create_event_step_date
        EventValidator.Step.PLACES ->
            if (type == EventType.CAR_MEET) R.string.create_event_step_places_meet else R.string.create_event_step_places_sortie
        EventValidator.Step.VISIBILITY -> R.string.create_event_step_visibility
        EventValidator.Step.CAPACITY -> R.string.create_event_step_capacity
    }

    private fun openDetail(eventId: String) {
        val nav = findNavController()
        if (nav.currentDestination?.id == R.id.createEventFragment) {
            nav.navigate(CreateEventFragmentDirections.actionCreateEventFragmentToEventDetailFragment(eventId))
        }
    }

    private companion object {
        const val TAG_DATE = "create_event_date"
        const val TAG_TIME = "create_event_time"
        const val DEFAULT_HOUR = 9
        const val START_DOT_DP = 12
        const val TOUCH_TARGET_DP = 48
        const val SELECTED_STROKE_DP = 2f
    }
}
