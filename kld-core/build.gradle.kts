plugins { `java-library` }

// Compile replacement bodies against the oldest supported runtime, including its API surface.
val shims by sourceSets.creating
tasks.named<JavaCompile>(shims.compileJavaTaskName) { options.release.set(8) }
tasks.processResources {
    from(shims.output.classesDirs) {
        include("**/Shims.class")
        rename { "Shims.bin" }
    }
}
tasks.named<Jar>("sourcesJar") { from(shims.allSource) }

val testStdlib by configurations.creating { isTransitive = false }
dependencies { testStdlib("org.jetbrains.kotlin:kotlin-stdlib:2.5.0") }
tasks.test {
    inputs.files(testStdlib).withPathSensitivity(PathSensitivity.NONE)
    systemProperty("kld.stdlib", testStdlib.singleFile)
}
tasks.processResources {
    from(rootProject.file("LICENSE")) { into("io/heapy/kld"); rename { "apache.txt" } }
}
