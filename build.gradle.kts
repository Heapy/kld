import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.publish.PublishingExtension

plugins {
    base
    kotlin("jvm") version "2.5.0" apply false
}

subprojects {
    apply(plugin = "java-library")
    apply(plugin = "maven-publish")
    apply(plugin = "org.jetbrains.kotlin.jvm")
    repositories { mavenCentral() }
    extensions.configure<JavaPluginExtension> {
        toolchain.languageVersion.set(JavaLanguageVersion.of(25))
        withSourcesJar()
        withJavadocJar()
    }
    // Gradle 9.4.1 compiles consumer build scripts with Kotlin 2.3.
    tasks.withType<KotlinJvmCompile>().configureEach {
        compilerOptions {
            languageVersion.set(KotlinVersion.KOTLIN_2_3)
            apiVersion.set(KotlinVersion.KOTLIN_2_3)
        }
    }
    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.release.set(25)
    }
    tasks.named<Jar>("javadocJar") {
        from(rootProject.file("docs"))
    }
    tasks.withType<Jar>().configureEach {
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
        manifest.attributes("Implementation-Version" to project.version)
        from(rootProject.file("LICENSE")) { into("META-INF") }
    }
    dependencies {
        "testImplementation"(platform("org.junit:junit-bom:5.13.4"))
        "testImplementation"("org.junit.jupiter:junit-jupiter")
        "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
    }
    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        maxHeapSize = "512m"
        testLogging { events("failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    }
    extensions.configure<PublishingExtension> {
        repositories {
            maven { name = "staging"; url = rootProject.layout.buildDirectory.dir("staging").get().asFile.toURI() }
        }
        if (project.name != "kld-gradle-plugin") publications.create<MavenPublication>("maven") {
            from(components["java"])
            if (project.name == "kld-maven-plugin") pom.packaging = "maven-plugin"
        }
        publications.withType<MavenPublication>().configureEach {
            pom {
                name.set(project.name)
                description.set("KLD static linker for standalone Kotlin/JVM libraries")
                url.set("https://heapy.github.io/kld/")
                licenses { license { name.set("Apache License, Version 2.0"); url.set("https://www.apache.org/licenses/LICENSE-2.0") } }
                developers { developer { id.set("heapy"); name.set("Heapy") } }
                scm { url.set("https://github.com/Heapy/kld"); connection.set("scm:git:https://github.com/Heapy/kld.git") }
            }
        }
    }
}
