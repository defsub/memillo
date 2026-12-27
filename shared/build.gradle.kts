import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.sqldelight)
}

// What every app shares. No java.* or platform APIs in commonMain; the native targets keep that
// honest. The JVM target runs the tests where there's no Android SDK; Android comes with its app.
kotlin {
    jvmToolchain(17)

    jvm()
    linuxX64 {
        // The tests use the system's SQLite, which is newer than the C library Kotlin links against.
        binaries.all { linkerOpts("-L/usr/lib/x86_64-linux-gnu", "-lsqlite3", "--allow-shlib-undefined") }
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
        appleMain.dependencies {
            implementation(libs.ktor.darwin)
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
