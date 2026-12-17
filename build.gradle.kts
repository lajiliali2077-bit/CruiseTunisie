// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.navigation.safeargs) apply false
    alias(libs.plugins.google.services) apply false
    // Pins the Kotlin Gradle plugin used by AGP built-in Kotlin (libraries need Kotlin 2.4 metadata).
    alias(libs.plugins.kotlin.android) apply false
}
