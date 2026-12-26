import org.jetbrains.kotlin.gradle.dsl.JvmTarget

buildscript {
    repositories { google(); mavenCentral() }
    dependencies {
        // Exact previously exercised build-tool constraints; development baseline only.
        constraints {
            add("classpath", "com.google.guava:guava:33.7.2-jre") { version { strictly("33.7.2-jre") } }
            add("classpath", "org.apache.commons:commons-lang3:3.18.0") { version { strictly("3.18.0") } }
            add("classpath", "org.bitbucket.b_c:jose4j:0.9.6") { version { strictly("0.9.6") } }
            add("classpath", "org.bouncycastle:bcpkix-jdk18on:1.85") { version { strictly("1.85") } }
            add("classpath", "org.bouncycastle:bcprov-jdk18on:1.85") { version { strictly("1.85") } }
            add("classpath", "org.bouncycastle:bcutil-jdk18on:1.85") { version { strictly("1.85") } }
            add("classpath", "org.jdom:jdom2:2.0.6.1") { version { strictly("2.0.6.1") } }
        }
        classpath("com.android.tools.build:gradle:9.3.1")
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.20")
    }
}
apply(plugin = "com.android.application")
configurations.configureEach {
    if (name == "androidLintTool") {
        resolutionStrategy.force("com.google.guava:guava:33.7.2-jre")
        resolutionStrategy.force("org.apache.commons:commons-lang3:3.18.0")
        resolutionStrategy.force("org.bouncycastle:bcpkix-jdk18on:1.85")
        resolutionStrategy.force("org.bouncycastle:bcprov-jdk18on:1.85")
        resolutionStrategy.force("org.bouncycastle:bcutil-jdk18on:1.85")
        resolutionStrategy.force("org.apache.httpcomponents:httpclient:4.5.14")
    }
}
configure<com.android.build.api.dsl.ApplicationExtension> {
    namespace = "com.decopa.filerion"
    compileSdk { version = release(37) { minorApiLevel = 0 } }
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "com.decopa.filerion"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0-dev"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint { abortOnError = true }
}
extensions.configure<org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension>("kotlin") {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}
dependencies {
    add("testImplementation", "junit:junit:4.13.2")
}
