package tn.cruisetunisie.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.slider.Slider
import tn.cruisetunisie.R
import tn.cruisetunisie.core.BaseFragment
import tn.cruisetunisie.data.local.Settings
import tn.cruisetunisie.data.local.Units
import tn.cruisetunisie.databinding.FragmentSettingsBinding

/** Preferences (SPEC §5.5): dark theme, ghost mode, default radius, notifications, units. */
class SettingsFragment : BaseFragment<FragmentSettingsBinding>(FragmentSettingsBinding::inflate) {

    private val viewModel: SettingsViewModel by viewModels { SettingsViewModel.factory(container) }

    /** True while the screen copies DataStore values into the controls: their listeners must not write back. */
    private var rendering = false
    private var units: Units = Units.KM
    private var dragging = false

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                viewModel.setNotificationsEnabled(true)
            } else {
                setChecked { binding.switchNotifications.isChecked = false }
                showMessage(R.string.settings_notifications_denied)
            }
        }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        with(binding) {
            settingsToolbar.setNavigationOnClickListener { findNavController().navigateUp() }

            switchDarkTheme.setOnCheckedChangeListener { _, checked ->
                if (rendering) return@setOnCheckedChangeListener
                viewModel.setDarkTheme(checked)
                // Applied at once (the activity is recreated); CruiseApp also follows the stored value.
                AppCompatDelegate.setDefaultNightMode(
                    if (checked) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO,
                )
            }
            switchGhostMode.setOnCheckedChangeListener { _, checked ->
                if (!rendering) viewModel.setGhostMode(checked)
            }
            switchNotifications.setOnCheckedChangeListener { _, checked ->
                if (rendering) return@setOnCheckedChangeListener
                if (checked && needsNotificationPermission()) {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    viewModel.setNotificationsEnabled(checked)
                }
            }
            rowDarkTheme.setOnClickListener { switchDarkTheme.toggle() }
            rowGhostMode.setOnClickListener { switchGhostMode.toggle() }
            rowNotifications.setOnClickListener { switchNotifications.toggle() }

            radiusSlider.setLabelFormatter { value -> radiusText(value.toInt()) }
            radiusSlider.addOnChangeListener { _, value, _ -> radiusValue.text = radiusText(value.toInt()) }
            radiusSlider.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: Slider) { dragging = true }
                override fun onStopTrackingTouch(slider: Slider) {
                    dragging = false
                    viewModel.setRadiusKm(slider.value.toInt())
                }
            })
            // Keyboard / accessibility changes do not go through touch tracking: save them too.
            radiusSlider.addOnChangeListener { _, value, fromUser ->
                if (fromUser && !rendering && !dragging) viewModel.setRadiusKm(value.toInt())
            }

            unitsGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
                if (!isChecked || rendering) return@addOnButtonCheckedListener
                viewModel.setUnits(if (checkedId == R.id.unitsMiles) Units.MILES else Units.KM)
            }
        }

        viewModel.settings.collectWithLifecycle { it?.let(::render) }
    }

    private fun render(s: Settings) = setChecked {
        with(binding) {
            units = s.units
            if (switchDarkTheme.isChecked != s.darkTheme) switchDarkTheme.isChecked = s.darkTheme
            if (switchGhostMode.isChecked != s.ghostMode) switchGhostMode.isChecked = s.ghostMode
            if (switchNotifications.isChecked != s.notificationsEnabled) {
                switchNotifications.isChecked = s.notificationsEnabled
            }
            val radius = DistanceFormat.snapRadius(s.radiusKm)
            if (radiusSlider.value.toInt() != radius && !dragging) radiusSlider.value = radius.toFloat()
            radiusValue.text = radiusText(radiusSlider.value.toInt())
            val unitId = if (s.units == Units.MILES) R.id.unitsMiles else R.id.unitsKm
            if (unitsGroup.checkedButtonId != unitId) unitsGroup.check(unitId)
        }
    }

    private inline fun setChecked(block: () -> Unit) {
        rendering = true
        try {
            block()
        } finally {
            rendering = false
        }
    }

    private fun radiusText(km: Int): String {
        val number = DistanceFormat.radiusNumber(km, units)
        return when (units) {
            Units.KM -> getString(R.string.settings_distance_km, number)
            Units.MILES -> getString(R.string.settings_distance_miles, number)
        }
    }

    private fun needsNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
}
