package io.heapy.kld

import java.nio.file.*
import java.util.jar.JarFile
import org.gradle.testkit.runner.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import org.junit.jupiter.api.Assertions.*
import org.gradle.testkit.runner.TaskOutcome.*

class PluginTest {
    @TempDir lateinit var project: Path

    @BeforeEach fun settings() {
        write("settings.gradle", """
            pluginManagement { repositories { mavenCentral(); gradlePluginPortal() } }
            rootProject.name = 'probe'
            """.trimIndent() + "\n")
        write("gradle.properties", """
            kotlin.compiler.execution.strategy=in-process
            org.gradle.workers.max=2
            org.gradle.jvmargs=-Xmx1024m
            """.trimIndent() + "\n")
    }

    private fun write(name: String, content: String) {
        val path = project.resolve(name)
        Files.createDirectories(path.parent)
        Files.writeString(path, content)
    }

    private fun run(vararg args: String): GradleRunner =
        GradleRunner.create().withProjectDir(project.toFile()).withPluginClasspath().withArguments(*args)

    private fun jvm(source: String) {
        write("build.gradle", """
            plugins {
                id 'org.jetbrains.kotlin.jvm' version '2.5.0'
                id 'io.heapy.kld'
            }
            repositories { mavenCentral() }
            version = '0.1'
            """.trimIndent() + "\n")
        write("src/main/kotlin/Api.kt", source)
    }

    @Test fun linksDuringAssembleAndTracksChanges() {
        jvm("fun add(a: IntArray) = a.sum()")
        write("src/main/resources/hello.txt", "hello")
        val first = run("assemble", "--configuration-cache").build()
        assertEquals(SUCCESS, first.task(":kldLink")!!.outcome)
        val jar = project.resolve("build/libs/probe-standalone-0.1.jar")
        Linker.verify(jar)
        JarFile(jar.toFile()).use { archive ->
            assertNotNull(archive.getJarEntry("hello.txt"))
            assertNull(archive.getJarEntry("META-INF/probe.kotlin_module"))
        }
        val again = run("assemble", "--configuration-cache").build()
        assertEquals(UP_TO_DATE, again.task(":kldLink")!!.outcome)
        assertTrue(again.output.contains("Reusing configuration cache"))
        write("src/main/kotlin/Api.kt", "fun add(a: IntArray) = a.sum() + 1")
        assertEquals(SUCCESS, run("assemble", "--configuration-cache").build().task(":kldLink")!!.outcome)
    }

    @Test fun kotlinApiStopsPublication() {
        jvm("fun unsafe(x: Int): Pair<Int, Int> = Pair(x, x)")
        val failure = run("kldLink").buildAndFail()
        assertTrue(failure.output.contains("kotlin/Pair")) { failure.output }
        assertFalse(Files.exists(project.resolve("build/libs/probe-standalone-0.1.jar")))
    }

    @Test fun reportsSourceForUnsupportedCallback() {
        jvm("fun call(f: (Int) -> Int) = f(3)")
        val failure = run("kldLink").buildAndFail()
        assertTrue(failure.output.contains("Api.kt")) { failure.output }
        assertTrue(failure.output.contains("Function1"))
    }

    @Test fun rejectsJavaOnly() {
        write("build.gradle", "plugins { id 'java'; id 'io.heapy.kld' }")
        assertTrue(run("tasks").buildAndFail().output.contains("requires org.jetbrains.kotlin.jvm"))
    }

    @Test fun namedMultiplatformTarget() {
        write("build.gradle", """
            plugins {
                id 'org.jetbrains.kotlin.multiplatform' version '2.5.0'
                id 'io.heapy.kld'
            }
            repositories { mavenCentral() }
            version = '0.1'
            kotlin { jvm('server'); js { nodejs() } }
            """.trimIndent() + "\n")
        write("src/commonMain/kotlin/Common.kt", "fun common(a: IntArray) = a.sum()")
        write("src/serverMain/kotlin/Server.kt", "fun jvm(s: String) = s.length")
        run("kldLink").build()
        JarFile(project.resolve("build/libs/probe-standalone-0.1.jar").toFile()).use { out ->
            assertNotNull(out.getJarEntry("CommonKt.class"))
            assertNotNull(out.getJarEntry("ServerKt.class"))
        }
    }

    @Test fun warnAuditsWhilePublicationRemainsStrict() {
        jvm("fun add(a: IntArray) = a.sum()")
        Files.writeString(project.resolve("build.gradle"), """
            apply plugin: 'maven-publish'
            group = 'fixture'
            kld { mode.set("warn") }
            publishing { repositories { maven { name = 'test'; url = uri('repo') } } }
            """.trimIndent(), StandardOpenOption.APPEND)
        val clean = run("assemble", "--configuration-cache").build()
        assertTrue(clean.output.contains("audit only"))
        assertNull(clean.task(":kldLink"))
        val out = project.resolve("build/libs/probe-standalone-0.1.jar")
        assertFalse(Files.exists(out))
        run("kldLink").build()
        assertTrue(Files.exists(out))
        write("src/main/kotlin/Api.kt", "fun pair(x: Int) = Pair(x, x)")
        repeat(2) {
            val warn = run("assemble", "--configuration-cache").build()
            assertTrue(warn.output.contains("KLD warning:")) { warn.output }
            assertTrue(warn.output.contains("kotlin/Pair"))
            assertEquals(SUCCESS, warn.task(":kldCheck")!!.outcome)
            assertTrue(Files.exists(project.resolve("build/libs/probe-0.1.jar")))
        }
        run("kldCheck", "-Pkld.mode=error").buildAndFail()
        val publish = run("publishKldStandalonePublicationToTestRepository").buildAndFail()
        assertEquals(FAILED, publish.task(":kldLink")!!.outcome)
        assertFalse(Files.exists(project.resolve("repo/fixture/probe-standalone")))
    }

    @Test fun unknownModeIsAlwaysAnError() {
        jvm("fun id(x: Int) = x")
        assertTrue(run("kldCheck", "-Pkld.mode=ignore").buildAndFail().output.contains("Invalid KLD mode"))
    }
}
