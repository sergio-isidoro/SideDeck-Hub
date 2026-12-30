import java.util.Properties
import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "io.github.sergioisidoro.sidedeckhub"
    minSdk = 24
    targetSdk = 36
    versionCode = 233   // (only goes up: the numbering restarted at 1.0.0, after 2.3.0)
    versionName = "1.1.1"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    // the release key is never in the repository: a properties file outside it (SIDEDECK_SIGNING, or
    // %USERPROFILE%\.android\sidedeck-release.properties: storeFile, storePassword, keyAlias, keyPassword), or the
    // environment (KEYSTORE_PATH, STORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD). Without either, the release APK is unsigned.
    create("release") {
      val props = Properties()
      val pf = file(System.getenv("SIDEDECK_SIGNING") ?: "${System.getProperty("user.home")}/.android/sidedeck-release.properties")
      if (pf.isFile) pf.inputStream().use { props.load(it) }
      val path = System.getenv("KEYSTORE_PATH") ?: props.getProperty("storeFile")
      if (path != null && file(path).isFile) {
        storeFile = file(path)
        storePassword = System.getenv("STORE_PASSWORD") ?: props.getProperty("storePassword")
        keyAlias = System.getenv("KEY_ALIAS") ?: props.getProperty("keyAlias") ?: "sidedeck"
        keyPassword = System.getenv("KEY_PASSWORD") ?: props.getProperty("keyPassword")
      }
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release").takeIf { it.storeFile != null }
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  // (the release's "lint vital" step needs extra downloads; the debug build and the tests check the same code)
  lint { checkReleaseBuilds = false }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Mirror the latest built APK into release/ without changing Gradle's standard build outputs
abstract class CopyApkToDistTask : DefaultTask() {
  @get:InputDirectory
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val apkDir: DirectoryProperty

  @get:OutputFile
  abstract val outputApk: RegularFileProperty

  @TaskAction
  fun copyApk() {
    val srcApk = apkDir.get().asFile
      .listFiles { f -> f.isFile && f.extension == "apk" }
      ?.firstOrNull()
      ?: throw GradleException("No APK found in ${apkDir.get().asFile.absolutePath}")
    val dest = outputApk.get().asFile
    val outDir = dest.parentFile
    outDir.mkdirs()
    outDir.listFiles { f ->
      f.isFile &&
        f.name.startsWith("SideDeck_Hub_V") &&
        (f.name.endsWith(".apk") || f.name.endsWith(".apk.sha256")) &&
        f != dest &&
        f.name != "${dest.name}.sha256"
    }?.forEach { it.delete() }
    srcApk.copyTo(dest, overwrite = true)
    logger.lifecycle("Copied latest APK -> ${dest.path} (${dest.length()} bytes)")
  }
}

val repoRootDir = if (rootProject.projectDir.name == "android_app") {
  rootProject.projectDir.parentFile
} else {
  rootProject.projectDir
}
val distApkFileName = "SideDeck_Hub_V${android.defaultConfig.versionName ?: "1.1.1"}.apk"
val distApkTarget = repoRootDir.resolve("release/$distApkFileName")

val copyDebugApkToDist = tasks.register<CopyApkToDistTask>("copyDebugApkToDist") {
  apkDir.set(layout.buildDirectory.dir("outputs/apk/debug"))
  outputApk.set(layout.file(provider { distApkTarget }))
}

val copyReleaseApkToDist = tasks.register<CopyApkToDistTask>("copyReleaseApkToDist") {
  apkDir.set(layout.buildDirectory.dir("outputs/apk/release"))
  outputApk.set(layout.file(provider { distApkTarget }))
}

tasks.configureEach {
  if (name == "assembleDebug") {
    finalizedBy(copyDebugApkToDist)
  } else if (name == "assembleRelease") {
    finalizedBy(copyReleaseApkToDist)
  }
}

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  // implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.camera.camera2)
  implementation(libs.androidx.camera.core)
  implementation(libs.androidx.camera.lifecycle)
  implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  // implementation(libs.androidx.room.ktx)
  // implementation(libs.androidx.room.runtime)
  // implementation(libs.coil.compose)
  // implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  // implementation(libs.firebase.firestore)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  // implementation(libs.firebase.appcheck.recaptcha)
  // implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.kotlinx.serialization.json)
  // implementation(libs.logging.interceptor)
  implementation(libs.mlkit.barcode.scanning)
  // implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  // implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  // "ksp"(libs.androidx.room.compiler)
  // "ksp"(libs.moshi.kotlin.codegen)
}
