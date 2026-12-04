plugins {
    kotlin("jvm") version "2.4.21" apply false
    kotlin("android") version "2.2.20" apply false
    kotlin("plugin.serialization") version "2.2.20" apply false
    id("com.android.application") version "8.7.3" apply false
}

allprojects {
    repositories {
        google()
        mavenCentral()
    }
}
