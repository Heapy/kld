plugins { `java-library` }
dependencies {
    implementation(project(":kld-core"))
    compileOnly("org.apache.maven:maven-plugin-api:3.9.9")
}
val pluginVersion = project.version.toString()
tasks.processResources {
    inputs.property("pluginVersion", pluginVersion)
    filesMatching("META-INF/maven/plugin.xml") { expand("version" to pluginVersion) }
}
