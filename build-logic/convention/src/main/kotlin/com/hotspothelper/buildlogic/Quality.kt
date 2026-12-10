package com.hotspothelper.buildlogic

import io.gitlab.arturbosch.detekt.extensions.DetektExtension
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.register
import org.jlleitschuh.gradle.ktlint.KtlintExtension

// Applies ktlint, detekt and the local-only dependency guard.
// Every module runs the same checks so `./gradlew check` covers the whole tree.
// @param runtimeConfiguration String - configuration whose resolved modules are audited
internal fun Project.configureQuality(runtimeConfiguration: String) {
    pluginManager.apply("org.jlleitschuh.gradle.ktlint")
    extensions.configure<KtlintExtension> {
        version.set(libs.versionOf("ktlint"))
        filter {
            exclude { element -> element.file.path.contains("${java.io.File.separator}build${java.io.File.separator}") }
        }
    }

    pluginManager.apply("io.gitlab.arturbosch.detekt")
    extensions.configure<DetektExtension> {
        buildUponDefaultConfig = true
        parallel = true
        config.setFrom(rootProject.layout.projectDirectory.file("config/detekt/detekt.yml"))
    }
    // detekt 1.23 embeds its own Kotlin compiler; keep it off the project's Kotlin version.
    val detektKotlin = libs.versionOf("detektKotlin")
    configurations.matching { it.name == "detekt" }.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == "org.jetbrains.kotlin") useVersion(detektKotlin)
        }
    }

    val guard = tasks.register<VerifyLocalOnlyDependenciesTask>("verifyLocalOnlyDependencies") {
        group = "verification"
        description = "Fails if an analytics, crash reporting or ads library is on the runtime classpath."
        val root = configurations.named(runtimeConfiguration).flatMap { it.incoming.resolutionResult.rootComponent }
        modules.set(root.map(::collectModuleCoordinates))
        report.set(layout.buildDirectory.file("reports/local-only/$runtimeConfiguration.txt"))
    }
    tasks.named("check") { dependsOn(guard) }
}
