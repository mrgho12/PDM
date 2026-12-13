import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.redesocialfrontend"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.redesocialfrontend"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation("com.squareup.retrofit2:retrofit:3.0.0")
    implementation("com.squareup.retrofit2:converter-gson:3.0.0")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.6.1")
}

//mapeia 127.0.0.1 no emulador para o localhost do PC sempre que corremos a app
tasks.register("setupAdbReverse") {
    doLast {
        try {
            val sdkDir = System.getenv("ANDROID_HOME")
                ?: System.getenv("ANDROID_SDK_ROOT")
                ?: "${System.getProperty("user.home")}/Android/Sdk"
            val adbFile = File(sdkDir, "platform-tools/adb")
            val adb = if (adbFile.exists()) adbFile.absolutePath else "adb"
            listOf(3001, 3002, 3003, 3004).forEach { port ->
                ProcessBuilder(adb, "reverse", "tcp:$port", "tcp:$port").start().waitFor()
            }
        } catch (e: Exception) {
            println("Could not run adb reverse: ${e.message}")
        }
    }
}

tasks.configureEach {
    if (name.startsWith("assemble") || name.startsWith("install") || name.startsWith("package")) {
        dependsOn("setupAdbReverse")
    }
}