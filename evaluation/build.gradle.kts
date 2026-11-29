import java.time.Duration
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The evaluation benchmark. It runs on the laptop against a phone host and the online server.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

application {
    mainClass.set("io.github.serogee.hive.evaluation.MainKt")
    applicationName = "hive-evaluation"
}

dependencies {
    implementation(project(":shared:core"))
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)

    testImplementation(kotlin("test"))
    // The answer recording test runs the real server on a localhost port.
    testImplementation(project(":server"))
    testImplementation(project(":shared:host"))
    testImplementation(libs.ktor.server.cio)
}

tasks.test {
    useJUnitPlatform()
    // A test that waits for a network that never answers fails instead of blocking CI.
    timeout.set(Duration.ofMinutes(10))
}
