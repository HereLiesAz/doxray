import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Read API keys from local.properties (falls back to empty strings, in which case
// the app uses the scraper paths instead of the API paths at runtime).
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun secret(key: String): String =
    localProps.getProperty(key) ?: System.getenv(key) ?: ""

// When `gh.packages.url` is configured (in local.properties or as the GH_PACKAGES_URL
// env var) we pull the real closed-beta Meta Wearables DAT SDK from GitHub Packages.
// Otherwise we compile against a tiny local stub that mirrors the SDK's public
// signatures so the rest of the app still builds and runs (sans glasses I/O).
val hasMetaSdk: Boolean = run {
    val url = localProps.getProperty("gh.packages.url") ?: System.getenv("GH_PACKAGES_URL")
    !url.isNullOrBlank()
}

// Load version properties
val versionPropsFile = project.rootProject.file("version.properties")
val versionProps = Properties().apply {
    if (versionPropsFile.exists()) {
        versionPropsFile.inputStream().use { load(it) }
    }
}

// Load local properties
val localProperties = Properties().apply {
    val localPropertiesFile = project.rootProject.file("local.properties")
    if (localPropertiesFile.exists()) {
        localPropertiesFile.inputStream().use { load(it) }
    }
}

var currentVersionCode = versionProps.getProperty("versionBuild", "1").toInt()

// Automatically increment versionCode for release builds
val isReleaseBuild = gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }
if (isReleaseBuild) {
    currentVersionCode++
    versionProps.setProperty("versionBuild", currentVersionCode.toString())
    versionPropsFile.outputStream().use {
        versionProps.store(it, "Auto-incremented by release build")
    }
}

val verMajor = versionProps.getProperty("versionMajor", "1")
val verMinor = versionProps.getProperty("versionMinor", "0")
val verPatch = versionProps.getProperty("versionPatch", "0")
val currentVersionName = "$verMajor.$verMinor.$verPatch"
// Published APKs must advertise the same identity as their GitHub asset.
val publishedVersion = providers.gradleProperty("publishedVersionName").orNull
val publishedBuild = publishedVersion?.let { name ->
    require(Regex("[0-9]+(?:\\.[0-9]+){3}").matches(name)) { "Expected a four-part published version" }
    name.substringAfterLast('.').toInt().also { build ->
        require(build in 1..2100000000 && build.toString() == providers.gradleProperty("versionBuild").orNull)
    }
}

android {
    namespace = "com.hereliesaz.doxray"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.hereliesaz.doxray"
        minSdk = 28
        targetSdk = 37
        versionCode = publishedBuild ?: currentVersionCode
        versionName = publishedVersion ?: currentVersionName
        buildConfigField("boolean", "PUBLISHED_GITHUB_BUILD", (publishedVersion != null && providers.environmentVariable("GITHUB_EVENT_NAME").orNull == "push").toString())

        buildConfigField("String", "SERPAPI_KEY", "\"${secret("SERPAPI_KEY")}\"")
        buildConfigField("String", "FACESEEK_KEY", "\"${secret("FACESEEK_KEY")}\"")
        buildConfigField("String", "LENSO_KEY", "\"${secret("LENSO_KEY")}\"")
        buildConfigField("String", "FACECHECK_KEY", "\"${secret("FACECHECK_KEY")}\"")
        buildConfigField("String", "PIMEYES_KEY", "\"${secret("PIMEYES_KEY")}\"")
        buildConfigField("String", "TINEYE_KEY", "\"${secret("TINEYE_KEY")}\"")
        buildConfigField("String", "TINEYE_SECRET", "\"${secret("TINEYE_SECRET")}\"")
        buildConfigField("boolean", "HAS_META_SDK", hasMetaSdk.toString())
    }

    buildTypes {
        debug {
            buildConfigField("boolean", "DEBUG_CAPTURE_HTTP", "true")
        }
        release {
            isMinifyEnabled = false
            buildConfigField("boolean", "DEBUG_CAPTURE_HTTP", "false")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
    buildFeatures {
        buildConfig = true
        compose = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.isReturnDefaultValues = true
    }

    ksp {
        arg("room.schemaLocation", "$projectDir/schemas")
    }

    androidResources {
        noCompress.add("tflite")
    }

    sourceSets.getByName("main") {
        if (!hasMetaSdk) {
            java.srcDir("src/stub/java")
        }
    }
}

dependencies {
    implementation("com.github.HereLiesAz.AzNavRail:aznavrail-updates-compat:7052fedf07d3235b74c4848ab5284031393c6d5b")
    implementation("androidx.core:core-ktx:1.18.0")

    // Coroutines & Lifecycle
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")

    // Jetpack Compose
    val composeBom = platform("androidx.compose:compose-bom:2026.05.00")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // Networking
    implementation("com.squareup.retrofit2:retrofit:3.0.0")
    implementation("com.squareup.retrofit2:converter-gson:3.0.0")
    implementation("com.google.code.gson:gson:2.14.0")
    implementation("com.squareup.okhttp3:okhttp:5.3.2")
    implementation("com.squareup.okhttp3:logging-interceptor:5.3.2")

    // JSON parsing used by service implementations and scrapers
    implementation("org.json:json:20231013")

    // Meta Wearables Device Access Toolkit (DAT) — closed-beta dependency.
    // Resolution requires gh.packages.url + credentials in local.properties.
    // Falls back to local stub classes under src/stub/java/ when unconfigured.
    if (hasMetaSdk) {
        implementation("com.facebook.wearables:dat-android:1.0.0-beta")
    } else {
        logger.lifecycle("Meta DAT SDK: gh.packages.url not set, using local stub classes from src/stub/java/")
    }

    // Scraping
    implementation("org.jsoup:jsoup:1.22.2")

    // CameraX
    implementation("androidx.camera:camera-core:1.3.4")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.camera:camera-view:1.3.4")

    // OSMdroid map tiles
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation("androidx.preference:preference:1.2.1")

    // ML Kit
    implementation("com.google.mlkit:face-detection:16.1.7")
    implementation("com.google.mlkit:text-recognition:16.0.1")

    // TensorFlow Lite
    implementation("org.tensorflow:tensorflow-lite:2.17.0")
    implementation("org.tensorflow:tensorflow-lite-support:0.5.0")

    // Room
    val roomVersion = "2.8.4"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // Navigation rail
    implementation("com.github.HereLiesAz:AzNavRail:8.11")
    implementation("androidx.navigation:navigation-compose:2.9.5")

    // Compose ViewModel binding
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")

    // Location (Fused Provider)
    implementation("com.google.android.gms:play-services-location:21.3.0")

    // Testing
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:5.3.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.05.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.room:room-testing:2.8.4")
}

// Best-effort download of the MobileFaceNet TFLite model at build time.
// Override the URL via the `tflite.model.url` Gradle property. If the URL is
// blank, unreachable, or returns an error, the build continues; the runtime
// EmbeddingGenerator will log a warning and skip local face deduplication.
val downloadTfliteModel by tasks.registering {
    val urlProvider = providers.gradleProperty("tflite.model.url")
    val outFile = layout.projectDirectory.file("src/main/assets/mobilefacenet.tflite").asFile
    outputs.file(outFile)
    outputs.upToDateWhen { outFile.exists() }
    onlyIf {
        !outFile.exists() && urlProvider.isPresent && urlProvider.get().isNotBlank()
    }
    doLast {
        outFile.parentFile.mkdirs()
        val rawUrl = urlProvider.get()
        try {
            val url = uri(rawUrl).toURL()
            logger.lifecycle("Downloading TFLite model from $url")
            url.openStream().use { input ->
                outFile.outputStream().use { output -> input.copyTo(output) }
            }
        } catch (e: Exception) {
            logger.warn("Could not download TFLite model from $rawUrl (${e.message}). " +
                "Drop a mobilefacenet.tflite into app/src/main/assets/ manually, " +
                "or override `tflite.model.url` to a working mirror.")
            // Ensure no partial file is left behind
            if (outFile.exists() && outFile.length() == 0L) outFile.delete()
        }
    }
}

tasks.named("preBuild").configure { dependsOn(downloadTfliteModel) }

/**
 * Reports whether the closed-beta Meta Wearables DAT SDK is available.
 *  - If `gh.packages.url` is unset → prints WARN with the stub-fallback note.
 *  - If set → tries to resolve the dependency and prints OK or the error.
 *
 * Usage: `./gradlew verifyMetaSdk`
 */
tasks.register("verifyMetaSdk") {
    group = "verification"
    description = "Verifies whether the real Meta Wearables DAT SDK can be resolved."
    doLast {
        if (!hasMetaSdk) {
            logger.lifecycle("WARN: gh.packages.url not configured in local.properties. " +
                "Stub fallback active. To use the real SDK, set gh.user, gh.token, " +
                "and gh.packages.url=https://maven.pkg.github.com/facebook/meta-wearables-dat-android.")
            return@doLast
        }
        val cfg = configurations.findByName("debugRuntimeClasspath")
        if (cfg == null) {
            logger.lifecycle("WARN: debugRuntimeClasspath configuration not found.")
            return@doLast
        }
        try {
            val resolved = cfg.resolvedConfiguration.firstLevelModuleDependencies
                .any { it.moduleGroup == "com.facebook.wearables" && it.moduleName == "dat-android" }
            if (resolved) {
                logger.lifecycle("OK: real DAT SDK resolved (com.facebook.wearables:dat-android).")
            } else {
                logger.lifecycle("WARN: stub fallback active — DAT SDK not present on classpath despite gh.packages.url being set.")
            }
        } catch (e: Exception) {
            logger.lifecycle("ERROR: could not resolve DAT SDK: ${e.message}")
        }
    }
}
