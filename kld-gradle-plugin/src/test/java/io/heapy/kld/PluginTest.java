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

    @Test void warnAuditsWhilePublicationRemainsStrict() throws Exception {
        jvm("fun add(a: IntArray) = a.sum()");
        Files.writeString(project.resolve("build.gradle"), """
            apply plugin: 'maven-publish'
            group = 'fixture'
            kld { mode.set("warn") }
            publishing { repositories { maven { name = 'test'; url = uri('repo') } } }
            """, StandardOpenOption.APPEND);
        var clean = run("assemble", "--configuration-cache").build();
        assertTrue(clean.getOutput().contains("audit only"));
        assertNull(clean.task(":kldLink"));
        var out = project.resolve("build/libs/probe-standalone-0.1.jar");
        assertFalse(Files.exists(out));
        run("kldLink").build();
        assertTrue(Files.exists(out));
        write("src/main/kotlin/Api.kt", "fun pair(x: Int) = Pair(x, x)");
        for (int i = 0; i < 2; i++) {
            var warn = run("assemble", "--configuration-cache").build();
            assertTrue(warn.getOutput().contains("KLD warning:"), warn::getOutput);
            assertTrue(warn.getOutput().contains("kotlin/Pair"));
            assertEquals(SUCCESS, warn.task(":kldCheck").getOutcome());
            assertTrue(Files.exists(project.resolve("build/libs/probe-0.1.jar")));
        }
        run("kldCheck", "-Pkld.mode=error").buildAndFail();
        var publish = run("publishKldStandalonePublicationToTestRepository").buildAndFail();
        assertEquals(FAILED, publish.task(":kldLink").getOutcome());
        assertFalse(Files.exists(project.resolve("repo/fixture/probe-standalone")));
    }

    @Test void unknownModeIsAlwaysAnError() throws IOException {
        jvm("fun id(x: Int) = x");
        assertTrue(run("kldCheck", "-Pkld.mode=ignore").buildAndFail().getOutput().contains("Invalid KLD mode"));
    }
}
