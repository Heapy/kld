plugins { application }
dependencies { implementation(project(":kld-core")) }
application {
    mainClass = "io.heapy.kld.Main"
    applicationName = "kld"
}
tasks.jar { manifest.attributes("Main-Class" to application.mainClass.get()) }
val standaloneCli by tasks.registering(Jar::class) {
    archiveBaseName.set("kld")
    from(sourceSets.main.get().output)
    from(project(":kld-core").extensions.getByType<SourceSetContainer>()["main"].output)
    manifest.attributes("Main-Class" to application.mainClass.get())
}
tasks.assemble { dependsOn(standaloneCli) }
