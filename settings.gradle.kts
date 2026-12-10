pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // libsu is published only on JitPack; restrict JitPack to that group.
        maven("https://jitpack.io") {
            content { includeGroup("com.github.topjohnwu.libsu") }
        }
    }
}

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

rootProject.name = "HotspotHelper"

// Modules are added as each one lands; see the module list in README.md.
include(":core:model")
include(":parser")
include(":core:shell")
include(":core:netinfo")
include(":capture")
include(":blocking")
include(":data")
include(":service")
include(":feature:dashboard")
include(":feature:live")
include(":feature:sessions")
include(":feature:rules")
include(":feature:settings")
include(":app")
