package com.hotspothelper.buildlogic

import com.android.build.gradle.LibraryExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

// Base setup for every Android library module.
// Keeps SDK levels, tests and quality gates identical across modules.
class AndroidLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.library")
        pluginManager.apply("org.jetbrains.kotlin.android")
        extensions.configure<LibraryExtension> {
            configureKotlinAndroid(this)
            testOptions.targetSdk = BuildLevels.TARGET_SDK
            lint.targetSdk = BuildLevels.TARGET_SDK
        }
        configureQuality(runtimeConfiguration = "releaseRuntimeClasspath")
    }
}
