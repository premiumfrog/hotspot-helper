plugins {
    alias(libs.plugins.hotspothelper.android.library)
    alias(libs.plugins.hotspothelper.hilt)
}

android {
    namespace = "com.hotspothelper.capture"
}

dependencies {
    api(projects.core.model)
    api(projects.parser)
    implementation(projects.core.shell)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.kotlinx.coroutines.test)
}
