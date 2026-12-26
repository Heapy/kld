import org.gradle.jvm.application.tasks.CreateStartScripts

plugins { distribution }
dependencies { implementation(project(":kld-core")) }

val entry = "io.heapy.kld.Main"
tasks.jar { manifest.attributes("Main-Class" to entry) }

val bootstrapInput by tasks.registering(Jar::class) {
    archiveClassifier.set("bootstrap")
    destinationDirectory.set(layout.buildDirectory.dir("bootstrap"))
    from(sourceSets.main.get().output)
    from(project(":kld-core").extensions.getByType<SourceSetContainer>()["main"].output)
    manifest.attributes("Main-Class" to entry)
}

val output = layout.buildDirectory.file("libs/kld-${project.version}.jar")
val runtime = sourceSets.main.get().runtimeClasspath
val stdlib = runtime.filter { it.name.matches(Regex("""kotlin-stdlib-[0-9.]+\.jar""")) }

// Use unlinked KLD on the build classpath to produce the distributable tool.
val standaloneCli by tasks.registering(JavaExec::class) {
    val input = bootstrapInput.flatMap { it.archiveFile }
    inputs.file(input)
    inputs.files(stdlib)
    outputs.file(output)
    classpath = runtime
    mainClass.set(entry)
    argumentProviders.add(CommandLineArgumentProvider {
        listOf("link", input.get().asFile.path, "--stdlib", stdlib.singleFile.path, "-o", output.get().asFile.path)
    })
}
val launcher = tasks.register<CreateStartScripts>("startScripts") {
    dependsOn(standaloneCli)
    mainClass.set(entry)
    applicationName = "kld"
    outputDir = layout.buildDirectory.dir("scripts").get().asFile
    classpath = files(output)
}
distributions.main {
    distributionBaseName = "kld"
    contents {
        from(launcher) { into("bin"); filePermissions { unix("755") } }
        from(standaloneCli) { into("lib") }
    }
}
tasks.assemble { dependsOn(standaloneCli) }
