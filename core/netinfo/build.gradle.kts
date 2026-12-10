plugins {
    alias(libs.plugins.hotspothelper.android.library)
    alias(libs.plugins.hotspothelper.hilt)
}

android {
    namespace = "com.hotspothelper.core.netinfo"
}

dependencies {
    api(projects.core.model)
    implementation(projects.core.shell)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.kotlinx.coroutines.test)
}
