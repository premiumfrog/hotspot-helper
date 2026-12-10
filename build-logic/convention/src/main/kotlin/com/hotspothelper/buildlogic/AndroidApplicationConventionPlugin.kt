package com.hotspothelper.buildlogic

import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

// Base setup for the :app module.
// Pins the target SDK and single ABI the capture binary is built for.
class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.application")
        pluginManager.apply("org.jetbrains.kotlin.android")
        extensions.configure<ApplicationExtension> {
            configureKotlinAndroid(this)
            defaultConfig {
                targetSdk = BuildLevels.TARGET_SDK
                ndk { abiFilters += "arm64-v8a" }
            }
        }
        configureQuality(runtimeConfiguration = "releaseRuntimeClasspath")
    }
}
