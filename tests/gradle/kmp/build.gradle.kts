plugins {
    id("io.heapy.kld")
    kotlin("multiplatform")
    `maven-publish`
}
group = "fixture"
version = "1.0"
val bytecode = providers.gradleProperty("target").getOrElse("1.8")
kotlin {
    jvm {
        compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.fromTarget(bytecode))
    }
    js { nodejs() }
}
publishing { repositories { maven { name = "fixture"; url = uri("../build/repo") } } }

providers.gradleProperty("stdlibVersion").orNull?.let { selected ->
    configurations.matching { it.name == "jvmRuntimeClasspath" || it.name == "jvmCompileClasspath" }.configureEach {
        resolutionStrategy.force("org.jetbrains.kotlin:kotlin-stdlib:$selected")
    }
}
