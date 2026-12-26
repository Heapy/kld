package io.heapy.kld

import java.io.OutputStream
import java.lang.classfile.ClassFile
import java.lang.classfile.MethodModel
import java.nio.file.Files
import java.nio.file.Path
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat
import java.util.regex.Pattern
import io.heapy.kld.Stdlib.Method

/** Keep version gates and exact signature exceptions independent of graph traversal. */
@JvmRecord
internal data class Compatibility(val version: String, val major: Int, val minor: Int, val patch: Int) {
    companion object {
        private val stable = Pattern.compile("""(1|2)\.(\d+)\.(\d+)(?:-release-\d+)?""")
        private const val RELEASE_1_9_20 = "28a35bcdff46d864f80f346a617e486284b208d17378c41900dfb1de95a90e6c"

        // Maven Central's 1.9.20 manifest reports a snapshot. A filename is insufficient evidence.
        @JvmStatic
        fun identify(path: Path, version: String?): Compatibility {
            if (version == "1.9.255-SNAPSHOT") {
                val digest = MessageDigest.getInstance("SHA-256")
                DigestInputStream(Files.newInputStream(path), digest).use { it.transferTo(OutputStream.nullOutputStream()) }
                if (HexFormat.of().formatHex(digest.digest()) == RELEASE_1_9_20) return of("1.9.20")
            }
            return of(version)
        }

        @JvmStatic
        fun of(version: String?): Compatibility {
            val match = stable.matcher(version ?: "")
            if (version != null && match.matches()) {
                val major = match.group(1).toInt()
                val minor = match.group(2).toInt()
                if ((major == 1 && minor == 9) || (major == 2 && minor <= 5)) {
                    return Compatibility(version, major, minor, match.group(3).toInt())
                }
            }
            throw IllegalArgumentException("Unsupported kotlin-stdlib $version (expected stable 1.9.x or 2.0.x–2.5.x)")
        }
    }

    private object Shims {
        val model = checkNotNull(Shims::class.java.getResourceAsStream("Shims.bin")).use {
            ClassFile.of().parse(it.readAllBytes())
        }
    }

    fun shim(id: Method): MethodModel = Shims.model.methods().first { id.matches(it) }

    fun target(id: Method): Method {
        if (id.owner != "kotlin/jvm/internal/Intrinsics" || id.name != "compare") return id
        return when (id.descriptor) {
            "(II)I" -> id.copy(owner = "java/lang/Integer")
            "(JJ)I" -> id.copy(owner = "java/lang/Long")
            else -> id
        }
    }

    sealed interface Rule {
        fun body(lib: Stdlib, id: Method): MethodModel

        object Copy : Rule {
            override fun body(lib: Stdlib, id: Method) = lib.body(id)
        }

        object JvmShim : Rule {
            override fun body(lib: Stdlib, id: Method) = lib.profile.shim(id)
        }
    }

    fun rule(id: Method): Rule = when {
        // Kotlin's platform selector also references Android and reflection.
        id.owner == "kotlin/ExceptionsKt__ExceptionsKt" && id.name == "addSuppressed" &&
            id.descriptor == "(Ljava/lang/Throwable;Ljava/lang/Throwable;)V" -> Rule.JvmShim
        // 1.9 creates IntRange on success too. 2.x still constructs it for invalid input.
        id.owner == "kotlin/text/CharsKt__CharJVMKt" && id.name == "checkRadix" &&
            id.descriptor == "(I)I" -> Rule.JvmShim
        else -> Rule.Copy
    }
}
