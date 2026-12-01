plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.example.pocketscanner"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.pocketscanner"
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
    // One APK per ABI keeps OpenCV's native libraries from bloating every install.
    // (Play/AAB delivery splits automatically; this covers sideloaded APKs.)
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.exifinterface)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.opencv)
    implementation(libs.reorderable)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
}

// Privacy guard (design doc section 10): the merged manifest must never request INTERNET.
// Wired into `check` and into every assemble task so a regression fails the build.
val verifyNoInternetPermission = tasks.register("verifyNoInternetPermission") {
    group = "verification"
    description = "Fails if any merged manifest declares android.permission.INTERNET."
    val manifests = layout.buildDirectory.dir("intermediates")
    val moduleDir = layout.projectDirectory.asFile
    doLast {
        val offenders = manifests.get().asFile
            .walkTopDown()
            .filter { it.isFile && it.name == "AndroidManifest.xml" && it.path.contains("merged_manifest") }
            .filter { it.readText().contains("android.permission.INTERNET") }
            .toList()
        if (offenders.isNotEmpty()) {
            throw GradleException(
                "android.permission.INTERNET found in merged manifest(s): " +
                    offenders.joinToString { it.relativeTo(moduleDir).path }
            )
        }
    }
}

tasks.matching { it.name == "check" }.configureEach { dependsOn(verifyNoInternetPermission) }
androidComponents {
    onVariants { variant ->
        val cap = variant.name.replaceFirstChar { it.uppercase() }
        val processManifest = "process${cap}MainManifest"
        verifyNoInternetPermission.configure { mustRunAfter(processManifest) }
        tasks.matching { it.name == "assemble$cap" || it.name == "bundle$cap" }
            .configureEach { finalizedBy(verifyNoInternetPermission) }
    }
}
