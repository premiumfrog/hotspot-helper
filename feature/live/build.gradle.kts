plugins {
    alias(libs.plugins.hotspothelper.android.feature)
}

android {
    namespace = "com.hotspothelper.feature.live"
}

dependencies {
    implementation(libs.androidx.paging.compose)
}

// Compose UI tests run on the JVM through Robolectric, so CI needs no emulator.
android.testOptions.unitTests.isIncludeAndroidResources = true

dependencies {
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.junit4)
    testRuntimeOnly(libs.junit.vintage.engine)
}
