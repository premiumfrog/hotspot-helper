plugins {
    alias(libs.plugins.hotspothelper.android.feature)
}

android {
    namespace = "com.hotspothelper.feature.sessions"
}

dependencies {
    // System file picker for export and hosts-file import.
    implementation(libs.androidx.activity.compose)
}
