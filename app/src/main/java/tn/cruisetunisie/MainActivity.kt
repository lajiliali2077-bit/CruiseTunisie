package tn.cruisetunisie

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.navigation.NavController
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.setupWithNavController
import com.google.android.material.bottomnavigation.BottomNavigationView

/** Single Activity: hosts the NavHostFragment and the bottom navigation bar. */
class MainActivity : AppCompatActivity() {

    private lateinit var navController: NavController
    private lateinit var bottomNav: BottomNavigationView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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

    private companion object {
        val TOP_LEVEL_DESTINATIONS = setOf(
            R.id.homeFragment,
            R.id.mapFragment,
            R.id.groupsFragment,
            R.id.forumFragment,
            R.id.profileFragment,
        )
    }
}
