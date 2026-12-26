package io.heapy.kld

import java.io.Closeable
import java.lang.classfile.ClassFile
import java.lang.classfile.ClassModel
import java.lang.classfile.MethodModel
import java.nio.file.Path
import java.util.jar.JarFile

/** Resolves JVM facade inheritance from exactly one supplied binary, loading classes on demand. */
internal class Stdlib(path: Path) : Closeable {
    @JvmRecord
    data class Method(val owner: String, val name: String, val descriptor: String) {
        override fun toString() = "$owner.$name$descriptor"
        fun matches(method: MethodModel) =
            method.methodName().equalsString(name) && method.methodType().equalsString(descriptor)
    }

    private val jar = JarFile(path.toFile(), false)
    private val classes = HashMap<String, ClassModel>()
    private val resolved = HashMap<Method, Method>()
    val profile: Compatibility

    init {
        try {
            val manifest = jar.manifest
            require(manifest != null && jar.getEntry("kotlin/jvm/internal/Intrinsics.class") != null) {
                "Expected a JVM kotlin-stdlib JAR: $path"
            }
            profile = Compatibility.identify(path, manifest.mainAttributes.getValue("Implementation-Version"))
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    fun resolve(request: Method): Method = resolved.getOrPut(request) {
        var owner = request.owner
        val visited = HashSet<String>()
        while (owner.startsWith("kotlin/") && visited.add(owner)) {
            val model = load(owner)
            if (model.methods().any { request.matches(it) }) return@getOrPut request.copy(owner = owner)
            owner = model.superclass().orElseThrow().asInternalName()
        }
        throw IllegalArgumentException("Missing in stdlib ${profile.version}: $request")
    }

    fun body(id: Method): MethodModel {
        val model = load(id.owner)
        val method = model.methods().first { id.matches(it) }
        require(method.flags().flagsMask() and ClassFile.ACC_STATIC != 0 && method.code().isPresent) {
            "Expected concrete static method: $id"
        }
        if (model.methods().any { it.methodName().equalsString("<clinit>") }) {
            throw UnsupportedLink("Requires class initialization: $id")
        }
        return method
    }

    private fun load(name: String): ClassModel = classes.getOrPut(name) {
        val entry = requireNotNull(jar.getJarEntry("$name.class")) { "Missing class in kotlin-stdlib: $name" }
        jar.getInputStream(entry).use { ClassFile.of().parse(it.readAllBytes()) }
    }

    override fun close() = jar.close()
}
