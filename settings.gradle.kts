pluginManagement { repositories { mavenCentral(); gradlePluginPortal() } }
rootProject.name = "kld"
include("kld-core", "kld-cli", "kld-gradle-plugin", "kld-maven-plugin")
