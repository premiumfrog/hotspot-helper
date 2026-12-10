plugins {
    alias(libs.plugins.hotspothelper.android.library)
    alias(libs.plugins.hotspothelper.hilt)
}

android {
    namespace = "com.hotspothelper.blocking"
}

dependencies {
    api(projects.core.model)
    api(projects.core.shell)
    implementation(projects.parser)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.kotlinx.coroutines.test)
}
