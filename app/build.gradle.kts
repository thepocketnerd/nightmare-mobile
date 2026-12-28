plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.abrah.nightmare"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.aistudio.nightmarerin.kqzmxp"
        minSdk = 31
        targetSdk = 36
        versionCode = 809
        versionName = "1.6.489"
        buildConfigField("boolean", "PLAY", "false")
        buildConfigField("boolean", "TRANSFER_JOB", "true")
    }

    signingConfigs {
        create("debugConfig") {
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debugConfig")
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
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

    packaging {
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += "**/libstable_diffusion_core.so"
            keepDebugSymbols += listOf("**/libace_*.so", "**/libyue_*.so", "**/libflash_*.so")
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.09.00"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")

    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.29.0")
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.21.0")

    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.10.1")

    debugImplementation("androidx.compose.ui:ui-tooling")
}

// Refuse any APK or bundle with ONNX Runtime's own telemetry start-up component.
androidComponents.onVariants { v ->
    val cap = v.name.replaceFirstChar { it.uppercase() }
    val merged = v.artifacts.get(com.android.build.api.artifact.SingleArtifact.MERGED_MANIFEST)
    val check = tasks.register("refuseLibraryStartupIn$cap") {
        inputs.file(merged)
        doLast {
            val text = merged.get().asFile.readText()
            if ("ai.onnxruntime" in text || "onnxruntime_telemetry" in text) {
                throw GradleException("The merged manifest of ${v.name} holds a component of ONNX Runtime: its telemetry would start with the app. See Onnx.kt and the provider entry in AndroidManifest.xml.")
            }
        }
    }
    tasks.matching { it.name == "assemble$cap" || it.name == "bundle$cap" || it.name == "package$cap" }.configureEach { dependsOn(check) }
}
