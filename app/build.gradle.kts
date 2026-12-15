import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
}

// Firebase (push + Crashlytics) is wired only when its config file is present, so the app
// builds and runs without it (e.g. on a fresh clone or in CI without the secret).
val hasFirebaseConfig = file("google-services.json").exists()
if (hasFirebaseConfig) {
    apply(plugin = libs.plugins.google.services.get().pluginId)
    apply(plugin = libs.plugins.firebase.crashlytics.get().pluginId)
}

// Supabase settings come from local.properties or the environment, never from the repo.
// Only the public anon key belongs here: the app relies on row-level security, and a
// service-role key must never ship in an APK.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun config(name: String, default: String = ""): String =
    localProps.getProperty(name) ?: System.getenv(name)?.takeIf { it.isNotBlank() } ?: default

android {
    namespace = "com.stepq.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "in.stepq.app"
        minSdk = 28
        targetSdk = 37
        versionCode = config("VERSION_CODE", "1").toInt()
        versionName = config("VERSION_NAME", "1.0.0")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "SUPABASE_URL", "\"${config("SUPABASE_URL", "https://koagkmedvsplbgmltehk.supabase.co")}\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"${config("SUPABASE_ANON_KEY")}\"")
        buildConfigField("boolean", "FIREBASE_ENABLED", hasFirebaseConfig.toString())
        // Google sign-in: the *Web* OAuth client ID from Google Cloud (public, not a secret).
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"${config("GOOGLE_WEB_CLIENT_ID")}\"")
        // Buying inside the app (Pro, QRun hosting, streak restores). Off until the Android app
        // takes payment through Google Play Billing: Play's payments policy doesn't allow an
        // outside checkout for digital goods. Off: every buy button falls back to "ask for Pro".
        buildConfigField("boolean", "IN_APP_PAYMENTS", config("IN_APP_PAYMENTS", "false").toBoolean().toString())
    }

    signingConfigs {
        // One shared debug key for every machine and CI, so its SHA-1 can be registered with
        // Google sign-in once. Debug keys are not secret; release builds use their own key.
        getByName("debug") {
            storeFile = file("keystore/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        // The Play upload key: never in the repo. Set STEPQ_KEYSTORE (path to the .jks),
        // STEPQ_KEYSTORE_PASSWORD, STEPQ_KEY_ALIAS and STEPQ_KEY_PASSWORD in local.properties
        // or the environment (CI secrets). Without them, release builds are left unsigned.
        if (config("STEPQ_KEYSTORE").isNotBlank()) {
            create("upload") {
                storeFile = file(config("STEPQ_KEYSTORE"))
                storePassword = config("STEPQ_KEYSTORE_PASSWORD")
                keyAlias = config("STEPQ_KEY_ALIAS", "upload")
                keyPassword = config("STEPQ_KEY_PASSWORD", config("STEPQ_KEYSTORE_PASSWORD"))
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfigs.findByName("upload")?.let { signingConfig = it }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Put the native libraries' symbol tables in the bundle, so Play can read native
            // crashes and ANRs (and stops warning that debug symbols are missing).
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    // Data layer, models and the Free/Pro and streak rules, shared with the iOS app.
    implementation(project(":shared"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.work.runtime)
    implementation(libs.lottie.compose)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    // Razorpay's checkout (StepQ Pro, QRun hosting, streak restores). Only the public key id
    // reaches the app; orders are made and checked by the razorpay-checkout Edge Function.
    implementation(libs.razorpay.checkout)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.supabase.auth)
    implementation(libs.supabase.postgrest)
    implementation(libs.supabase.storage)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.kotlinx.serialization.json)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.crashlytics)

    implementation(libs.health.connect)
    implementation(libs.credentials)
    implementation(libs.credentials.play.services)
    implementation(libs.googleid)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}

// Robolectric downloads Android jars from Maven Central at test time. Set ROBOLECTRIC_REPO_URL
// to use a mirror where Central is rate-limited.
tasks.withType<Test>().configureEach {
    System.getenv("ROBOLECTRIC_REPO_URL")?.let { systemProperty("robolectric.dependency.repo.url", it) }
}
