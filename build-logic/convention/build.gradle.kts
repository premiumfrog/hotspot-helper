plugins {
    `kotlin-dsl`
}

group = "com.hotspothelper.buildlogic"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    compileOnly(libs.android.gradle.plugin)
    compileOnly(libs.kotlin.gradle.plugin)
    compileOnly(libs.compose.gradle.plugin)
    compileOnly(libs.ksp.gradle.plugin)
    compileOnly(libs.detekt.gradle.plugin)
    compileOnly(libs.ktlint.gradle.plugin)
}

gradlePlugin {
    plugins {
        register("androidApplication") {
            id = "hotspothelper.android.application"
            implementationClass = "com.hotspothelper.buildlogic.AndroidApplicationConventionPlugin"
        }
        register("androidLibrary") {
            id = "hotspothelper.android.library"
            implementationClass = "com.hotspothelper.buildlogic.AndroidLibraryConventionPlugin"
        }
        register("androidCompose") {
            id = "hotspothelper.android.compose"
            implementationClass = "com.hotspothelper.buildlogic.AndroidComposeConventionPlugin"
        }
        register("androidFeature") {
            id = "hotspothelper.android.feature"
            implementationClass = "com.hotspothelper.buildlogic.AndroidFeatureConventionPlugin"
        }
        register("hilt") {
            id = "hotspothelper.hilt"
            implementationClass = "com.hotspothelper.buildlogic.HiltConventionPlugin"
        }
        register("jvmLibrary") {
            id = "hotspothelper.jvm.library"
            implementationClass = "com.hotspothelper.buildlogic.JvmLibraryConventionPlugin"
        }
    }
}
