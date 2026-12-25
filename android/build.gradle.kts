import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("android")
}

// The release key lives outside version control: keystore/release.jks with the matching
// keystore.properties. Without them, assembleRelease still runs and leaves the APK unsigned.
val releaseKeystore = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "com.tablecompanion.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.tablecompanion.android"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "0.1.9"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    signingConfigs {
        if (releaseKeystore.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(releaseKeystore.getProperty("storeFile"))
                storePassword = releaseKeystore.getProperty("storePassword")
                keyAlias = releaseKeystore.getProperty("keyAlias")
                keyPassword = releaseKeystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            if (releaseKeystore.isNotEmpty()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    // The one web UI and the three sample CSVs, straight out of the repository.
    // Both land at the root of the APK assets: index.html, css/, js/ and the CSVs.
    sourceSets["main"].assets.srcDir(rootProject.file("web"))
    sourceSets["main"].assets.srcDir(rootProject.file("data/sample"))

    packaging {
        // Each Netty jar carries its own copy of this file; any one of them will do.
        resources.pickFirsts += setOf(
            "META-INF/io.netty.versions.properties",
            "META-INF/services/**",
        )
        resources.excludes += setOf(
            "META-INF/AL2.0",
            "META-INF/LGPL2.1",
            "META-INF/INDEX.LIST",
            "META-INF/DEPENDENCIES",
            "META-INF/LICENSE*",
            "META-INF/NOTICE*",
        )
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

dependencies {
    implementation(project(":core"))
    // CIO has no TLS support in Ktor 3, so the tablet hosts on Netty like the desktop does.
    implementation("io.ktor:ktor-server-netty:3.6.3")
}
