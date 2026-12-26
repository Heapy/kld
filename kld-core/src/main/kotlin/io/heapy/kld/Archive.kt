package io.heapy.kld

import java.io.BufferedOutputStream
import java.lang.classfile.ClassFile
import java.lang.classfile.ClassModel
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.*
import java.time.LocalDateTime
import java.util.TreeMap
import java.util.jar.Attributes
import java.util.jar.JarFile
import java.util.regex.Pattern
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal class Archive private constructor() {
    val files = TreeMap<String, ByteArray>()
    val classes = TreeMap<String, ClassModel>()

    companion object {
        private val unsafe = Pattern.compile("""^/|\\|(?:^|/)\.\.(?:/|$)""")
        private val signature = Pattern.compile("""META-INF/(SIG-.*|.*\.(SF|RSA|DSA|EC))""", Pattern.CASE_INSENSITIVE)

        fun read(path: Path): Archive {
            val archive = Archive()
            JarFile(path.toFile(), false).use { jar ->
                require(jar.manifest?.mainAttributes?.containsKey(Attributes.Name.CLASS_PATH) != true) {
                    "Manifest Class-Path requires external dependencies"
                }
                val seen = HashSet<String>()
                val entries = jar.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val name = entry.name
                    require(!unsafe.matcher(name).find() && seen.add(name)) { "Invalid or duplicate JAR entry: $name" }
                    require(!signature.matcher(name).matches() && !name.startsWith("META-INF/versions/") &&
                        name != "module-info.class" && !name.startsWith("kotlin/") && !name.endsWith(".jar")) {
                        "Unsupported JAR entry: $name"
                    }
                    if (name.endsWith(".kotlin_module") || name.equals("META-INF/INDEX.LIST", ignoreCase = true)) continue
                    val data = jar.getInputStream(entry).use { it.readAllBytes() }
                    if (name.endsWith(".class")) {
                        val model = ClassFile.of().parse(data)
                        val id = model.thisClass().asInternalName()
                        require(name == "$id.class" && model.minorVersion() != 65535 && model.majorVersion() >= 52) {
                            "Invalid name, preview or pre-Java 8 class: $name"
                        }
                        archive.classes[id] = model
                    } else archive.files[name] = data
                }
            }
            require(archive.classes.isNotEmpty()) { "No classes in $path" }
            return archive
        }
    }

    fun attribution(version: String) {
        val notice = "Includes relocated, reduced Kotlin standard library $version methods, modified by KLD.\n" +
            "Copyright 2010-2024 JetBrains s.r.o. and Kotlin Programming Language contributors.\n" +
            "https://github.com/JetBrains/kotlin | Apache License 2.0 (KLD-LICENSE.txt)\n"
        val license = checkNotNull(Archive::class.java.getResourceAsStream("apache.txt")).use { it.readAllBytes() }
        require(files.putIfAbsent("META-INF/KLD-NOTICE.txt", notice.toByteArray(UTF_8)) == null &&
            files.putIfAbsent("META-INF/KLD-LICENSE.txt", license) == null) {
            "Conflicting KLD attribution. Use the original input JAR."
        }
    }

    fun write(path: Path) {
        val dir = Files.createDirectories(path.toAbsolutePath().parent)
        val temp = Files.createTempFile(dir, ".kld-", ".tmp")
        try {
            ZipOutputStream(BufferedOutputStream(Files.newOutputStream(temp))).use { out ->
                files[JarFile.MANIFEST_NAME]?.let { out.entry(JarFile.MANIFEST_NAME, it) }
                for ((name, data) in files) if (name != JarFile.MANIFEST_NAME) out.entry(name, data)
            }
            Files.move(temp, path, REPLACE_EXISTING, ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    private fun ZipOutputStream.entry(name: String, data: ByteArray) {
        val entry = ZipEntry(name)
        entry.timeLocal = LocalDateTime.of(2000, 1, 1, 0, 0)
        putNextEntry(entry)
        write(data)
        closeEntry()
    }
}
