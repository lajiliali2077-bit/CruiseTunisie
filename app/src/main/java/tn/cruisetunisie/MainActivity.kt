package tn.cruisetunisie

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.os.LocaleListCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavController
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.setupWithNavController
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Single Activity: hosts the NavHostFragment and the bottom navigation bar. */
class MainActivity : AppCompatActivity() {

    private lateinit var navController: NavController
    private lateinit var bottomNav: BottomNavigationView

    /** API 33+: POST_NOTIFICATIONS (reminders, messages, friend requests). Refusal is respected. */
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* nothing: helper checks it */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // French only, whatever the phone language: library widgets (date/time pickers) speak French too.
        // Must run from an Activity: on API 33+ AppCompat finds the LocaleManager through it. Once set, the
        // system keeps it (the activity is recreated a single time on the very first launch).
        if (AppCompatDelegate.getApplicationLocales().toLanguageTags() != FRENCH) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(FRENCH))
        }
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)

        bottomNav = findViewById(R.id.bottom_nav)
        // Edge-to-edge: the bottom bar is padded by the navigation bar inset; each fragment pads its own top
        // (BaseFragment.applyInsets).
        ViewCompat.setOnApplyWindowInsetsListener(bottomNav) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            view.updatePadding(left = bars.left, right = bars.right, bottom = bars.bottom)
            insets
        }

        val navHost = supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as NavHostFragment
        navController = navHost.navController
        bottomNav.setupWithNavController(navController)
        navController.addOnDestinationChangedListener { _, destination, _ ->
            setBottomNavVisible(destination.id in TOP_LEVEL_DESTINATIONS)
        }

        askNotificationPermissionAfterLogin()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Deep links from notifications (cruisetunisie://...) while the activity is already running.
        if (::navController.isInitialized) navController.handleDeepLink(intent)
    }

    fun setBottomNavVisible(visible: Boolean) {
        bottomNav.isVisible = visible
    }

    /**
     * API 33+: once a user is logged in, explains in one sentence why notifications help, then asks for
     * POST_NOTIFICATIONS. Asked only once per installation (the settings screen can ask again later).
     */
    private fun askNotificationPermissionAfterLogin() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val uiPrefs = getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE)
        if (uiPrefs.getBoolean(KEY_NOTIF_ASKED, false)) return
        val container = (application as CruiseApp).container
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                container.authRepo.session.filterNotNull().first()
                if (uiPrefs.getBoolean(KEY_NOTIF_ASKED, false)) return@repeatOnLifecycle
                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    uiPrefs.edit { putBoolean(KEY_NOTIF_ASKED, true) }
                    return@repeatOnLifecycle
                }
                uiPrefs.edit { putBoolean(KEY_NOTIF_ASKED, true) }
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle(R.string.notif_permission_title)
                    .setMessage(R.string.notif_permission_message)
                    .setPositiveButton(R.string.notif_permission_allow) { _, _ ->
                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    .setNegativeButton(R.string.notif_permission_later, null)
                    .show()
            }
        }
    }

    private companion object {
        val TOP_LEVEL_DESTINATIONS = setOf(
            R.id.homeFragment,
            R.id.mapFragment,
            R.id.groupsFragment,
            R.id.forumFragment,
            R.id.profileFragment,
        )
        const val UI_PREFS = "cruise_ui"
        const val KEY_NOTIF_ASKED = "notif_permission_asked"
    }
}

private const val FRENCH = "fr-FR"
