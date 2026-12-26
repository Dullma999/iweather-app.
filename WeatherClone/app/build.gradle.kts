import java.util.Base64

plugins { id("com.android.application"); id("org.jetbrains.kotlin.android"); id("org.jetbrains.kotlin.plugin.compose") }

// Fixed debug signing key, stored base64-encoded so every CI build is signed
// with the SAME key. Without this, each GitHub Actions runner generates a
// fresh debug keystore and Android refuses to update the installed app
// ("App not installed"), forcing an uninstall every time. Debug only;
// F-Droid builds the release variant and signs it themselves.
val debugKeystore = file("build/debug.keystore")
if (!debugKeystore.exists()) {
    debugKeystore.parentFile.mkdirs()
    debugKeystore.writeBytes(Base64.getDecoder().decode(file("debug.keystore.b64").readText().trim()))
}

android { namespace = "com.skyglass.weather"; compileSdk = 36
 defaultConfig { applicationId = "com.skyglass.weather"; minSdk = 26; targetSdk = 36; versionCode = 130; versionName = "3.21.5" }
 // Play upload key: supplied through CI secrets / local env, never committed.
 // PLAY_UPLOAD_KEYSTORE = path to keystore file, PLAY_UPLOAD_STORE_PASSWORD,
 // PLAY_UPLOAD_KEY_ALIAS, PLAY_UPLOAD_KEY_PASSWORD. Without them the release
 // build falls back to the fixed debug key so bundleRelease still works for
 // testing; a Play upload must use the real upload key.
 val playKeystore = System.getenv("PLAY_UPLOAD_KEYSTORE")
 signingConfigs {
  create("fixedDebug") { storeFile = debugKeystore; storeType = "PKCS12"; storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android" }
  if (playKeystore != null) create("playUpload") {
   storeFile = file(playKeystore); storeType = "PKCS12"
   storePassword = System.getenv("PLAY_UPLOAD_STORE_PASSWORD")
   keyAlias = System.getenv("PLAY_UPLOAD_KEY_ALIAS")
   keyPassword = System.getenv("PLAY_UPLOAD_KEY_PASSWORD")
  }
 }
 buildTypes {
  debug { signingConfig = signingConfigs.getByName("fixedDebug") }
  release {
   isMinifyEnabled = true; isShrinkResources = true
   ndk { debugSymbolLevel = "FULL" }
   proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
   signingConfig = if (playKeystore != null) signingConfigs.getByName("playUpload") else signingConfigs.getByName("fixedDebug")
  }
 }
 buildFeatures { compose = true; buildConfig = true }
 // 511 camera keys: CI secrets -> env -> BuildConfig, never committed.
 // Users never enter keys; empty default keeps keyless feeds working.
 defaultConfig {
  buildConfigField("String", "ON511_KEY", "\"" + (System.getenv("ON511_KEY") ?: "").replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
  buildConfigField("String", "NB511_KEY", "\"" + (System.getenv("NB511_KEY") ?: "").replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
 }
 compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
 kotlinOptions { jvmTarget = "17" }
}
dependencies { implementation(platform("androidx.compose:compose-bom:2024.12.01")); implementation("androidx.activity:activity-compose:1.10.0"); implementation("androidx.core:core-ktx:1.15.0"); implementation("androidx.compose.material3:material3"); implementation("androidx.compose.foundation:foundation"); implementation("androidx.compose.animation:animation"); implementation("androidx.compose.ui:ui"); implementation("androidx.work:work-runtime-ktx:2.10.0"); implementation("com.google.android.play:app-update:2.1.0")
    // The update library asks for a version of this that is too old for the permission questions.
    constraints { implementation("androidx.fragment:fragment:1.8.5") } }
