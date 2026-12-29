plugins {
    alias(libs.plugins.android.application) apply false
    // Not applied to :app (AGP 9 has built-in Kotlin); declared so AGP uses this Kotlin version.
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.room) apply false
}
