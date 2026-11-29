// The client of a server, on the protocol: the HTTP API and the pairing, the node WebSocket, the .joim / .joia readers. Plain Kotlin
// (OkHttp behind HttpTransport and FrameChannel), so its tests run on the JVM with a fake server and no network.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    api(project(":protocol"))
    api(libs.coroutines.core)
    implementation(libs.okhttp)
    testImplementation(kotlin("test"))
    testImplementation(libs.coroutines.test)
}

tasks.test {
    useJUnitPlatform()
    // IntegrationTests run against a real server only when JOI_TEST_SERVER is set
    environment("JOI_TEST_SERVER", System.getenv("JOI_TEST_SERVER") ?: "")
    environment("JOI_TEST_TOKEN", System.getenv("JOI_TEST_TOKEN") ?: "")
}
