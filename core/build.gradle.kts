plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    `java-library`
}

group = "com.tablecompanion"
version = "0.1.0"

kotlin {
    jvmToolchain(21)
}

dependencies {
    val ktorVersion = "3.2.3"

    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")

    api("io.ktor:ktor-server-core:$ktorVersion")
    api("io.ktor:ktor-network-tls-certificates:$ktorVersion")
    api("io.ktor:ktor-server-websockets:$ktorVersion")
    api("io.ktor:ktor-server-content-negotiation:$ktorVersion")
    api("io.ktor:ktor-serialization-kotlinx-json:$ktorVersion")
    api("io.ktor:ktor-server-status-pages:$ktorVersion")
    api("io.ktor:ktor-server-call-logging:$ktorVersion")
    api("io.ktor:ktor-server-default-headers:$ktorVersion")
    api("io.ktor:ktor-server-body-limit:$ktorVersion")

    api("com.google.zxing:core:3.5.3")
}
