plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val build = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
// The permanent key: the workflow puts the file's path and its password here for main builds. Without them the build is signed with a throwaway key.
val keyFile: String? = System.getenv("AIHELPER_KEYSTORE")?.takeIf { it.isNotEmpty() }
// Phones get the arm64 part. In test builds the debug app is for the x86_64 test phones on GitHub.
val testPhone = System.getenv("AIHELPER_TEST_PHONE") == "true"

android {
    namespace = "com.bspblueprint.aihelper"
    compileSdk = 35
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "com.bspblueprint.aihelper"
        minSdk = 26
        targetSdk = 35
        versionCode = build
        versionName = "1.0.$build"
        buildConfigField("boolean", "TRIAL", "$testPhone")
        buildConfigField("String", "REPO", "\"${System.getenv("GITHUB_REPOSITORY") ?: "bspblueprint/thunai"}\"")
        externalNativeBuild { cmake { arguments += listOf("-DCMAKE_BUILD_TYPE=Release", "-DANDROID_STL=c++_shared", "-DTHUNAI_GPU=${if (testPhone) "ON" else "OFF"}", "-DTHUNAI_TPU=${if (testPhone) "ON" else "OFF"}") } }
        manifestPlaceholders["label"] = "@string/app_name"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    externalNativeBuild {
        cmake {
            path("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    signingConfigs {
        if (keyFile != null) create("fixed") {
            storeFile = file(keyFile)
            storeType = "PKCS12"
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = "aihelper"
            keyPassword = System.getenv("KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        debug { ndk { abiFilters += if (testPhone) "x86_64" else "arm64-v8a" } }
        release {
            ndk { abiFilters += "arm64-v8a" }
            // the APK of a pull request is an app of its own: it can be tried next to the installed one, whose key it doesn't have
            if (testPhone) { applicationIdSuffix = ".trial"; manifestPlaceholders["label"] = "Thunai test" }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (keyFile != null) "fixed" else "debug")
        }
    }

    // The test of the Pixel 9's TPU is only in the builds of pull requests, with its own code, screen and manifest. Releases have none of it.
    if (testPhone) {
        sourceSets["main"].java.srcDir("src/tpu/java")
        sourceSets["main"].assets.srcDir("src/tpu/assets")
        sourceSets["test"].java.srcDir("src/tpuUnitTest/java")
        sourceSets["androidTest"].java.srcDir("src/tpuTest/java")
        for (type in listOf("debug", "release")) sourceSets[type].manifest.srcFile("src/tpu/AndroidManifest.xml")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // the CPU builds of llama.cpp are found as files in the app's library folder, so the libraries are unpacked when it is installed
    packaging {
        jniLibs.useLegacyPackaging = true
        // One of the CPU builds is left out: on an ARM server that can run both, the one with SVE2 read 6% (Qwen3.5) to 20% (Gemma 4) slower than
        // the one with i8mm, and wrote equally fast. A Pixel 9a would have taken it. llama.cpp then takes the next best one.
        // The test APK has it, only to compare it on a real phone.
        if (!testPhone) jniLibs.excludes += "**/libggml-cpu-android_armv9.0_1.so"
        resources.excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/DEPENDENCIES", "/META-INF/LICENSE*", "/META-INF/NOTICE*")
    }
    testOptions { unitTests.isReturnDefaultValues = true }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }

// Each pull request's APK has its number in its name, so that two of them can be tried side by side: every build has a key of its own,
// and Android doesn't let an app with one key replace the same app with another.
val pull = Regex("refs/pull/(\\d+)/").find(System.getenv("GITHUB_REF") ?: "")?.groupValues?.get(1)
if (testPhone && pull != null) android.buildTypes.getByName("release") {
    applicationIdSuffix = ".trial$pull"
    manifestPlaceholders["label"] = "Thunai test $pull"
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // speech to text (Whisper) and text to speech (Kokoro), downloaded by the workflow from sherpa-onnx's releases
    implementation(files("libs/sherpa-onnx-2.0.4.aar"))
    // Google's engine for Gemma, with its parts for the graphics chip. Used on Pixel 9 phones only.
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.21.0")
    // reading the text of PDF datasheets
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    // unpacking the voice models (.tar.bz2)
    implementation("org.apache.commons:commons-compress:1.27.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    // draws a screen piece on the test phone, to check its layout
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.04.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
