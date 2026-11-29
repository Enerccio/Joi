// The protocol's types, generated from the JSON Schemas (src/main/kotlin/.../generated, written by KotlinGenerator in joi-protocol:
// mvn -o -Pkotlin process-test-classes -pl joi-protocol) and the hand-written JoiJson. Plain Kotlin: no Android in it.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(21)
    explicitApi()
}

dependencies {
    api(libs.serialization.json)
    testImplementation(kotlin("test"))
}

tasks.test { useJUnitPlatform() }
