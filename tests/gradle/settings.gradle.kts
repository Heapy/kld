pluginManagement {
    repositories {
        maven { url = uri("../../build/staging") }
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        val kotlinVersion = providers.gradleProperty("kotlinVersion").getOrElse("2.5.0")
        kotlin("jvm") version kotlinVersion
        kotlin("multiplatform") version kotlinVersion
        id("io.heapy.kld") version "0.1.0"
    }
}
dependencyResolutionManagement { repositories { mavenCentral() } }
rootProject.name = "integration"
include("jvm", "kmp")
