package tn.cruisetunisie.ui.home

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import tn.cruisetunisie.CruiseApp
import tn.cruisetunisie.R
import tn.cruisetunisie.core.EventPeriod
import tn.cruisetunisie.core.EventQuery
import tn.cruisetunisie.core.VisibilityFilter
import tn.cruisetunisie.data.local.Units
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.databinding.SheetEventFiltersBinding
import tn.cruisetunisie.ui.settings.DistanceFormat

/**
 * "Filtres" bottom sheet: type, visibility, period and radius. It edits a local copy of the query and hands it
 * to the shared [HomeViewModel] (owned by the parent HomeFragment) only when the user taps "Appliquer".
 */
class FilterSheet : BottomSheetDialogFragment() {

    private var _binding: SheetEventFiltersBinding? = null
    private val binding get() = checkNotNull(_binding)

    private val viewModel: HomeViewModel by viewModels(
        ownerProducer = { requireParentFragment() },
        factoryProducer = { HomeViewModel.Factory((requireActivity().application as CruiseApp).container) },
    )

    /** Slider position kept while the radius switch is off, so turning it back on restores it. */
    private var radiusKm: Int = DistanceFormat.snapRadius(DEFAULT_RADIUS_KM)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = SheetEventFiltersBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val settings = viewModel.settings.value
        val ui = viewModel.ui.value
        render(viewModel.query.value, settings.radiusKm, settings.units, hasLocation = ui?.hasLocation == true)

        with(binding) {
            radiusSwitch.setOnCheckedChangeListener { _, checked -> renderRadius(checked, settings.units) }
            radiusSlider.addOnChangeListener { _, value, _ ->
                radiusKm = value.toInt()
                renderRadius(radiusSwitch.isChecked, settings.units)
            }
            resetButton.setOnClickListener {
                render(HomeLogic.resetFilters(viewModel.query.value), settings.radiusKm, settings.units, ui?.hasLocation == true)
            }
            applyButton.setOnClickListener {
                viewModel.applyFilters(readQuery())
                dismiss()
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun render(q: EventQuery, defaultRadiusKm: Int, units: Units, hasLocation: Boolean) = with(binding) {
        typeSortie.isChecked = EventType.SORTIE in q.types
        typeCarMeet.isChecked = EventType.CAR_MEET in q.types
        visibilityGroup.check(
            when (q.visibility) {
                VisibilityFilter.ALL -> R.id.visibilityAll
                VisibilityFilter.PUBLIC -> R.id.visibilityPublic
                VisibilityFilter.MY_GROUPS -> R.id.visibilityGroups
            },
        )
        periodGroup.check(
            when (q.period) {
                EventPeriod.ALL -> R.id.periodAll
                EventPeriod.TODAY -> R.id.periodToday
                EventPeriod.WEEK -> R.id.periodWeek
                EventPeriod.MONTH -> R.id.periodMonth
            },
        )
        // Off by default; when turned on, the slider starts at the radius chosen in the settings.
        radiusKm = DistanceFormat.snapRadius(q.radiusKm ?: defaultRadiusKm)
        radiusSlider.value = radiusKm.toFloat()
        radiusSwitch.isChecked = q.radiusKm != null
        radiusHint.isVisible = !hasLocation
        renderRadius(radiusSwitch.isChecked, units)
    }

    private fun renderRadius(enabled: Boolean, units: Units) = with(binding) {
        radiusSlider.isEnabled = enabled
        radiusValue.text = if (enabled) {
            val number = DistanceFormat.radiusNumber(radiusKm, units)
            getString(if (units == Units.MILES) R.string.filters_radius_value_mi else R.string.filters_radius_value_km, number)
        } else {
            getString(R.string.filters_radius_off)
        }
    }

    private fun readQuery(): EventQuery = with(binding) {
        val types = buildSet {
            if (typeSortie.isChecked) add(EventType.SORTIE)
            if (typeCarMeet.isChecked) add(EventType.CAR_MEET)
        }
        EventQuery(
            types = HomeLogic.normalizeTypes(types),
            visibility = when (visibilityGroup.checkedChipId) {
                R.id.visibilityPublic -> VisibilityFilter.PUBLIC
                R.id.visibilityGroups -> VisibilityFilter.MY_GROUPS
                else -> VisibilityFilter.ALL
            },
            period = when (periodGroup.checkedChipId) {
                R.id.periodToday -> EventPeriod.TODAY
                R.id.periodWeek -> EventPeriod.WEEK
                R.id.periodMonth -> EventPeriod.MONTH
                else -> EventPeriod.ALL
            },
            radiusKm = if (radiusSwitch.isChecked) radiusKm else null,
        )
    }

    companion object {
        const val TAG = "event_filters"
        private const val DEFAULT_RADIUS_KM = 50
    }
}
