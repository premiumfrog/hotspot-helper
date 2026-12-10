import com.android.build.api.variant.BuildConfigField
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import java.security.MessageDigest

plugins {
    alias(libs.plugins.hotspothelper.android.application)
    alias(libs.plugins.hotspothelper.android.compose)
    alias(libs.plugins.hotspothelper.hilt)
    // Records the README screenshots: ./gradlew :app:recordRoborazziDebug
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "com.hotspothelper"

    defaultConfig {
        applicationId = "com.hotspothelper"
        versionCode = 1
        versionName = "1.0.0"
    }

    buildFeatures {
        buildConfig = true
    }

    // tcpdump is executed from nativeLibraryDir, so it must be extracted on install, not left inside the APK.
    packaging {
        jniLibs.useLegacyPackaging = true
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    // Compose UI and screenshot tests run on the JVM through Robolectric.
    testOptions.unitTests.isIncludeAndroidResources = true
}

// SHA-256 of the bundled tcpdump, checked at runtime before it runs as root.
// Empty when the binary has not been built; the build still succeeds and Setup reports it missing.
val tcpdumpSha256: Provider<String> = providers
    .fileContents(layout.projectDirectory.file("src/main/jniLibs/arm64-v8a/libtcpdump.so"))
    .asBytes
    .map { bytes -> MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } }
    .orElse("")

androidComponents {
    // App unit tests are UI and screenshot tests; running them twice adds time and no coverage.
    beforeVariants(selector().withBuildType("release")) { variant ->
        variant.enableUnitTest = false
    }
    onVariants { variant ->
        variant.buildConfigFields?.put(
            "TCPDUMP_SHA256",
            tcpdumpSha256.map { BuildConfigField("String", "\"$it\"", "SHA-256 of libtcpdump.so, empty when absent") },
        )
    }
}

// Full stack traces in the CI log; Robolectric failures are otherwise one opaque line.
tasks.withType<Test>().configureEach {
    testLogging {
        events("failed")
        exceptionFormat = TestExceptionFormat.FULL
    }
}

dependencies {
    implementation(projects.core.model)
    implementation(projects.core.shell)
    implementation(projects.core.netinfo)
    implementation(projects.capture)
    implementation(projects.blocking)
    implementation(projects.data)
    implementation(projects.service)
    implementation(projects.feature.dashboard)
    implementation(projects.feature.live)
    implementation(projects.feature.sessions)
    implementation(projects.feature.rules)
    implementation(projects.feature.settings)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.paging.compose)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(libs.junit4)
    testRuntimeOnly(libs.junit.vintage.engine)
}
