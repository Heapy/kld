package io.heapy.kld;

import java.io.*;
import java.lang.classfile.*;
import java.lang.constant.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import java.util.zip.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static java.lang.classfile.ClassFile.*;
import static java.lang.constant.ConstantDescs.*;
import static org.junit.jupiter.api.Assertions.*;

class LinkerTest {
    private static final Path STDLIB = Path.of(System.getProperty("kld.stdlib"));
    @TempDir Path temp;

    private Path jar(String extra, byte[] body) throws IOException {
        var path = temp.resolve("input.jar");
        try (var out = new JarOutputStream(Files.newOutputStream(path))) {
            out.putNextEntry(new ZipEntry("probe/Math.class"));
            out.write(body);
            out.putNextEntry(new ZipEntry(extra));
            out.write("Hello".getBytes());
        }
        return path;
    }

    private byte[] example(String owner, String method) {
        return ClassFile.of().build(ClassDesc.of("probe.Math"), c -> {
            c.withFlags(ACC_PUBLIC).withVersion(52, 0);
            for (String name : List.of("one", "two")) {
                var type = MethodTypeDesc.of(CD_int, CD_int.arrayType());
                c.withMethodBody(name, type, ACC_PUBLIC | ACC_STATIC, b -> b.aload(0)
                        .invokestatic(ClassDesc.of(owner), method, type).ireturn());
            }
        });
    }

    @Test void linksOnceAndRunsWithoutStdlib() throws Exception {
        var in = jar("data.txt", example("kotlin.collections.ArraysKt", "sum"));
        var out = temp.resolve("out.jar");
        var report = Linker.analyze(in, STDLIB);
        assertFalse(Files.exists(out));
        assertEquals(2, report.calls().values().iterator().next());
        assertEquals(1, report.calls().size());
        assertEquals(report, Linker.link(in, STDLIB, out));
        Linker.verify(out);
        try (var loader = new URLClassLoader(new URL[]{out.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            assertThrows(ClassNotFoundException.class, () -> loader.loadClass("kotlin.jvm.internal.Intrinsics"));
            var cls = loader.loadClass("probe.Math");
            assertEquals(42, cls.getMethod("one", int[].class).invoke(null, new int[]{40, 2}));
            assertEquals(42, cls.getMethod("two", int[].class).invoke(null, new int[]{40, 2}));
            assertEquals("Hello", new String(loader.getResourceAsStream("data.txt").readAllBytes()));
        }
        byte[] first = Files.readAllBytes(out);
        Linker.link(in, STDLIB, out);
        assertArrayEquals(first, Files.readAllBytes(out));
    }

    @ParameterizedTest @ValueSource(strings = {"kotlin.Pair", "kotlin.jvm.functions.Function1", "kotlin.coroutines.Continuation",
            "kotlin.jvm.internal.DefaultConstructorMarker", "org.example.Absent", "kotlin.Unit"})
    void rejectsMissingTypesInDescriptors(String type) throws IOException {
        var bytes = ClassFile.of().build(ClassDesc.of("probe.Math"), c ->
                c.withField("field", ClassDesc.of(type).arrayType(), ACC_PUBLIC));
        var input = jar("data", bytes);
        var ex = assertThrows(IllegalArgumentException.class, () -> Linker.link(input, STDLIB, temp.resolve("out.jar")));
        assertTrue(ex.getMessage().contains(type.replace('.', '/')), ex::getMessage);
    }

    @Test void rejectsGenericTypeInSignatureOnly() throws IOException {
        var bytes = ClassFile.of().build(ClassDesc.of("probe.Math"), c -> c.withField("xs", CD_List,
                f -> f.with(java.lang.classfile.attribute.SignatureAttribute.of(
                        Signature.parseFrom("Ljava/util/List<Lkotlin/Unit;>;")))));
        var in = jar("data", bytes);
        assertThrows(IllegalArgumentException.class, () -> Linker.verify(in));
    }

    @ParameterizedTest @ValueSource(strings = {"module-info.class", "META-INF/versions/9/X.class", "META-INF/input.SF",
            "META-INF/X.RSA", "kotlin/Unit.class", "../escape", "/abs", "nested.jar", "META-INF/services/java.lang.Runnable"})
    void neverReplacesExistingOutputOnFailure(String name) throws IOException {
        var input = jar(name, example("kotlin.collections.ArraysKt", "sum"));
        var output = Files.writeString(temp.resolve("existing.jar"), "keep");
        assertThrows(IllegalArgumentException.class, () -> Linker.link(input, STDLIB, output));
        assertEquals("keep", Files.readString(output));
    }

    @Test void rejectsInPlaceAndMismatchedInputs() throws IOException {
        var input = jar("test", example("kotlin.collections.ArraysKt", "missing"));
        assertThrows(IllegalArgumentException.class, () -> Linker.link(input, STDLIB, input));
        assertThrows(IllegalArgumentException.class, () -> Linker.link(input, STDLIB, STDLIB));
        assertThrows(IllegalArgumentException.class, () -> Linker.analyze(input, input));
        assertThrows(IllegalArgumentException.class, () -> Linker.verify(input));
        var ex = assertThrows(IllegalArgumentException.class, () -> Linker.analyze(input, STDLIB));
        assertTrue(ex.getMessage().contains("missing"));
    }

    @ParameterizedTest @ValueSource(strings = {"1.8.22", "2.6.0", "2.5.0-Beta1", "3.0.0", "2.5", "dev"})
    void unsupportedProfiles(String version) {
        assertThrows(IllegalArgumentException.class, () -> Compatibility.of(version));
    }

    @Test void signaturesAreExact() {
        var p = Compatibility.of("1.9.24-release-822");
        assertEquals(24, p.patch());
        assertEquals(Compatibility.Rule.JVM_SHIM, p.rule(new Stdlib.Method("kotlin/text/CharsKt__CharJVMKt", "checkRadix", "(I)I")));
        assertEquals(Compatibility.Rule.COPY, p.rule(new Stdlib.Method("kotlin/text/CharsKt__CharJVMKt", "checkRadix", "(J)J")));
    }

    @Test void onlyDependencyFindingsCanBecomeWarnings() throws IOException {
        var warnings = new ArrayList<String>();
        Mode.Audit incompatible = () -> { throw new UnsupportedLink("test"); };
        Mode.WARN.check(incompatible, warnings::add);
        assertEquals(1, warnings.size());
        assertThrows(UnsupportedLink.class, () -> Mode.ERROR.check(incompatible, warnings::add));
        assertThrows(IOException.class, () -> Mode.WARN.check(() -> { throw new IOException(); }, warnings::add));
        assertThrows(IllegalArgumentException.class, () -> Mode.WARN.check(() -> Compatibility.of("9.0.0"), warnings::add));
    }

    @Test void compareMapsToJdkWithoutHelpers() throws Exception {
        var body = ClassFile.of().build(ClassDesc.of("probe.Math"), c -> {
            var type = MethodTypeDesc.of(CD_int, CD_int, CD_int);
            c.withMethodBody("cmp", type, ACC_PUBLIC | ACC_STATIC, b -> b.iload(0).iload(1)
                    .invokestatic(ClassDesc.of("kotlin.jvm.internal.Intrinsics"), "compare", type).ireturn());
        });
        var out = temp.resolve("compare.jar");
        assertEquals(0, Linker.link(jar("data", body), STDLIB, out).helpers());
        Linker.verify(out);
    }

    @Test void snapshotCannotClaimTheMislabelledReleaseByName() throws IOException {
        var impostor = Files.writeString(temp.resolve("kotlin-stdlib-1.9.20.jar"), "other content");
        assertThrows(IllegalArgumentException.class, () -> Compatibility.identify(impostor, "1.9.255-SNAPSHOT"));
    }
}
