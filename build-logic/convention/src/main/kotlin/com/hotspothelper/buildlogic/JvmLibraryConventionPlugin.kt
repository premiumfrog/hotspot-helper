package com.hotspothelper.buildlogic

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.kotlin.dsl.configure

// Setup for pure Kotlin modules (:core:model, :parser).
// They compile and test on the plain JVM with no Android SDK.
class JvmLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.jvm")
        extensions.configure<JavaPluginExtension> {
            sourceCompatibility = BuildLevels.JAVA
            targetCompatibility = BuildLevels.JAVA
        }
        configureKotlinJvmTarget()
        addJUnit5TestDependencies()
        configureQuality(runtimeConfiguration = "runtimeClasspath")
    }
}
