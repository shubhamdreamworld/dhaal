import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val releaseBuild = gradle.startParameter.taskNames.any { it.contains("Release") }

// Release signing: drop `keystore.properties` (storeFile, storePassword, keyAlias, keyPassword;
// storeFile relative to the project root, e.g. keystore/dhaal-release.jks) next to this file's
// parent and `assembleRelease` signs with it. Both are git-ignored and live only on the owner's
// machine (backup: Documents\Dhaal-signing-backup). Without them the release APK is UNSIGNED
// (`app-release-unsigned.apk`): it cannot be installed until signed, and never pretends to be
// a release by carrying the debug key.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "app.dhaal"
    compileSdk {
        // GeckoView 158 needs Android API 37.2 (a minor SDK release).
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.dhaal"
        minSdk = 26
        targetSdk = 36
        versionCode = 7
        versionName = "0.3.0"
        manifestPlaceholders["label"] = "Dhaal"
        // -PphoneTest: a copy that lives beside the real Dhaal on a phone, for trying things out.
        if (project.hasProperty("phoneTest")) {
            applicationIdSuffix = ".test"
            manifestPlaceholders["label"] = "Dhaal test"
        }
    }

    // GeckoView ships native code for every CPU (~90 MB each): one APK per CPU for releases,
    // emulator + modern phones only for debug builds.
    splits {
        abi {
            isEnable = releaseBuild
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) create("release") {
            storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
            storePassword = keystoreProps.getProperty("storePassword")
            keyAlias = keystoreProps.getProperty("keyAlias")
            keyPassword = keystoreProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        debug {
            if (!releaseBuild) ndk { abiFilters += listOf("x86_64", "arm64-v8a") }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    androidResources {
        // The default pattern drops asset folders starting with "_", which removes uBlock Origin's
        // _locales folder and makes Gecko reject the extension.
        ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:!CVS:!thumbs.db:!picasa.ini:!*~"
    }
    packaging {
        // GeckoView keeps its libraries compressed in the APK and extracts them itself.
        jniLibs { useLegacyPackaging = true }
        resources {
            // Bouncy Castle's post-quantum tables (~8 MB) come with PdfBox-Android but are never used.
            excludes += listOf("org/bouncycastle/**", "META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
        }
    }
    testOptions {
        // PdfBox logs through android.util.Log, which only exists as a stub off the phone.
        unitTests.isReturnDefaultValues = true
        // `./gradlew :app:testDebugUnitTest -Pdhaal.live=1 --tests '*YtLive*'` runs the live
        // YouTube harness (YtLiveHarnessTest), which talks to YouTube; without the property it
        // is skipped and the normal test run touches no network.
        unitTests.all { test -> test.systemProperty("dhaal.live", (project.findProperty("dhaal.live") ?: "").toString()) }
    }
}

// Google's "Firelog" usage-reporting transport, which ML Kit (the Gemini Nano client) pulls in, is
// kept out of every configuration. The classes ML Kit resolves at start-up are provided as no-ops in
// src/main/java/com/google/android/datatransport (see TransportRuntime.java and TransportStubTest).
configurations.all {
    exclude(group = "com.google.android.datatransport")
}

dependencies {
    implementation(libs.geckoview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.work.runtime)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.tor.android)
    implementation(libs.iptproxy)
    implementation(libs.mediapipe.genai)
    implementation(libs.mlkit.genai.prompt)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.fragment)
    // YouTube: which streams a video has (NewPipeExtractor, GPL-3.0-or-later; see README "Licence").
    // Its requests go through Dhaal's own network path (download/Net.kt), never a client of its own.
    implementation(libs.newpipe.extractor)
    // PDF tools (pdf/PdfTools.kt); the viewer itself is pdf.js in assets/reader.
    implementation(libs.pdfbox.android)
    // Unit tests for the pure logic (playlists, file names): ./gradlew :app:testDebugUnitTest
    testImplementation(libs.junit)
}

// PdfBox-Android keeps its fonts and glyph lists as Android assets, which unit tests on the computer
// can't see: they are unpacked onto the tests' classpath, where the library looks for them too.
val pdfboxAar: Configuration by configurations.creating { isTransitive = false }
dependencies { pdfboxAar(variantOf(libs.pdfbox.android) { artifactType("aar") }) }
val pdfboxAssets by tasks.registering(Copy::class) {
    from({ pdfboxAar.map { zipTree(it) } }) { include("assets/**"); eachFile { path = path.removePrefix("assets/") }; includeEmptyDirs = false }
    into(layout.buildDirectory.dir("pdfbox-assets"))
}
tasks.withType<Test>().configureEach {
    dependsOn(pdfboxAssets)
    // After Android's plugin has set the classpath, or it would replace this.
    doFirst { classpath += files(layout.buildDirectory.dir("pdfbox-assets")) }
}
