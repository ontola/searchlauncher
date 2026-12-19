import java.security.KeyStore
import java.security.MessageDigest

plugins {
  id("com.android.application")
  id("org.jetbrains.kotlin.android")
  id("org.jetbrains.kotlin.plugin.compose")
  id("kotlin-kapt")
  id("com.diffplug.spotless") version "6.25.0"
}

// Falls back to an empty string rather than failing configuration, so building outside a git
// checkout — from a source tarball, say — still works.
fun runGit(vararg args: String): String =
  runCatching {
      providers
        .exec {
          commandLine("git", *args)
          workingDir = projectDir
        }
        .standardOutput
        .asText
        .get()
        .trim()
    }
    .getOrDefault("")

val gitHash = runGit("rev-parse", "--short", "HEAD").ifEmpty { "unknown" }
val buildDate = runGit("log", "-1", "--format=%cs").ifEmpty { "unknown" }
val releaseKeyStorePath = System.getenv("SIGNING_KEY_STORE_PATH") ?: "upload.jks"
val releaseKeyStoreFile = file(releaseKeyStorePath)
val hasReleaseSigning = releaseKeyStoreFile.exists()
// In-process instrumentation accesses app internals and needs an unshrunk diagnostic build.
// Shipped Gecko APKs always use the optimized default; performance/ drives those externally.
val geckoDebug = providers.gradleProperty("geckoDebug").map(String::toBoolean).getOrElse(false)
// SurfaceView is the validated default; an override remains available for renderer comparisons.
val geckoSurfaceView =
  providers.gradleProperty("geckoSurfaceView").map(String::toBoolean).getOrElse(true)
// F-Droid builds without GeckoView: it may only use dependencies it can build from source, and
// GeckoView comes prebuilt from Mozilla's Maven repository. `-Pengine=webview` swaps in the system
// WebView engine (src/webview) and leaves Gecko and its repository out of the build entirely.
val browserEngine = providers.gradleProperty("engine").getOrElse("gecko")
val useGecko =
  when (browserEngine) {
    "gecko" -> true
    "webview" -> false
    else -> throw GradleException("Unknown -Pengine=$browserEngine, expected gecko or webview")
  }

android {
  namespace = "com.searchlauncher.app"
  compileSdk = 37

  defaultConfig {
    applicationId = "com.searchlauncher.app"
    minSdk = 29
    targetSdk = 36
    // Gecko ships these architectures; do not produce an x86 slice without a browser engine.
    ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86_64") }
    // F-Droid greps these two literals out of this file to notice new release tags, so
    // they have to stay plain literals and be bumped in the commit that gets tagged. The series
    // starts at 250 to clear 242, the highest the old commit-count scheme ever shipped.
    versionCode = 317
    versionName = "0.1.14"

    buildConfigField("String", "GIT_HASH", "\"$gitHash\"")
    buildConfigField("String", "BUILD_DATE", "\"$buildDate\"")
    buildConfigField("boolean", "GECKO_SURFACE_VIEW", geckoSurfaceView.toString())

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    vectorDrawables { useSupportLibrary = true }
  }

  signingConfigs {
    if (hasReleaseSigning) {
      create("release") {
        storeFile = releaseKeyStoreFile
        storePassword = System.getenv("SIGNING_STORE_PASSWORD") ?: "password"
        keyAlias = System.getenv("SIGNING_KEY_ALIAS") ?: "upload"
        keyPassword = System.getenv("SIGNING_KEY_PASSWORD") ?: "password"
      }
    }
  }

  buildTypes {
    debug {
      applicationIdSuffix = ".debug"
      // Shows up wherever the version does - the settings screen, Android's app info - so the two
      // installs can be told apart there as well as by their name.
      versionNameSuffix = "-debug"
    }
    create("gecko") {
      // Experimental refers to the engine, not to debug-mode UI performance. Keep the
      // existing signing identity so installs upgrade in place, but optimize like release.
      isDebuggable = geckoDebug
      isMinifyEnabled = !geckoDebug
      isShrinkResources = !geckoDebug
      signingConfig = signingConfigs.getByName("debug")
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      applicationIdSuffix = ".gecko"
      versionNameSuffix = "-gecko"
      ndk { abiFilters += "arm64-v8a" }
      matchingFallbacks += listOf("release")
    }
    release {
      // Always on, and deliberately not behind a property. F-Droid builds a plain
      // `assembleRelease`, so anything only our CI passes would make its APK differ from the
      // released one and fail reproducible-build verification.
      isMinifyEnabled = true
      isShrinkResources = true
      // AGP otherwise writes the checkout's git details into the APK, and what it finds depends on
      // how the tree was obtained: a clone gets a revision, a worktree gets NO_VALID_GIT_FOUND.
      // That difference alone breaks reproducible builds. BuildConfig.GIT_HASH still records it.
      vcsInfo { include = false }
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      if (hasReleaseSigning) {
        signingConfig = signingConfigs.getByName("release")
      }
    }
  }
  buildTypes.create("preview") {
    initWith(buildTypes.getByName("release"))
    // CI previews must coexist with both Play and locally signed Gecko/debug installs.
    // Fork/local previews without the distribution key also need a different identity.
    applicationIdSuffix = if (hasReleaseSigning) ".debug.preview" else ".debug.preview.local"
    versionNameSuffix = "-debug-preview"
    signingConfig = signingConfigs.getByName(if (hasReleaseSigning) "release" else "debug")
    matchingFallbacks += listOf("release")
  }

  sourceSets {
    getByName("main") {
      val engineDir = if (useGecko) "src/browser" else "src/webview"
      java.srcDir("$engineDir/java")
      assets.srcDir("$engineDir/assets")
      res.srcDir("$engineDir/res")
    }
  }
  testBuildType = providers.gradleProperty("testBuildType").getOrElse("debug")
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  // Robolectric Compose tests (multi-touch keyboard input) need the merged test manifest.
  testOptions { unitTests.isIncludeAndroidResources = true }

  // AGP otherwise signs a dependency list into the APK for Google Play's benefit. F-Droid's
  // scanner rejects it as an extra signing block, and it tells our users nothing.
  dependenciesInfo {
    includeInApk = false
    includeInBundle = false
  }

  packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

// A release APK uses our GitHub/F-Droid key, not Google's Play app signing key.
// Even a copy in another Android user/profile prevents Play from installing it.
val allowNonPlayReleaseInstall =
  providers.gradleProperty("allowNonPlayReleaseInstall").map(String::toBoolean).getOrElse(false)

gradle.taskGraph.whenReady {
  if (!allowNonPlayReleaseInstall && allTasks.any { it.path == ":app:installRelease" }) {
    throw GradleException(
      "Local release APKs conflict with Google Play installs, including copies in other profiles. " +
        "Use installGecko (optimized Debug) or installDebug. For deliberate GitHub/F-Droid " +
        "release testing on an isolated device, pass -PallowNonPlayReleaseInstall=true."
    )
  }
}

// A file named upload.jks is not proof that it contains the distribution key.
// Reject ad-hoc keys before they can produce an incompatible production-package APK/AAB.
val verifyReleaseSigningIdentity =
  tasks.register("verifyReleaseSigningIdentity") {
    doLast {
      if (hasReleaseSigning) {
        val store =
          KeyStore.getInstance(
            releaseKeyStoreFile,
            (System.getenv("SIGNING_STORE_PASSWORD") ?: "password").toCharArray(),
          )
        val certificate =
          store.getCertificate(System.getenv("SIGNING_KEY_ALIAS") ?: "upload")
            ?: throw GradleException(
              "Release signing alias has no certificate. Use assembleGecko for test builds."
            )
        val fingerprint =
          MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString("") {
            "%02x".format(it)
          }
        check(fingerprint == "553f628023ac5739ed10cfdfad26e9c79ad5ef669cd187c8effa97c733b1d6b0") {
          "Unrecognized release signing certificate ($fingerprint). " +
            "Use assembleGecko or assembleDebug for development; release requires the pinned distribution key."
        }
      }
    }
  }

tasks
  .matching { it.name == "validateSigningRelease" || it.name == "validateSigningPreview" }
  .configureEach { dependsOn(verifyReleaseSigningIdentity) }

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

spotless {
  kotlin {
    target("**/*.kt")
    targetExclude("**/build/**/*.kt")
    ktfmt("0.47").googleStyle()
  }
  kotlinGradle {
    target("*.gradle.kts")
    ktfmt("0.47").googleStyle()
  }
}

dependencies {
  // All app variants use the same pinned browser engine, except the F-Droid WebView build.
  if (useGecko) implementation("org.mozilla.geckoview:geckoview:157.0.20260924084938")
  implementation("androidx.core:core-ktx:1.17.0")
  implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
  implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
  implementation("androidx.savedstate:savedstate-ktx:1.4.0")
  implementation("androidx.activity:activity-compose:1.11.0")
  implementation(platform("androidx.compose:compose-bom:2025.11.00"))
  implementation("androidx.compose.ui:ui")
  implementation("androidx.compose.ui:ui-graphics")
  implementation("androidx.compose.ui:ui-tooling-preview")
  implementation("androidx.compose.material3:material3")
  implementation("androidx.compose.material:material-icons-extended")
  implementation("com.google.android.material:material:1.12.0")
  implementation("androidx.documentfile:documentfile:1.0.1")

  // Native WebAuthn browser-mode integration (system WebView owns credential handling).
  implementation("androidx.webkit:webkit:1.14.0")

  // AppSearch
  implementation("androidx.appsearch:appsearch:1.1.0")
  implementation("androidx.appsearch:appsearch-local-storage:1.1.0")
  implementation("androidx.appsearch:appsearch-platform-storage:1.1.0")
  testImplementation("androidx.test:core-ktx:1.7.0")
  androidTestImplementation("androidx.test:core-ktx:1.7.0")
  kapt("androidx.appsearch:appsearch-compiler:1.1.0")

  // Coroutines
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

  // DataStore
  implementation("androidx.datastore:datastore-preferences:1.1.7")

  // Palette for color extraction
  implementation("androidx.palette:palette-ktx:1.0.0")

  testImplementation("junit:junit:4.13.2")
  // The search shortcut list is JSON, and plain JVM tests would otherwise hit android.jar's stubs.
  testImplementation("org.json:json:20240303")
  androidTestImplementation("androidx.test.ext:junit:1.3.0")
  androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
  androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
  androidTestImplementation(platform("androidx.compose:compose-bom:2025.11.00"))
  androidTestImplementation("androidx.compose.ui:ui-test-junit4")
  debugImplementation("androidx.compose.ui:ui-tooling")
  debugImplementation("androidx.compose.ui:ui-test-manifest")
  implementation("io.coil-kt:coil-compose:2.5.0")
  testImplementation("org.robolectric:robolectric:4.16")
  testImplementation(platform("androidx.compose:compose-bom:2025.11.00"))
  testImplementation("androidx.compose.ui:ui-test-junit4")
  testImplementation("io.mockk:mockk:1.14.6")
  implementation("io.sentry:sentry-android:8.16.0")
}
