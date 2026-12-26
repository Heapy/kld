package io.heapy.kld;

import java.io.IOException;
import java.nio.file.*;
import java.util.jar.JarFile;
import org.gradle.testkit.runner.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;
import static org.gradle.testkit.runner.TaskOutcome.*;

class PluginTest {
    @TempDir Path project;

    @BeforeEach void settings() throws IOException {
        write("settings.gradle", """
            pluginManagement { repositories { mavenCentral(); gradlePluginPortal() } }
            rootProject.name = 'probe'
            """);
        write("gradle.properties", """
            kotlin.compiler.execution.strategy=in-process
            org.gradle.workers.max=2
            org.gradle.jvmargs=-Xmx1024m
            """);
    }

    private void write(String name, String content) throws IOException {
        Path path = project.resolve(name);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content);
    }

    private GradleRunner run(String... args) {
        return GradleRunner.create().withProjectDir(project.toFile()).withPluginClasspath().withArguments(args);
    }

    private void jvm(String source) throws IOException {
        write("build.gradle", """
            plugins {
                id 'org.jetbrains.kotlin.jvm' version '2.5.0'
                id 'io.heapy.kld'
            }
            repositories { mavenCentral() }
            version = '0.1'
            """);
        write("src/main/kotlin/Api.kt", source);
    }

    @Test void linksDuringAssembleAndTracksChanges() throws Exception {
        jvm("fun add(a: IntArray) = a.sum()");
        write("src/main/resources/hello.txt", "hello");
        var first = run("assemble", "--configuration-cache").build();
        assertEquals(SUCCESS, first.task(":kldLink").getOutcome());
        var jar = project.resolve("build/libs/probe-standalone-0.1.jar");
        Linker.verify(jar);
        try (var archive = new JarFile(jar.toFile())) {
            assertNotNull(archive.getJarEntry("hello.txt"));
            assertNull(archive.getJarEntry("META-INF/probe.kotlin_module"));
        }
        var again = run("assemble", "--configuration-cache").build();
        assertEquals(UP_TO_DATE, again.task(":kldLink").getOutcome());
        assertTrue(again.getOutput().contains("Reusing configuration cache"));
        write("src/main/kotlin/Api.kt", "fun add(a: IntArray) = a.sum() + 1");
        assertEquals(SUCCESS, run("assemble", "--configuration-cache").build().task(":kldLink").getOutcome());
    }

    @Test void kotlinApiStopsPublication() throws IOException {
        jvm("fun unsafe(x: Int): Pair<Int, Int> = Pair(x, x)");
        var failure = run("kldLink").buildAndFail();
        assertTrue(failure.getOutput().contains("kotlin/Pair"), failure::getOutput);
        assertFalse(Files.exists(project.resolve("build/libs/probe-standalone-0.1.jar")));
    }

    @Test void reportsSourceForUnsupportedCallback() throws IOException {
        jvm("fun call(f: (Int) -> Int) = f(3)");
        var failure = run("kldLink").buildAndFail();
        assertTrue(failure.getOutput().contains("Api.kt"), failure::getOutput);
        assertTrue(failure.getOutput().contains("Function1"));
    }

    @Test void rejectsJavaOnly() throws IOException {
        write("build.gradle", "plugins { id 'java'; id 'io.heapy.kld' }");
        assertTrue(run("tasks").buildAndFail().getOutput().contains("requires org.jetbrains.kotlin.jvm"));
    }

    @Test void namedMultiplatformTarget() throws Exception {
        write("build.gradle", """
            plugins {
                id 'org.jetbrains.kotlin.multiplatform' version '2.5.0'
                id 'io.heapy.kld'
            }
            repositories { mavenCentral() }
            version = '0.1'
            kotlin { jvm('server'); js { nodejs() } }
            """);
        write("src/commonMain/kotlin/Common.kt", "fun common(a: IntArray) = a.sum()");
        write("src/serverMain/kotlin/Server.kt", "fun jvm(s: String) = s.length");
        run("kldLink").build();
        try (var out = new JarFile(project.resolve("build/libs/probe-standalone-0.1.jar").toFile())) {
            assertNotNull(out.getJarEntry("CommonKt.class"));
            assertNotNull(out.getJarEntry("ServerKt.class"));
        }
    }
}
