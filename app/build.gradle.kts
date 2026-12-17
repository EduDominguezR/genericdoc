plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
}

android {
  namespace = "com.genericdoc.app"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  val isReleaseApkSplit = gradle.startParameter.taskNames.any {
    it.contains("assembleRelease", ignoreCase = true) ||
      it.contains("assembleOnline", ignoreCase = true)
  }

  defaultConfig {
    applicationId = "com.genericdoc.app"
    minSdk = 24
    targetSdk = 36
    versionCode = 1
    versionName = "1.0"

    if (!isReleaseApkSplit) {
      ndk {
        abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86_64")
      }
    }

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  if (isReleaseApkSplit) {
    splits {
      abi {
        isEnable = true
        reset()
        include("armeabi-v7a", "arm64-v8a")
        isUniversalApk = true
      }
    }
    packaging {
      jniLibs {
        excludes += listOf("**/x86/**", "**/x86_64/**")
      }
    }
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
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
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Uses debugConfig when ${rootDir}/debug.keystore exists; otherwise falls back to Android's default debug keystore.
      signingConfig = if (file("${rootDir}/debug.keystore").exists()) {
        signingConfigs.getByName("debugConfig")
      } else {
        signingConfigs.getByName("debug")
      }
    }
    create("online") {
      initWith(getByName("release"))
      applicationIdSuffix = ".online"
      versionNameSuffix = "-online"
      matchingFallbacks += listOf("release")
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
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

androidComponents {
  beforeVariants(selector().withBuildType("online")) { variantBuilder ->
    variantBuilder.hostTests[com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE]?.enable = true
  }
}

gradle.taskGraph.whenReady {
  val runningReleasePackaging = allTasks.any { task ->
    val name = task.name.lowercase()
    !name.contains("test") &&
      !name.contains("lint") &&
      (name.contains("release") || name.contains("online")) &&
      (name.contains("assemble") || name.contains("bundle") || name.contains("package") || name.contains("sign"))
  }
  if (runningReleasePackaging) {
    val releaseCfg = android.signingConfigs.getByName("release")
    val missing = mutableListOf<String>()
    if (releaseCfg.storeFile?.exists() != true) {
      missing += "KEYSTORE_PATH (no existe ${releaseCfg.storeFile})"
    }
    if (releaseCfg.storePassword.isNullOrBlank()) {
      missing += "STORE_PASSWORD"
    }
    if (releaseCfg.keyPassword.isNullOrBlank()) {
      missing += "KEY_PASSWORD"
    }
    if (missing.isNotEmpty()) {
      throw GradleException(
        "Falta configuración de firma para release/online: ${missing.joinToString(", ")}."
      )
    }
  }
}

ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))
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
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.opencv)
  implementation(libs.pdfbox.android)
  implementation(libs.tesseract4android)
  implementation(libs.zxing.core)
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
  "ksp"(libs.androidx.room.compiler)
}
