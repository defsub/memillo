import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.sqldelight)
}

// What every app shares. No java.* or platform APIs in commonMain; the native targets keep that
// honest. The JVM target is only for the tests, which it runs also where there's no Android SDK.
kotlin {
    jvmToolchain(17)

    jvm()
    android {
        namespace = "app.memillo.shared"
        compileSdk {
            version = release(37) { minorApiLevel = 2 }
        }
        minSdk = 28
    }
    linuxX64 {
        // The tests use the system's SQLite, which is newer than the C library Kotlin links against.
        binaries.all { linkerOpts("-L/usr/lib/x86_64-linux-gnu", "-lsqlite3", "--allow-shlib-undefined") }
        // The core for the C++ app: only what's in linux/core/memillo.h is to be seen from outside.
        val exports = rootProject.file("linux/core/memillo.map")
        binaries.sharedLib {
            baseName = "memillo"
            linkerOpts("--version-script=$exports", "-soname=libmemillo.so")
            linkTaskProvider.configure { inputs.file(exports) }
        }
    }
    listOf(macosArm64(), iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "MemilloCore"
            isStatic = true
        }
        target.binaries.all { linkerOpts("-lsqlite3") }
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.coroutines.core)
            implementation(libs.ktor.core)
            implementation(libs.serialization.json)
        }
        androidMain.dependencies {
            implementation(libs.core.ktx)
            implementation(libs.ktor.okhttp)
            implementation(libs.sqldelight.android)
        }
        appleMain.dependencies {
            implementation(libs.ktor.darwin)
            implementation(libs.sqldelight.native)
        }
        linuxMain.dependencies {
            implementation(libs.sqldelight.native)
        }
        commonTest.dependencies {
            implementation(libs.coroutines.test)
            implementation(libs.kotlin.test)
            implementation(libs.ktor.mock)
        }
        nativeTest.dependencies {
            implementation(libs.sqldelight.native)
        }
        linuxTest.dependencies {
            implementation(libs.ktor.cio)
        }
        jvmTest.dependencies {
            implementation(libs.ktor.okhttp)
            implementation(libs.sqldelight.jvm)
        }
    }
}

sqldelight {
    databases {
        create("MemilloDb") {
            packageName = "app.memillo.shared.db"
        }
    }
}

// The tests read testdata/, and with MEMILLO_URL (see tools/test-core.sh) use a real server.
val testEnvironment = mapOf(
    "MEMILLO_TESTDATA" to rootProject.file("testdata").path,
    "MEMILLO_URL" to providers.environmentVariable("MEMILLO_URL").getOrElse(""),
)
tasks.withType<Test>().configureEach {
    testEnvironment.forEach { (name, value) -> environment(name, value) }
    inputs.dir(rootProject.file("testdata"))
    testLogging { showStandardStreams = true }
}
tasks.withType<KotlinNativeTest>().configureEach {
    // The simulator hands its programs only what has this prefix, without it.
    val prefix = if (this is KotlinNativeSimulatorTest) "SIMCTL_CHILD_" else ""
    testEnvironment.forEach { (name, value) -> environment(prefix + name, value) }
    inputs.dir(rootProject.file("testdata"))
    testLogging { showStandardStreams = true }
}

// With a real server, each run is another test: never take the last one's result.
if (System.getenv("MEMILLO_URL") != null) {
    tasks.withType<AbstractTestTask>().configureEach { outputs.upToDateWhen { false } }
}
