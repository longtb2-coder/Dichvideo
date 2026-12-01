plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val signingStorePath = System.getenv("DICHVIDEO_STORE_FILE")

android {
    namespace = "com.longkaka.dichvideo"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.longkaka.dichvideo"
        minSdk = 26
        targetSdk = 35
        versionCode = 17
        versionName = "1.1.15"
        ndk { abiFilters += "arm64-v8a" }
    }

    buildFeatures { buildConfig = true }

    // sherpa-onnx and LaMa both bundle ONNX Runtime for several ABIs.
    // The app ships arm64-v8a only; choose one copy for each ABI path to avoid
    // duplicate-native-library merge failures from transitive AAR contents.
    packaging {
        jniLibs {
            pickFirsts += "**/libonnxruntime.so"
        }
    }

    signingConfigs {
        create("release") {
            if (!signingStorePath.isNullOrBlank()) {
                storeFile = file(signingStorePath)
                storePassword = System.getenv("DICHVIDEO_STORE_PASSWORD")
                keyAlias = System.getenv("DICHVIDEO_KEY_ALIAS")
                keyPassword = System.getenv("DICHVIDEO_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug { }
        release {
            if (!signingStorePath.isNullOrBlank()) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt") }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    // Media3 Transformer: actual MP4 rendering and timed overlays.
    implementation("androidx.media3:media3-transformer:1.9.0")
    implementation("androidx.media3:media3-effect:1.9.0")
    implementation("androidx.media3:media3-common:1.9.0")
    implementation("com.google.android.material:material:1.12.0")
    // Offline Chinese speech recognition (SenseVoice) via sherpa-onnx Android JNI.
    implementation("com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v1.13.5")
    // On-device LaMa inpainting for pixel-level background reconstruction.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.27.0")
    // On-device Chinese OCR; no API key or per-request cloud fee.
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    // On-device Chinese-to-Vietnamese translation; downloads language models on demand.
    implementation("com.google.mlkit:translate:17.0.3")
    testImplementation("junit:junit:4.13.2")
    // Use a real JSON implementation in local JVM tests (Android stubs throw "not mocked").
    testImplementation("org.json:json:20240303")
}
