package io.heapy.kld;

import java.io.*;
import java.lang.classfile.*;
import java.util.*;
import java.nio.file.*;
import java.security.*;
import java.util.regex.Pattern;

/** Keep version gates and exact JVM signature exceptions separate from graph traversal. */
record Compatibility(String version, int major, int minor, int patch) {
    private static final Pattern STABLE = Pattern.compile("(1|2)\\.(\\d+)\\.(\\d+)(?:-release-\\d+)?");

    // The Central release 1.9.20 has an incorrect Implementation-Version. Do not infer identity from filenames.
    private static final String RELEASE_1_9_20 = "28a35bcdff46d864f80f346a617e486284b208d17378c41900dfb1de95a90e6c";

    static Compatibility identify(Path path, String version) throws IOException {
        if ("1.9.255-SNAPSHOT".equals(version)) {
            try (var in = new DigestInputStream(Files.newInputStream(path), MessageDigest.getInstance("SHA-256"))) {
                in.transferTo(OutputStream.nullOutputStream());
                if (HexFormat.of().formatHex(in.getMessageDigest().digest()).equals(RELEASE_1_9_20)) return of("1.9.20");
            } catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
        }
        return of(version);
    }

    static Compatibility of(String version) {
        var match = STABLE.matcher(Objects.toString(version, ""));
        if (match.matches()) {
            int major = Integer.parseInt(match.group(1)), minor = Integer.parseInt(match.group(2));
            if ((major == 1 && minor == 9) || (major == 2 && minor <= 5))
                return new Compatibility(version, major, minor, Integer.parseInt(match.group(3)));
        }
        throw new IllegalArgumentException("Unsupported kotlin-stdlib " + version + " (expected stable 1.9.x or 2.0.x–2.5.x)");
    }

    enum Rule { COPY, JVM_SHIM }

    private static final class Shims {
        static final ClassModel MODEL = read();

        private static ClassModel read() {
            try (var in = Compatibility.class.getResourceAsStream("Shims.bin")) {
                return ClassFile.of().parse(Objects.requireNonNull(in).readAllBytes());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    MethodModel shim(Stdlib.Method id) {
        return Shims.MODEL.methods().stream().filter(m -> m.methodName().equalsString(id.name())
                && m.methodType().equalsString(id.descriptor())).findFirst().orElseThrow();
    }

    // Only substitute descriptor-identical JDK calls with matching edge cases.
    Stdlib.Method target(Stdlib.Method id) {
        if (id.owner().equals("kotlin/jvm/internal/Intrinsics") && id.name().equals("compare")) {
            return switch (id.descriptor()) {
                case "(II)I" -> new Stdlib.Method("java/lang/Integer", "compare", id.descriptor());
                case "(JJ)I" -> new Stdlib.Method("java/lang/Long", "compare", id.descriptor());
                default -> id;
            };
        }
        return id;
    }

    Rule rule(Stdlib.Method id) {
        // Kotlin's platform selector also references Android and reflection. JVM 8+ has addSuppressed.
        if (id.owner().equals("kotlin/ExceptionsKt__ExceptionsKt") && id.name().equals("addSuppressed")
                && id.descriptor().equals("(Ljava/lang/Throwable;Ljava/lang/Throwable;)V"))
            return Rule.JVM_SHIM;
        // 1.9 constructs IntRange even on success. 2.x still constructs it on invalid input.
        if (id.owner().equals("kotlin/text/CharsKt__CharJVMKt") && id.name().equals("checkRadix")
                && id.descriptor().equals("(I)I")) return Rule.JVM_SHIM;
        return Rule.COPY;
    }
}
