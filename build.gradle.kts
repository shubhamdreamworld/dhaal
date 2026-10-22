// AGP 9 compiles Kotlin itself ("built-in Kotlin"); listing the Kotlin plugin here only puts
// Kotlin 2.4.20 on the build classpath, which GeckoView 158 requires.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}
