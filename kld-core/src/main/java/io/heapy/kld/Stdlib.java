package io.heapy.kld;

import java.io.*;
import java.lang.classfile.*;
import java.nio.file.Path;
import java.util.*;
import java.util.jar.JarFile;

/** Resolves the JVM facade hierarchy against exactly one supplied binary. */
final class Stdlib implements Closeable {
    record Method(String owner, String name, String descriptor) {
        @Override public String toString() { return owner + "." + name + descriptor; }
    }

    private final JarFile jar;
    private final Map<String, ClassModel> classes = new HashMap<>();
    private final Map<Method, Method> resolved = new HashMap<>();
    final Compatibility profile;

    Stdlib(Path path) throws IOException {
        jar = new JarFile(path.toFile(), false);
        try {
            var manifest = jar.getManifest();
            if (manifest == null || jar.getEntry("kotlin/jvm/internal/Intrinsics.class") == null)
                throw new IllegalArgumentException("Expected a JVM kotlin-stdlib JAR: " + path);
            profile = Compatibility.identify(path, manifest.getMainAttributes().getValue("Implementation-Version"));
        } catch (RuntimeException | IOException e) {
            jar.close();
            throw e;
        }
    }

    Method resolve(Method request) {
        return resolved.computeIfAbsent(request, key -> {
            String owner = key.owner();
            Set<String> visited = new HashSet<>();
            while (owner.startsWith("kotlin/") && visited.add(owner)) {
                var id = new Method(owner, key.name(), key.descriptor());
                var model = load(owner);
                if (find(model, id).isPresent()) return id;
                owner = model.superclass().orElseThrow().asInternalName();
            }
            throw new IllegalArgumentException("Missing in stdlib " + profile.version() + ": " + request);
        });
    }

    private static Optional<MethodModel> find(ClassModel model, Method id) {
        return model.methods().stream().filter(m -> m.methodName().equalsString(id.name())
                && m.methodType().equalsString(id.descriptor())).findFirst();
    }

    MethodModel body(Method id) {
        var model = load(id.owner());
        var method = find(model, id).orElseThrow();
        if ((method.flags().flagsMask() & ClassFile.ACC_STATIC) == 0 || method.code().isEmpty())
            throw new IllegalArgumentException("Expected concrete static method: " + id);
        if (model.methods().stream().anyMatch(m -> m.methodName().equalsString("<clinit>")))
            throw new UnsupportedLink("Requires class initialization: " + id);
        return method;
    }

    private ClassModel load(String name) {
        return classes.computeIfAbsent(name, n -> {
            var entry = jar.getJarEntry(n + ".class");
            if (entry == null) throw new IllegalArgumentException("Missing class in kotlin-stdlib: " + n);
            try (var in = jar.getInputStream(entry)) {
                return ClassFile.of().parse(in.readAllBytes());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    public void close() throws IOException { jar.close(); }
}
