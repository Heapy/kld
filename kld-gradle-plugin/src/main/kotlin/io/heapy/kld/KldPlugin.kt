package io.heapy.kld

import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.tasks.bundling.Jar

/** Integrate through Gradle runtime configurations without loading Kotlin compiler APIs. */
class KldPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val extension = project.extensions.create("kld", KldExtension::class.java)
        extension.mode.convention("error")
        project.afterEvaluate { p ->
            val mode = p.providers.gradleProperty("kld.mode").getOrElse(extension.mode.get())
            val targets = when {
                p.pluginManager.hasPlugin("org.jetbrains.kotlin.multiplatform") -> jvmTargets(p)
                p.pluginManager.hasPlugin("org.jetbrains.kotlin.jvm") -> listOf("")
                else -> throw GradleException("io.heapy.kld requires org.jetbrains.kotlin.jvm or org.jetbrains.kotlin.multiplatform")
            }
            if (targets.isEmpty()) throw GradleException("KLD needs a Kotlin Multiplatform jvm() target")
            for (target in targets) register(p, target, targets.size > 1, mode)
        }
    }

    private fun jvmTargets(p: Project): List<String> = p.configurations.names.mapNotNull { name ->
        if (!name.endsWith("RuntimeClasspath")) return@mapNotNull null
        val target = name.removeSuffix("RuntimeClasspath")
        if ("${target}Jar" !in p.tasks.names) return@mapNotNull null
        val attrs = p.configurations.getByName(name).attributes
        target.takeIf {
            attrs.keySet().any { key ->
                key.name == "org.jetbrains.kotlin.platform.type" && attrs.getAttribute(key).toString() == "jvm"
            }
        }
    }

    private fun register(p: Project, target: String, multiple: Boolean, policy: String) {
        val mode = Mode.parse(policy)
        val suffix = if (multiple) target.replaceFirstChar { it.uppercase() } else ""
        val artifactId = p.name + (if (multiple) "-$target" else "") + "-standalone"
        val jar = p.tasks.named(if (target.isEmpty()) "jar" else "${target}Jar", Jar::class.java)
        val runtime = p.configurations.getByName(if (target.isEmpty()) "runtimeClasspath" else "${target}RuntimeClasspath")
        val libraries = runtime.incoming.artifactView { view ->
            view.componentFilter {
                it is ModuleComponentIdentifier && it.group == "org.jetbrains.kotlin" && it.module == "kotlin-stdlib"
            }
        }.files
        val output = p.layout.buildDirectory.file("libs/$artifactId-${p.version}.jar")
        val input = jar.flatMap { it.archiveFile }
        val stdlib = libraries.elements.map { files ->
            files.singleOrNull()?.asFile ?: throw GradleException("Expected one kotlin-stdlib on the JVM runtime classpath, found $files")
        }
        val audit = p.tasks.register("kldCheck$suffix", KldCheck::class.java) {
            it.group = "verification"
            it.description = "Check standalone compatibility without writing a JAR"
            it.inputJar.set(input)
            it.stdlib.fileProvider(stdlib)
            it.mode.set(policy)
        }
        val link = p.tasks.register("kldLink$suffix", KldLink::class.java) {
            it.group = "build"
            it.description = "Link a verified standalone JVM artifact for $artifactId"
            it.inputJar.convention(input)
            it.stdlib.fileProvider(stdlib)
            it.outputJar.convention(output)
        }
        p.tasks.named("assemble").configure { it.dependsOn(if (mode === Mode.WARN) audit else link) }
        p.pluginManager.withPlugin("maven-publish") {
            val publishing = p.extensions.getByType(PublishingExtension::class.java)
            publishing.publications.create("kldStandalone$suffix", MavenPublication::class.java) { pub ->
                pub.artifactId = artifactId
                pub.artifact(link.flatMap { it.outputJar }) { it.builtBy(link) }
            }
        }
    }
}
