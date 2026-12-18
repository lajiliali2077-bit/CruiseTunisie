package tn.cruisetunisie.data.location

/**
 * Decision rule of the app-level 60 s position sharing (SPEC §5.4), kept in plain Kotlin so it is
 * tested on the JVM. The position is shared only while the app is in the foreground, a user is
 * signed in, location permission is granted, ghost mode is off and the user is not banned.
 * During an ongoing sortie the foreground service already publishes every 10 s, so the 60 s
 * publisher stays idle to avoid duplicate writes.
 */
object LocationPublishPolicy {

    /** Foreground publishing period (SPEC §5.4). */
    const val FOREGROUND_INTERVAL_MS = 60_000L

    fun shouldPublish(
        appInForeground: Boolean,
        hasSession: Boolean,
        permissionGranted: Boolean,
        ghostMode: Boolean,
        banned: Boolean,
        sortieTracking: Boolean = false,
    ): Boolean = appInForeground && hasSession && permissionGranted && !ghostMode && !banned && !sortieTracking
}
