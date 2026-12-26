package io.heapy.kld;

import java.io.*;
import java.lang.classfile.*;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.jar.JarFile;
import java.util.jar.Attributes;
import java.util.zip.*;

final class Archive {
    final NavigableMap<String, byte[]> files = new TreeMap<>();
    final NavigableMap<String, ClassModel> classes = new TreeMap<>();

    static Archive read(Path path) throws IOException {
        var archive = new Archive();
        try (var jar = new JarFile(path.toFile(), false)) {
            var manifest = jar.getManifest();
            if (manifest != null && manifest.getMainAttributes().containsKey(Attributes.Name.CLASS_PATH))
                throw new IllegalArgumentException("Manifest Class-Path requires external dependencies");
            Set<String> seen = new HashSet<>();
            for (var entry : Collections.list(jar.entries())) {
                String name = entry.getName();
                if (entry.isDirectory()) continue;
                if (name.startsWith("/") || name.contains("\\") || Arrays.asList(name.split("/")).contains("..")
                        || !seen.add(name)) throw new IllegalArgumentException("Invalid or duplicate JAR entry: " + name);
                String upper = name.toUpperCase(Locale.ROOT);
                if (upper.matches("META-INF/(SIG-.*|.*\\.(SF|RSA|DSA|EC))") || name.startsWith("META-INF/versions/")
                        || name.equals("module-info.class") || name.startsWith("kotlin/") || name.endsWith(".jar"))
                    throw new IllegalArgumentException("Unsupported JAR entry: " + name);
                if (name.endsWith(".kotlin_module") || upper.equals("META-INF/INDEX.LIST")) continue;
                try (var in = jar.getInputStream(entry)) {
                    byte[] data = in.readAllBytes();
                    if (name.endsWith(".class")) {
                        var model = ClassFile.of().parse(data);
                        var id = model.thisClass().asInternalName();
                        if (!name.equals(id + ".class") || model.minorVersion() == 65535 || model.majorVersion() < 52)
                            throw new IllegalArgumentException("Invalid name, preview or pre-Java 8 class: " + name);
                        archive.classes.put(id, model);
                    } else archive.files.put(name, data);
                }
            }
        }
        if (archive.classes.isEmpty()) throw new IllegalArgumentException("No classes in " + path);
        return archive;
    }

    void attribution(String version) throws IOException {
        String notice = "Includes relocated, reduced Kotlin standard library " + version +
                " methods, modified by KLD.\nCopyright 2010-2024 JetBrains s.r.o. and Kotlin Programming Language contributors.\n" +
                "https://github.com/JetBrains/kotlin | Apache License 2.0 (KLD-LICENSE.txt)\n";
        try (var in = Archive.class.getResourceAsStream("apache.txt")) {
            if (files.putIfAbsent("META-INF/KLD-NOTICE.txt", notice.getBytes(java.nio.charset.StandardCharsets.UTF_8)) != null
                    || files.putIfAbsent("META-INF/KLD-LICENSE.txt", Objects.requireNonNull(in).readAllBytes()) != null)
                throw new IllegalArgumentException("Conflicting KLD attribution. Use the original input JAR.");
        }
    }

    void write(Path file) throws IOException {
        var dir = file.toAbsolutePath().getParent();
        Files.createDirectories(dir);
        var temp = Files.createTempFile(dir, ".kld-", ".tmp");
        try {
            try (var out = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(temp)))) {
                if (files.containsKey(JarFile.MANIFEST_NAME))
                    entry(out, JarFile.MANIFEST_NAME, files.get(JarFile.MANIFEST_NAME));
                for (var item : files.entrySet())
                    if (!item.getKey().equals(JarFile.MANIFEST_NAME)) entry(out, item.getKey(), item.getValue());
            }
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally { Files.deleteIfExists(temp); }
    }

    private static void entry(ZipOutputStream out, String name, byte[] bytes) throws IOException {
        var e = new ZipEntry(name);
        e.setTimeLocal(LocalDateTime.of(2000, 1, 1, 0, 0));
        out.putNextEntry(e);
        out.write(bytes);
        out.closeEntry();
    }
}
