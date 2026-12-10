plugins {
    alias(libs.plugins.hotspothelper.android.library)
    alias(libs.plugins.hotspothelper.hilt)
}

android {
    namespace = "com.hotspothelper.core.shell"
    buildFeatures {
        aidl = true
    }
}

dependencies {
    api(projects.core.model)
    implementation(libs.libsu.core)
    implementation(libs.libsu.service)
    implementation(libs.kotlinx.coroutines.android)
}
