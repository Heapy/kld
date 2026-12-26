package io.heapy.kld

import java.io.File
import org.apache.maven.plugin.AbstractMojo
import org.apache.maven.plugin.MojoExecutionException

/** Link the package-phase JAR against Maven's resolved Kotlin runtime. */
class LinkMojo : AbstractMojo() {
    private lateinit var mode: String
    private lateinit var input: File
    private lateinit var output: File
    private var stdlib: File? = null
    private lateinit var runtimeClasspath: List<String>

    override fun execute() {
        try {
            val library = (stdlib ?: resolveStdlib()).toPath()
            if (Mode.parse(mode) === Mode.WARN) {
                Mode.WARN.check({
                    log.info("${Linker.analyze(input.toPath(), library).summary()} (audit only)")
                }, { log.warn(it) })
            } else {
                log.info(Linker.link(input.toPath(), library, output.toPath()).summary())
            }
        } catch (e: Exception) {
            throw MojoExecutionException("KLD: ${e.message}", e)
        }
    }

    private fun resolveStdlib(): File {
        val pattern = Regex("""kotlin-stdlib-\d+\.\d+\.\d+\.jar""")
        return runtimeClasspath.map(::File).singleOrNull { pattern.matches(it.name) }
            ?: throw IllegalArgumentException("Expected one kotlin-stdlib JAR. Set -Dkld.stdlib=PATH")
    }
}
