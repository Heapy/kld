plugins { `java-gradle-plugin` }
dependencies { implementation(project(":kld-core")) }
gradlePlugin {
    plugins {
        create("kld") {
            id = "io.heapy.kld"
            implementationClass = "io.heapy.kld.KldPlugin"
            displayName = "KLD"
            description = "Link standalone JVM JARs from Kotlin and Kotlin Multiplatform projects"
        }
    }
}
