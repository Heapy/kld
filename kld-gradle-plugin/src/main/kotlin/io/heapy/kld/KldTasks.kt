package io.heapy.kld

import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.*
import org.gradle.work.DisableCachingByDefault

interface KldExtension {
    val mode: Property<String>
}

@DisableCachingByDefault(because = "Base task declares only inputs")
abstract class KldInputs : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val inputJar: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val stdlib: RegularFileProperty
}

@CacheableTask
abstract class KldLink : KldInputs() {
    @get:OutputFile
    abstract val outputJar: RegularFileProperty

    @get:Input
    val linkerJdk: String get() = Runtime.version().toString()

    @TaskAction
    fun link() {
        val report = Linker.link(
            inputJar.get().asFile.toPath(), stdlib.get().asFile.toPath(), outputJar.get().asFile.toPath()
        )
        logger.lifecycle(report.summary())
    }
}

@DisableCachingByDefault(because = "An audit has no output files")
abstract class KldCheck : KldInputs() {
    @get:Input
    abstract val mode: Property<String>

    @TaskAction
    fun audit() {
        Mode.parse(mode.get()).check({
            val report = Linker.analyze(inputJar.get().asFile.toPath(), stdlib.get().asFile.toPath())
            logger.lifecycle("${report.summary()} (audit only)")
        }, { logger.warn(it) })
    }
}
