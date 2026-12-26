@file:JvmName("Main")

package io.heapy.kld

import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess

private const val HELP = """KLD — Kotlin/JVM static linker
  kld link INPUT.jar --stdlib kotlin-stdlib.jar -o OUTPUT.jar
  kld analyze INPUT.jar --stdlib kotlin-stdlib.jar [--mode error|warn]
  kld verify OUTPUT.jar [--mode error|warn]
  kld --version"""

fun main(args: Array<String>) {
    try {
        when (args.firstOrNull()) {
            null, "--help" -> println(HELP)
            "--version" -> println("KLD ${Linker::class.java.`package`.implementationVersion}")
            else -> execute(args)
        }
    } catch (e: Exception) {
        System.err.println("kld: ${e.message}")
        exitProcess(1)
    }
}

private fun execute(args: Array<String>) {
    require(args.size >= 2 && args.size % 2 == 0) { HELP }
    val input = Path.of(args[1])
    val flags = HashMap<String, String>()
    var index = 2
    while (index < args.size) {
        require(flags.put(args[index], args[index + 1]) == null) { HELP }
        index += 2
    }
    val mode = Mode.parse(flags.remove("--mode") ?: "error")
    val stdlib = flags.remove("--stdlib")?.let { Path.of(it) }
    val output = flags.remove("-o")?.let { Path.of(it) }
    require(flags.isEmpty()) { HELP }
    when (args[0]) {
        "link" -> {
            require(stdlib != null && output != null) { HELP }
            require(mode === Mode.ERROR) { "link requires error mode. Use analyze --mode warn for an audit." }
            val report = Linker.link(input, stdlib, output)
            println("${report.summary()} -> $output (${Files.size(output)} bytes)")
        }
        "analyze" -> {
            require(stdlib != null && output == null) { HELP }
            mode.check({
                val report = Linker.analyze(input, stdlib)
                for ((signature, count) in report.calls) System.out.printf("%5d  %s%n", count, signature)
                println(report.summary())
            }, { System.err.println(it) })
        }
        "verify" -> {
            require(stdlib == null && output == null) { HELP }
            mode.check({
                Linker.verify(input)
                println("KLD verified $input")
            }, { System.err.println(it) })
        }
        else -> throw IllegalArgumentException(HELP)
    }
}
