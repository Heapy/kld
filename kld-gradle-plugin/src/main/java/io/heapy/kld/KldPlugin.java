package io.heapy.kld;

import org.gradle.api.*;
import org.gradle.api.artifacts.component.ModuleComponentIdentifier;
import org.gradle.api.publish.PublishingExtension;
import org.gradle.api.publish.maven.MavenPublication;
import org.gradle.api.tasks.bundling.Jar;


/** Integrates via Gradle's JVM runtime configurations without loading Kotlin compiler APIs. */
public final class KldPlugin implements Plugin<Project> {
    @Override public void apply(Project project) {
        var extension = project.getExtensions().create("kld", KldExtension.class);
        extension.getMode().convention("error");
        project.afterEvaluate(p -> {
            var mode = Mode.parse(p.getProviders().gradleProperty("kld.mode").getOrElse(extension.getMode().get()));
            boolean kmp = p.getPluginManager().hasPlugin("org.jetbrains.kotlin.multiplatform");
            if (!kmp && !p.getPluginManager().hasPlugin("org.jetbrains.kotlin.jvm"))
                throw new GradleException("io.heapy.kld requires org.jetbrains.kotlin.jvm or org.jetbrains.kotlin.multiplatform");
            if (!kmp) register(p, "", false, mode);
            else {
                // Both JVM and custom-named JVM targets expose a JAR and runtime classpath.
                var targets = p.getConfigurations().getNames().stream()
                        .filter(n -> n.endsWith("RuntimeClasspath"))
                        .map(n -> n.substring(0, n.length() - "RuntimeClasspath".length()))
                        .filter(n -> p.getTasks().getNames().contains(n + "Jar"))
                        .filter(n -> {
                            var attrs = p.getConfigurations().getByName(n + "RuntimeClasspath").getAttributes();
                            return attrs.keySet().stream().anyMatch(a -> a.getName().equals("org.jetbrains.kotlin.platform.type")
                                    && "jvm".equals(String.valueOf(attrs.getAttribute(a))));
                        }).toList();
                if (targets.isEmpty()) throw new GradleException("KLD needs a Kotlin Multiplatform jvm() target");
                for (String name : targets) register(p, name, targets.size() > 1, mode);
            }
        });
    }

    private void register(Project p, String target, boolean multiple, Mode mode) {
        String suffix = multiple ? Character.toUpperCase(target.charAt(0)) + target.substring(1) : "";
        String artifactId = p.getName() + (multiple ? "-" + target : "") + "-standalone";
        var jar = p.getTasks().named(target + (target.isEmpty() ? "jar" : "Jar"), Jar.class);
        var runtime = p.getConfigurations().getByName(target.isEmpty() ? "runtimeClasspath" : target + "RuntimeClasspath");
        var libraries = runtime.getIncoming().artifactView(view -> view.componentFilter(component ->
                component instanceof ModuleComponentIdentifier m && "org.jetbrains.kotlin".equals(m.getGroup())
                        && "kotlin-stdlib".equals(m.getModule()))).getFiles();
        var output = p.getLayout().getBuildDirectory().file("libs/" + artifactId + "-" + p.getVersion() + ".jar");
        var input = jar.flatMap(Jar::getArchiveFile);
        var stdlib = libraries.getElements().map(files -> {
            if (files.size() != 1) throw new GradleException("Expected one kotlin-stdlib on the JVM runtime classpath, found " + files);
            return files.iterator().next().getAsFile();
        });
        var audit = p.getTasks().register("kldCheck" + suffix, KldCheck.class, t -> {
            t.setGroup("verification");
            t.setDescription("Check standalone compatibility without writing a JAR");
            t.getInputJar().set(input);
            t.getStdlib().fileProvider(stdlib);
            t.getMode().set(mode);
        });
        var link = p.getTasks().register("kldLink" + suffix, KldLink.class, t -> {
            t.setGroup("build");
            t.setDescription("Link a verified standalone JVM artifact for " + artifactId);
            t.getInputJar().convention(input);
            t.getStdlib().fileProvider(stdlib);
            t.getOutputJar().convention(output);
        });
        p.getTasks().named("assemble").configure(task -> task.dependsOn(mode == Mode.WARN ? audit : link));
        p.getPluginManager().withPlugin("maven-publish", _ -> {
            var publishing = p.getExtensions().getByType(PublishingExtension.class);
            publishing.getPublications().create("kldStandalone" + suffix, MavenPublication.class, pub -> {
                pub.setArtifactId(artifactId);
                pub.artifact(link.flatMap(KldLink::getOutputJar), artifact -> artifact.builtBy(link));
            });
        });
    }
}
