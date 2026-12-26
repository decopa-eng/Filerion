import org.jetbrains.kotlin.gradle.dsl.JvmTarget

buildscript {
    repositories { google(); mavenCentral() }
    dependencies {
        classpath("com.android.tools.build:gradle:9.3.1")
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.20")
        classpath("org.jetbrains.kotlin:compose-compiler-gradle-plugin:2.4.20")
    }
}
apply(plugin = "com.android.application")
apply(plugin = "org.jetbrains.kotlin.plugin.compose")

configure<com.android.build.api.dsl.ApplicationExtension> {
    namespace = "research.filerion.spike"
    compileSdk { version = release(37) { minorApiLevel = 0 } }
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "research.filerion.spike"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "0.0.1-research"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    lint { abortOnError = true; checkReleaseBuilds = true }
}
extensions.configure<org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension>("kotlin") {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}
dependencies {
    add("implementation", platform("androidx.compose:compose-bom:2026.09.00"))
    add("implementation", "androidx.activity:activity:1.7.0") // already resolved in RUN-016; research pin only
    add("implementation", "androidx.compose.ui:ui")
    add("implementation", "androidx.compose.foundation:foundation")
}
tasks.register("reportProbeVersions") {
    doLast {
        val artifacts = buildscript.configurations.getByName("classpath").resolvedConfiguration.resolvedArtifacts
        for (a in artifacts.filter { it.moduleVersion.id.group == "org.jetbrains.kotlin" && it.name in setOf("kotlin-gradle-plugin", "compose-compiler-gradle-plugin") || it.moduleVersion.id.group == "com.android.tools.build" && it.name == "gradle" }) {
            println("SPIKE_PLUGIN " + a.moduleVersion.id)
        }
        val buildGraph = buildscript.configurations.getByName("classpath").incoming.resolutionResult
        for (c in buildGraph.allComponents.sortedBy { it.id.displayName }) println("SPIKE_BUILD_COMPONENT " + c.id.displayName)
        for (edge in buildGraph.allDependencies) {
            if (edge is org.gradle.api.artifacts.result.ResolvedDependencyResult) println("SPIKE_BUILD_EDGE " + edge.from.id.displayName + " -> " + edge.selected.id.displayName)
            else if (edge is org.gradle.api.artifacts.result.UnresolvedDependencyResult) throw GradleException("Unresolved build dependency: " + edge.requested.displayName)
        }
        val runtime = configurations.getByName("releaseRuntimeClasspath").incoming.resolutionResult.allComponents
        for (c in runtime.sortedBy { it.id.displayName }) println("SPIKE_RUNTIME " + c.id.displayName)
    }
}
