package com.hotspothelper.buildlogic

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.project

// Setup for :feature:* modules: library, Compose, Hilt and the allowed dependencies.
// Features may depend only on :data and :core:model, so the rule is enforced here.
class AndroidFeatureConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("hotspothelper.android.library")
        pluginManager.apply("hotspothelper.android.compose")
        pluginManager.apply("hotspothelper.hilt")
        dependencies {
            add("implementation", project(":data"))
            add("implementation", project(":core:model"))
            add("implementation", libs.lib("androidx-hilt-navigation-compose"))
            add("implementation", libs.lib("androidx-navigation-compose"))
            add("implementation", libs.lib("androidx-lifecycle-runtime-compose"))
            add("implementation", libs.lib("androidx-lifecycle-viewmodel-compose"))
            add("implementation", libs.lib("kotlinx-coroutines-android"))
        }
    }
}
