package tn.cruisetunisie.ui.common

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import tn.cruisetunisie.R
import tn.cruisetunisie.data.location.LastKnownLocation

/**
 * Runtime location permission with rationale and refusal handling (SPEC §5.4).
 *
 * Must be created as a property of the fragment (it registers an ActivityResult launcher, which is
 * only allowed before the fragment is STARTED):
 * ```
 * private val locationPermission = LocationPermission(this) { granted -> ... }
 * ```
 * - [request] shows a French rationale dialog first when Android says the user needs an explanation;
 * - after a refusal where Android will no longer show its own dialog ("Ne plus demander"), a dialog
 *   offers to open the app settings page.
 * [onResult] receives true as soon as FINE or COARSE (approximate) location is granted.
 */
class LocationPermission(
    private val fragment: Fragment,
    private val onResult: (granted: Boolean) -> Unit,
) {

    private val launcher: ActivityResultLauncher<Array<String>> =
        fragment.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val granted = result.values.any { it } || isGranted()
            if (!granted && fragment.isAdded && !shouldShowRationale()) {
                // Denied and Android won't ask again: the only way back is the settings page.
                showSettingsDialog()
            }
            onResult(granted)
        }

    /** True when FINE or COARSE location is granted. */
    fun isGranted(): Boolean = fragment.context?.let { LastKnownLocation.hasPermission(it) } ?: false

    /** Asks for the permission (rationale first when needed). Calls [onResult] with true at once if already granted. */
    fun request() {
        if (!fragment.isAdded) return
        when {
            isGranted() -> onResult(true)
            shouldShowRationale() -> showRationale()
            else -> launcher.launch(PERMISSIONS)
        }
    }

    private fun shouldShowRationale(): Boolean =
        PERMISSIONS.any { fragment.shouldShowRequestPermissionRationale(it) }

    private fun showRationale() {
        MaterialAlertDialogBuilder(fragment.requireContext())
            .setTitle(R.string.location_permission_title)
            .setMessage(R.string.location_permission_rationale)
            .setNegativeButton(R.string.location_permission_not_now) { _, _ -> onResult(false) }
            .setPositiveButton(R.string.location_permission_continue) { _, _ -> launcher.launch(PERMISSIONS) }
            .setOnCancelListener { onResult(false) }
            .show()
    }

    private fun showSettingsDialog() {
        MaterialAlertDialogBuilder(fragment.requireContext())
            .setTitle(R.string.location_permission_denied_title)
            .setMessage(R.string.location_permission_denied_message)
            .setNegativeButton(R.string.location_permission_not_now, null)
            .setPositiveButton(R.string.location_permission_open_settings) { _, _ -> openAppSettings() }
            .show()
    }

    private fun openAppSettings() {
        val context = fragment.context ?: return
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            fragment.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // Very unusual ROM without the app details page: nothing else to offer.
        }
    }

    companion object {
        val PERMISSIONS: Array<String> = arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
    }
}
