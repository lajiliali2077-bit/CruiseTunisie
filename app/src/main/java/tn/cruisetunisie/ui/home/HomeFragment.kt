package tn.cruisetunisie.ui.home

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.core.EventSort
import tn.cruisetunisie.core.hideKeyboard
import tn.cruisetunisie.databinding.FragmentHomeBinding

/**
 * "Accueil" tab (SPEC §5.3): upcoming Sorties and Car meets as route-line cards, with text search, sort chips,
 * a filter sheet, pull-to-refresh and the "Créer une sortie" button. Rendering only; logic in [HomeViewModel].
 */
class HomeFragment : BaseFragment<FragmentHomeBinding>(FragmentHomeBinding::inflate) {

    private val viewModel: HomeViewModel by viewModels { HomeViewModel.Factory(container) }

    private val adapter = eventAdapter { event -> openEvent(event.id) }

    // Latest values of the three streams that decide the empty / error / loading area.
    private var lastUi: HomeViewModel.HomeUi? = null
    private var isRefreshing = false
    private var refreshError: Int? = null
    private var emptyShowsRetry = false

    private val locationPermission = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        if (result.values.any { it }) viewModel.loadLocation()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        with(binding) {
            eventsList.adapter = adapter
            eventsList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    if (dy > SCROLL_SLOP) createEventFab.shrink() else if (dy < -SCROLL_SLOP) createEventFab.extend()
                }
            })
            homeRefresh.setColorSchemeColors(
                MaterialColors.getColor(homeRefresh, androidx.appcompat.R.attr.colorPrimary),
            )
            homeRefresh.setOnRefreshListener { viewModel.refresh() }

            searchInput.setText(viewModel.query.value.text)
            searchInput.doAfterTextChanged { viewModel.setText(it?.toString().orEmpty()) }
            searchInput.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) hideKeyboard()
                actionId == EditorInfo.IME_ACTION_SEARCH
            }

            sortGroup.setOnCheckedStateChangeListener { _, ids ->
                val sort = when (ids.firstOrNull()) {
                    R.id.sortDistance -> EventSort.DISTANCE
                    R.id.sortPopularity -> EventSort.POPULARITY
                    else -> EventSort.DATE
                }
                if (sort != viewModel.query.value.sort) viewModel.setSort(sort)
            }
            filtersButton.setOnClickListener { openFilters() }
            emptyResetButton.setOnClickListener {
                if (emptyShowsRetry) {
                    viewModel.refresh()
                } else {
                    searchInput.text = null
                    viewModel.resetFilters()
                }
            }
            createEventFab.setOnClickListener { createEvent() }
        }

        viewModel.firstName.collectWithLifecycle { name ->
            binding.greeting.text = if (name == null) getString(R.string.home_greeting_anonymous) else getString(R.string.home_greeting, name)
        }
        viewModel.ui.collectWithLifecycle(::render)
        viewModel.refreshing.collectWithLifecycle {
            binding.homeRefresh.isRefreshing = it
            isRefreshing = it
            renderEmptyState()
        }
        viewModel.refreshError.collectWithLifecycle {
            refreshError = it
            renderEmptyState()
        }
        viewModel.messages.collectWithLifecycle { showMessage(it) }

        setUpLocation()
    }

    private fun render(ui: HomeViewModel.HomeUi?): Unit = with(binding) {
        lastUi = ui
        if (ui == null) return@with
        adapter.submitList(ui.items.map { EventRow(it, ui.units) })

        val sortChip = when (ui.query.sort) {
            EventSort.DATE -> R.id.sortDate
            EventSort.DISTANCE -> R.id.sortDistance
            EventSort.POPULARITY -> R.id.sortPopularity
        }
        if (sortGroup.checkedChipId != sortChip) sortGroup.check(sortChip)

        filtersButton.text = if (ui.activeFilters == 0) {
            getString(R.string.home_filters)
        } else {
            getString(R.string.home_filters_active, ui.activeFilters)
        }

        renderEmptyState()
    }

    /**
     * Area under the chips when the list is empty: hidden while the first refresh runs (the pull-to-refresh
     * spinner is the loading state), an error with « Réessayer » when nothing is cached and the refresh failed,
     * otherwise an invitation to create an event or to clear the filters.
     */
    private fun renderEmptyState(): Unit = with(binding) {
        val ui = lastUi
        val empty = ui != null && ui.items.isEmpty()
        emptyCard.isVisible = empty && !isRefreshing
        if (ui == null || !emptyCard.isVisible) return@with
        val error = refreshError
        val narrowed = ui.hasAnyEvent && (ui.activeFilters > 0 || ui.query.text.isNotBlank())
        emptyShowsRetry = !ui.hasAnyEvent && error != null
        when {
            emptyShowsRetry -> {
                emptyTitle.setText(R.string.home_error_title)
                emptyBody.text = getString(error ?: R.string.error_generic)
                emptyResetButton.setText(R.string.retry)
            }
            narrowed -> {
                emptyTitle.setText(R.string.home_empty_filtered_title)
                emptyBody.setText(R.string.home_empty_filtered_body)
                emptyResetButton.setText(R.string.home_empty_reset)
            }
            else -> {
                emptyTitle.setText(R.string.home_empty_title)
                emptyBody.setText(R.string.home_empty_body)
            }
        }
        emptyResetButton.isVisible = emptyShowsRetry || narrowed
    }

    private fun openFilters() {
        if (childFragmentManager.findFragmentByTag(FilterSheet.TAG) != null) return
        FilterSheet().show(childFragmentManager, FilterSheet.TAG)
    }

    private fun createEvent() {
        if (!viewModel.canWrite()) {
            showMessage(R.string.error_banned)
            return
        }
        val nav = findNavController()
        if (nav.currentDestination?.id == R.id.homeFragment) {
            nav.navigate(HomeFragmentDirections.actionHomeFragmentToCreateEventFragment())
        }
    }

    private fun openEvent(eventId: String) {
        val nav = findNavController()
        if (nav.currentDestination?.id == R.id.homeFragment) {
            nav.navigate(HomeFragmentDirections.actionHomeFragmentToEventDetailFragment(eventId))
        }
    }

    /**
     * Distance needs the position: granted -> read it; otherwise explain once per launch, then ask.
     * Refusing is fine: cards show « Distance inconnue » and the distance sort falls back to the date.
     */
    private fun setUpLocation() {
        val ctx = requireContext()
        val granted = LOCATION_PERMISSIONS.any {
            ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED
        }
        if (granted) {
            viewModel.loadLocation()
            return
        }
        if (HomeViewModel.locationAsked) return
        HomeViewModel.locationAsked = true
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.home_location_title)
            .setMessage(R.string.home_location_message)
            .setNegativeButton(R.string.home_location_later, null)
            .setPositiveButton(R.string.home_location_allow) { _, _ -> locationPermission.launch(LOCATION_PERMISSIONS) }
            .show()
    }

    private companion object {
        const val SCROLL_SLOP = 8
        val LOCATION_PERMISSIONS = arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
    }
}
