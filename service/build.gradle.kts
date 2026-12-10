plugins {
    alias(libs.plugins.hotspothelper.android.library)
    alias(libs.plugins.hotspothelper.hilt)
}

android {
    namespace = "com.hotspothelper.service"
}

dependencies {
    api(projects.core.model)
    implementation(projects.core.shell)
    implementation(projects.core.netinfo)
    implementation(projects.capture)
    implementation(projects.blocking)
    implementation(projects.parser)
    implementation(projects.data)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
}
