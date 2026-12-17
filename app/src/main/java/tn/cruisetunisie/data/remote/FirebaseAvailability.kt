package tn.cruisetunisie.data.remote

import android.content.Context
import com.google.firebase.FirebaseApp
import tn.cruisetunisie.BuildConfig

/**
 * Tells whether Firebase can be used. When app/google-services.json is missing the app runs in
 * local mode (Room only) instead of crashing. Never throws.
 */
class FirebaseAvailability(context: Context) {

    val isConfigured: Boolean = BuildConfig.FIREBASE_CONFIGURED && hasFirebaseApp(context.applicationContext)

    private fun hasFirebaseApp(context: Context): Boolean = try {
        FirebaseApp.getApps(context).isNotEmpty()
    } catch (_: Throwable) {
        false
    }
}
