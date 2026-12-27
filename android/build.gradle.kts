import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    jvmToolchain(17)
}

// The release key, described in a file that's never committed: see README.md.
val signing = providers.fileContents(rootProject.layout.projectDirectory.file("key.properties"))
    .asText.orNull?.let { Properties().apply { load(it.reader()) } }

android {
    namespace = "app.memillo.android"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.memillo.android"
        minSdk = 28
        targetSdk = 36
        versionCode = providers.gradleProperty("memillo.versionCode").get().toInt()
        versionName = providers.gradleProperty("memillo.versionName").get()
    }

    signingConfigs {
        if (signing != null) {
            create("release") {
                storeFile = rootProject.file(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            resValue("string", "package_name", "app.memillo.android.debug")
        }
        release {
            resValue("string", "package_name", "app.memillo.android")
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.process)
    // The last release there will be.
    implementation(libs.icons)
    implementation(libs.core.ktx)
    implementation(libs.glance)
    implementation(libs.glance.material3)
    implementation(libs.work)
    implementation(libs.reorderable)
}
