import java.io.File
import java.util.Random

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing: pass these as environment variables to sign the Play Store bundle directly.
// Without them the release bundle is built unsigned.
val releaseStoreFile: String? = System.getenv("SB_KEYSTORE_PATH")
val releaseStorePassword: String? = System.getenv("SB_KEYSTORE_PASSWORD")
val releaseKeyAlias: String? = System.getenv("SB_KEY_ALIAS")
val releaseKeyPassword: String? = System.getenv("SB_KEY_PASSWORD")
val hasReleaseKey = !releaseStoreFile.isNullOrBlank() && file(releaseStoreFile!!).exists()

// Google's public test ads (https://developers.google.com/admob/android/test-ads)
val TEST_ADMOB_APP_ID = "ca-app-pub-3940256099942544~3347511713"
val TEST_ADMOB_BANNER_ID = "ca-app-pub-3940256099942544/9214589741"
val TEST_ADMOB_INTERSTITIAL_ID = "ca-app-pub-3940256099942544/1033173712"
val TEST_ADMOB_REWARDED_ID = "ca-app-pub-3940256099942544/5224354917"

android {
    namespace = "com.spacebachao.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.spacebachao.app"
        minSdk = 29
        targetSdk = 36
        versionCode = 37
        versionName = "3.4.1"
        // Test builds unlock Pro for the developer. Always false in the Play Store build.
        buildConfigField("boolean", "DEV_PRO", "false")
        // AdMob (free plan). Real IDs go in gradle.properties; until then Google's test ads are used.
        fun prop(name: String, fallback: String) =
            (project.findProperty(name) as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: fallback
        manifestPlaceholders["admobAppId"] = prop("admobAppId", TEST_ADMOB_APP_ID)
        buildConfigField("String", "ADMOB_BANNER_ID", "\"${prop("admobBannerId", TEST_ADMOB_BANNER_ID)}\"")
        buildConfigField("String", "ADMOB_INTERSTITIAL_ID", "\"${prop("admobInterstitialId", TEST_ADMOB_INTERSTITIAL_ID)}\"")
        buildConfigField("String", "ADMOB_REWARDED_ID", "\"${prop("admobRewardedId", TEST_ADMOB_REWARDED_ID)}\"")
        // Anti-tamper: Google Play's public licensing key and app-signing certificate (see gradle.properties)
        val playLicenseKey = (project.findProperty("playLicenseKey") as String?)?.trim().orEmpty()
        val playCertSha256 = (project.findProperty("playCertSha256") as String?)
            ?.replace(":", "")?.trim()?.uppercase().orEmpty()
        buildConfigField("String", "PLAY_LICENSE_KEY", "\"$playLicenseKey\"")
        buildConfigField("String", "PLAY_CERT_SHA256", "\"$playCertSha256\"")
    }

    signingConfigs {
        // Fixed test key (checked in on purpose) so test builds can update each other.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("release") {
            if (hasReleaseKey) {
                storeFile = file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // No key on this machine = unsigned bundle (it gets signed separately with the upload key).
            signingConfig = if (hasReleaseKey) signingConfigs.getByName("release") else null
        }
        // Same as release (small, fast), but signed with the test key and Pro unlocked, for the developer's phone.
        create("preview") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            // The test APK is installed on phones only: leave out the x86 copies of the AI engine
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            matchingFallbacks += listOf("release")
            buildConfigField("boolean", "DEV_PRO", "true")
            // Test builds always show Google's test ads (tapping your own real ads can get AdMob to block you)
            buildConfigField("String", "ADMOB_BANNER_ID", "\"$TEST_ADMOB_BANNER_ID\"")
            buildConfigField("String", "ADMOB_INTERSTITIAL_ID", "\"$TEST_ADMOB_INTERSTITIAL_ID\"")
            buildConfigField("String", "ADMOB_REWARDED_ID", "\"$TEST_ADMOB_REWARDED_ID\"")
        }
        getByName("debug") {
            buildConfigField("boolean", "DEV_PRO", "true")
            buildConfigField("String", "ADMOB_BANNER_ID", "\"$TEST_ADMOB_BANNER_ID\"")
            buildConfigField("String", "ADMOB_INTERSTITIAL_ID", "\"$TEST_ADMOB_INTERSTITIAL_ID\"")
            buildConfigField("String", "ADMOB_REWARDED_ID", "\"$TEST_ADMOB_REWARDED_ID\"")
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
    // The AI model is read straight from the APK (memory-mapped), so it must not be compressed
    androidResources {
        noCompress += listOf("tflite")
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
        disable += "UnsafeOptInUsageError"
    }
}

// ----- App size -----
// The app's own code is only ~4 MB (compression runs on the phone's built-in encoders).
// A very small app can look untrustworthy on the Play Store, so the owner chose to ship it at ~76 MB:
// this adds one asset of filler data the app never reads. Change PAD_MB to make the app bigger or smaller
// (0 = no filler).
// Set to the byte so the signed Play Store file (AAB) is exactly 80,000,000 bytes (shown as 80 MB on phones).
// When the app's real content changes, measure the signed AAB and change this by the difference.
val PAD_BYTES = 57_124_366L

abstract class PadAssetTask : DefaultTask() {
    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Input
    abstract val sizeBytes: Property<Long>

    @TaskAction
    fun write() {
        val dir = outputDir.get().asFile
        dir.deleteRecursively()
        dir.mkdirs()
        val total = sizeBytes.get()
        if (total <= 0L) return
        // Random bytes don't compress, so the download really is this big. Fixed seed = same file every build.
        val rnd = Random(20261204L)
        val buf = ByteArray(1 shl 20)
        File(dir, "pack.bin").outputStream().buffered().use { out ->
            var left = total
            while (left > 0L) {
                rnd.nextBytes(buf)
                val n = minOf(left, buf.size.toLong()).toInt()
                out.write(buf, 0, n)
                left -= n
            }
        }
    }
}

/** The privacy policy (PRIVACY.md, also the public page) is copied into the app so it opens inside the app. */
abstract class PolicyAssetTask : DefaultTask() {
    @get:InputFile
    abstract val source: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val dir = outputDir.get().asFile
        dir.deleteRecursively()
        File(dir, "policy").mkdirs()
        source.get().asFile.copyTo(File(dir, "policy/PRIVACY.md"), overwrite = true)
    }
}

val policyAsset = tasks.register<PolicyAssetTask>("generatePolicyAsset") {
    source.set(rootProject.layout.projectDirectory.file("PRIVACY.md"))
    outputDir.set(layout.buildDirectory.dir("generated/policyAsset"))
}

val padAsset = tasks.register<PadAssetTask>("generatePadAsset") {
    sizeBytes.set(PAD_BYTES)
    outputDir.set(layout.buildDirectory.dir("generated/padAsset"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(padAsset, PadAssetTask::outputDir)
        variant.sources.assets?.addGeneratedSourceDirectory(policyAsset, PolicyAssetTask::outputDir)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    // HEIC photos: same quality, much smaller files (phone's HEVC encoder)
    implementation("androidx.heifwriter:heifwriter:1.0.0")

    // Video compression (on-device, hardware encoder)
    val media3 = "1.5.1"
    implementation("androidx.media3:media3-transformer:$media3")
    implementation("androidx.media3:media3-common:$media3")
    implementation("androidx.media3:media3-container:$media3")
    implementation("androidx.media3:media3-muxer:$media3")

    // Pro unlock (Google Play payments go through the Play Store app)
    implementation("com.android.billingclient:billing:8.0.0")

    // Free-plan usage that survives uninstall + reinstall (kept by Google Play services on the phone)
    implementation("com.google.android.gms:play-services-auth-blockstore:16.4.0")

    // Ads on the free plan + consent form (EU/UK)
    implementation("com.google.android.gms:play-services-ads:25.4.0")
    implementation("com.google.android.ump:user-messaging-platform:3.2.0")

    // Play rating popup (shown after the app has clearly helped)
    implementation("com.google.android.play:review:2.0.2")

    // AI Enhance: LiteRT (TensorFlow Lite) with the GPU delegate; 16 KB page-size ready
    implementation("com.google.ai.edge.litert:litert:1.4.0")
    implementation("com.google.ai.edge.litert:litert-gpu:1.4.0")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}
