import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins { `java-library` }

// Compile replacement bodies against the oldest supported runtime, including its API surface.
val shims by sourceSets.creating
tasks.named<JavaCompile>(shims.compileJavaTaskName) {
    options.release.set(8)
    targetCompatibility = "1.8"
}
tasks.named<KotlinJvmCompile>("compileShimsKotlin") {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_1_8)
        freeCompilerArgs.addAll("-Xjdk-release=8", "-Xno-param-assertions")
    }
}
tasks.processResources {
    from(rootProject.file("LICENSE")) { into("io/heapy/kld"); rename { "apache.txt" } }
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
