package com.hotspothelper.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction

// Fails the build when a tracking, crash reporting or ads library is resolved.
// Enforces the plan's local-only promise in CI instead of by review alone.
@CacheableTask
abstract class VerifyLocalOnlyDependenciesTask : DefaultTask() {
    @get:Input
    abstract val modules: SetProperty<String>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val resolved = modules.get().sorted()
        val offenders = resolved.filter(::isBanned)
        if (offenders.isNotEmpty()) {
            throw GradleException(
                "Local-only violation: banned dependencies on the classpath:\n" +
                    offenders.joinToString("\n") { "  - $it" },
            )
        }
        report.get().asFile.apply {
            parentFile.mkdirs()
            writeText(resolved.joinToString(separator = "\n", postfix = "\n"))
        }
    }

    companion object {
        // Group or group:artifact prefixes that ship analytics, crash reporting or ads.
        val BANNED_PREFIXES = listOf(
            "com.google.firebase",
            "com.google.android.gms:play-services-ads",
            "com.google.android.gms:play-services-analytics",
            "com.google.android.gms:play-services-measurement",
            "com.google.android.datatransport",
            "com.google.ads",
            "com.crashlytics",
            "io.fabric",
            "io.sentry",
            "com.bugsnag",
            "com.instabug",
            "com.newrelic",
            "com.datadoghq",
            "com.microsoft.appcenter",
            "com.flurry",
            "com.mixpanel",
            "com.amplitude",
            "com.segment",
            "com.appsflyer",
            "com.adjust",
            "io.branch",
            "com.facebook.android",
            "com.applovin",
            "com.unity3d.ads",
            "com.ironsource",
            "com.onesignal",
            "com.yandex.android",
            "com.huawei.hms",
        )

        // A prefix with ':' matches group:artifact starts; a bare group matches it and its subgroups.
        fun isBanned(coordinate: String): Boolean {
            val group = coordinate.substringBefore(':')
            return BANNED_PREFIXES.any { prefix ->
                if (':' in prefix) coordinate.startsWith(prefix) else group == prefix || group.startsWith("$prefix.")
            }
        }
    }
}

// Walks a resolved graph and returns every external module as group:name.
internal fun collectModuleCoordinates(root: ResolvedComponentResult): Set<String> {
    val seen = HashSet<ResolvedComponentResult>()
    val out = sortedSetOf<String>()
    val queue = ArrayDeque<ResolvedComponentResult>().apply { add(root) }
    while (queue.isNotEmpty()) {
        val component = queue.removeFirst()
        if (!seen.add(component)) continue
        (component.id as? ModuleComponentIdentifier)?.let { out += "${it.group}:${it.module}" }
        component.dependencies
            .filterIsInstance<ResolvedDependencyResult>()
            .forEach { queue.add(it.selected) }
    }
    return out
}
