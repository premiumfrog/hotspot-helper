package com.hotspothelper.buildlogic

import com.android.build.api.dsl.CommonExtension
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

// Applies SDK levels, Java 17 and JUnit 5 to any Android module.
// Application and library conventions share this so tests and bytecode stay uniform.
// @param extension CommonExtension - the module's android {} block
internal fun Project.configureKotlinAndroid(extension: CommonExtension<*, *, *, *, *, *>) {
    extension.apply {
        compileSdk = BuildLevels.COMPILE_SDK
        defaultConfig {
            minSdk = BuildLevels.MIN_SDK
            testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
        compileOptions {
            sourceCompatibility = BuildLevels.JAVA
            targetCompatibility = BuildLevels.JAVA
        }
        testOptions {
            unitTests.all { test -> test.useJUnitPlatform() }
        }
        lint {
            abortOnError = true
            // The full lint run already covers the code; a second release-only pass adds time, not findings.
            checkReleaseBuilds = false
            disable += "GradleDependency"
            disable += "NewerVersionAvailable"
        }
    }
    configureKotlinJvmTarget()
    addJUnit5TestDependencies()
}

// Targets JVM 17 bytecode for every Kotlin compilation in the module.
internal fun Project.configureKotlinJvmTarget() {
    tasks.withType<KotlinJvmCompile>().configureEach {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            freeCompilerArgs.add("-Xjsr305=strict")
        }
    }
}

// Adds JUnit 5, coroutines-test and Turbine to unit tests.
internal fun Project.addJUnit5TestDependencies() {
    dependencies {
        add("testImplementation", platform(libs.lib("junit-bom")))
        add("testImplementation", libs.lib("junit-jupiter"))
        add("testImplementation", libs.lib("kotlinx-coroutines-test"))
        add("testImplementation", libs.lib("turbine"))
        add("testRuntimeOnly", libs.lib("junit-platform-launcher"))
    }
    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)
    }
}
