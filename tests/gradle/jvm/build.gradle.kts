plugins {
    kotlin("jvm")
    id("io.heapy.kld")
    `maven-publish`
}
group = "fixture"
version = "1.0"
val bytecode = providers.gradleProperty("target").getOrElse("1.8")
kotlin { compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.fromTarget(bytecode)) }
java { targetCompatibility = JavaVersion.toVersion(bytecode) }
publishing { repositories { maven { name = "fixture"; url = uri("../build/repo") } } }

providers.gradleProperty("stdlibVersion").orNull?.let { selected ->
    configurations.matching { it.name == "runtimeClasspath" || it.name == "compileClasspath" }.configureEach {
        resolutionStrategy.force("org.jetbrains.kotlin:kotlin-stdlib:$selected")
    }
}

val runtime = configurations.runtimeClasspath
tasks.register<Sync>("fixtureRuntime") {
    from(runtime)
    include("kotlin-stdlib-*.jar")
    into(layout.buildDirectory.dir("runtime"))
}
