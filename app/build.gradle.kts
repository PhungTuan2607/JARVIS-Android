import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val localProperties = Properties().apply {
    val propertiesFile = rootProject.file("local.properties")

    if (propertiesFile.exists()) {
        propertiesFile.inputStream().use {
            load(it)
        }
    }
}

val tavilyApiKey = localProperties.getProperty(
    "TAVILY_API_KEY",
    ""
)

val escapedTavilyApiKey = tavilyApiKey
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

val geminiApiKey = localProperties.getProperty(
    "GEMINI_API_KEY",
    ""
)

val geminiModel = localProperties.getProperty(
    "GEMINI_MODEL",
    "gemma-4-31b-it"
)

val geminiFallbackModel = localProperties.getProperty(
    "GEMINI_FALLBACK_MODEL",
    "gemini-3.5-flash-lite"
)

val geminiThinkingLevel = localProperties.getProperty(
    "GEMINI_THINKING_LEVEL",
    "high"
)

val geminiDailyCallCap = localProperties.getProperty(
    "GEMINI_DAILY_CALL_CAP",
    "100"
)

val escapedApiKey = geminiApiKey
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

android {
    namespace = "com.jarvis.mobile"
    compileSdk = 37

    sourceSets {
        getByName("main") {
            java.directories.addAll(listOf("src/main/java", "src/main/kotlin"))
        }
        getByName("androidTest") {
            // Room MigrationTestHelper reads exported schemas from instrumented-test assets.
            assets.srcDir("$projectDir/schemas")
        }
    }

    androidResources {
        noCompress += "gguf"
    }

    packaging {
        jniLibs {
            pickFirsts += listOf("**/libonnxruntime.so")
        }
    }

    defaultConfig {
        applicationId = "com.jarvis.mobile"
        testApplicationId = "com.jarvis.mobile.debug.test"
        minSdk = 26
        targetSdk = 37

        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner =
            "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }

        buildConfigField(
            "String",
            "TAVILY_API_KEY",
            "\"\""
        )

        buildConfigField(
            "String",
            "GEMINI_API_KEY",
            "\"\""
        )

        buildConfigField(
            "String",
            "GEMINI_MODEL",
            "\"$geminiModel\""
        )

        buildConfigField(
            "String",
            "GEMINI_FALLBACK_MODEL",
            "\"$geminiFallbackModel\""
        )

        buildConfigField(
            "String",
            "GEMINI_THINKING_LEVEL",
            "\"$geminiThinkingLevel\""
        )

        buildConfigField(
            "String",
            "GEMINI_LIVE_MODEL",
            "\"models/gemini-3.8-live-extended-thinking\""
        )

        buildConfigField(
            "int",
            "GEMINI_DAILY_CALL_CAP",
            geminiDailyCallCap
        )

        buildConfigField(
            "boolean",
            "ENABLE_LIVE_MODE",
            "false"
        )
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            // Development-only credential. Release builds intentionally use
            // the empty default above until a backend token exchange exists.
            buildConfigField(
                "String",
                "GEMINI_API_KEY",
                "\"$escapedApiKey\""
            )
            buildConfigField(
                "String",
                "TAVILY_API_KEY",
                "\"$escapedTavilyApiKey\""
            )
        }
        create("upgradeTest") {
            initWith(getByName("debug"))
            applicationIdSuffix = ""
            versionNameSuffix = "-upgrade"
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            buildConfigField(
                "String",
                "TAVILY_API_KEY",
                "\"\""
            )
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all {
            it.jvmArgs("-Dnet.bytebuddy.experimental=true")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation("com.llamatik:core:2.5.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    val composeBom =
        platform("androidx.compose:compose-bom:2024.12.01")

    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.appcompat:appcompat:1.7.0")

    // CameraX & ML Kit Face Detection for floating eKYC face verification popup
    val cameraxVersion = "1.4.1"
    implementation("androidx.camera:camera-core:$cameraxVersion")
    implementation("androidx.camera:camera-camera2:$cameraxVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraxVersion")
    implementation("androidx.camera:camera-view:$cameraxVersion")
    implementation("com.google.mlkit:face-detection:16.1.7")

    implementation(
        "androidx.lifecycle:lifecycle-runtime-ktx:2.8.7"
    )

    implementation(
        "androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7"
    )

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.runtime:runtime")

    debugImplementation("androidx.compose.ui:ui-tooling")

    val roomVersion = "2.8.5"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")
    implementation("net.zetetic:android-database-sqlcipher:4.5.4")
    implementation("androidx.sqlite:sqlite-ktx:2.4.0")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    androidTestImplementation("androidx.room:room-testing:$roomVersion")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("junit:junit:4.13.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.mockito:mockito-core:5.14.2")
    testImplementation("org.mockito.kotlin:mockito-kotlin:5.4.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
    testImplementation("androidx.test:core:1.5.0")

    implementation("androidx.graphics:graphics-path:1.0.1")
    implementation("androidx.media:media:1.7.0")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.19.2")
    implementation(files("libs/sherpa-onnx-static-link-onnxruntime-2.0.4.aar"))
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("com.github.jeziellago:compose-markdown:0.3.4")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("com.google.mlkit:text-recognition:16.0.0")
    implementation("androidx.health.connect:connect-client:1.1.0-alpha07")

    // Shizuku API
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
