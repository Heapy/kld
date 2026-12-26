plugins { `java-library` }
dependencies {
    implementation(project(":kld-core"))
    compileOnly("org.apache.maven:maven-plugin-api:3.9.9")
}
tasks.processResources { filesMatching("META-INF/maven/plugin.xml") { expand("version" to project.version) } }
