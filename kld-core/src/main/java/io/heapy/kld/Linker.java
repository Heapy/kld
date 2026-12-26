package io.heapy.kld;

import java.io.*;
import java.lang.classfile.*;
import java.lang.classfile.attribute.*;
import java.lang.classfile.instruction.*;
import java.lang.constant.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

import static java.lang.classfile.ClassFile.*;
import static io.heapy.kld.Stdlib.Method;

/** Stateless entry point. No application or stdlib classes are executed during linking. */
public final class Linker {
    private Linker() {}

    /** Counts of original classes, copied methods, generated classes and direct Kotlin call sites. */
    public record Report(String version, int inputs, int methods, int helpers, Map<String, Integer> calls) {
        /** A human-readable build log line. */
        public String summary() {
            return "KLD verified " + inputs + " input classes, " + methods + " linked methods in " + helpers
                    + " helper classes (kotlin-stdlib " + version + ")";
        }
    }

    /** Runs the same transformation and verification as link without writing any files. */
    public static Report analyze(Path input, Path stdlib) throws IOException {
        return run(input, stdlib, null);
    }

    /** Link to a distinct path. The destination is replaced only after verification succeeds. */
    public static Report link(Path input, Path stdlib, Path output) throws IOException {
        Objects.requireNonNull(output);
        if (Files.exists(output) && (Files.isSameFile(input, output) || Files.isSameFile(stdlib, output)))
            throw new IllegalArgumentException("Output must differ from input and stdlib");
        return run(input, stdlib, output);
    }

    private static Report run(Path input, Path stdlib, Path output) throws IOException {
        var archive = Archive.read(input);
        try (var lib = new Stdlib(stdlib)) {
            var session = new Session(archive, lib);
            var report = session.link();
            if (report.methods() > 0) archive.attribution(report.version());
            if (output != null) archive.write(output);
            return report;
        }
    }

    /** Checks an existing JAR without a Kotlin class path. */
    public static void verify(Path input) throws IOException {
        var jar = Archive.read(input);
        Verification.check(jar.classes, jar.files);
    }

    private static final class Session {
        private static final String MARKER = "Lkotlin/jvm/internal/DefaultConstructorMarker;";
        private static final String INTRINSICS = "kotlin/jvm/internal/Intrinsics";
        private final Stdlib lib;
        private final Archive archive;
        private final String prefix;
        private final ClassFile cf;
        private final Map<String, Integer> calls = new TreeMap<>();
        private final Map<Method, MethodModel> selected = new LinkedHashMap<>();
        private final Map<Method, String> chains = new LinkedHashMap<>();
        private final Deque<Method> pending = new ArrayDeque<>();
        private boolean marker;

        Session(Archive archive, Stdlib lib) {
            this.archive = archive;
            this.lib = lib;
            prefix = "kld/internal/h" + fingerprint(archive, lib.profile.version()) + "/";
            cf = Verification.context(archive.classes);
        }

        Report link() {
            for (var item : archive.classes.entrySet()) {
                var cls = item.getValue();
                String file = cls.findAttribute(Attributes.sourceFile()).map(s -> s.sourceFile().stringValue()).orElse(item.getKey());
                var bytes = cf.transformClass(cls, (builder, element) -> {
                    if (element instanceof MethodModel m) {
                        String origin = item.getKey() + "." + m.methodName().stringValue() + " (" + file + ")";
                        var code = rewrite(origin, true);
                        if (isMarkerConstructor(m.methodName().stringValue(), m.methodType().stringValue())
                                && (m.flags().flagsMask() & ACC_SYNTHETIC) != 0) {
                            builder.withMethod("<init>", remap(m.methodType().stringValue()), m.flags().flagsMask(),
                                    mb -> mb.transformCode(m.code().orElseThrow(), code));
                        } else {
                            builder.transformMethod(m, (mb, me) -> {
                                if (me instanceof CodeModel body) mb.transformCode(body, code);
                                else if (me instanceof RuntimeInvisibleParameterAnnotationsAttribute a)
                                    mb.with(RuntimeInvisibleParameterAnnotationsAttribute.of(a.parameterAnnotations()
                                            .stream().map(Session::keep).toList()));
                                else annotations(mb, me);
                            });
                        }
                    } else if (element instanceof FieldModel f) {
                        builder.transformField(f, Session::annotations);
                    } else annotations(builder, element);
                });
                archive.files.put(item.getKey() + ".class", bytes);
            }
            // Discover a fixed point before emitting a helper: a later request can revisit an earlier owner.
            while (!pending.isEmpty()) {
                var id = pending.remove();
                try {
                    var model = lib.profile.rule(id) == Compatibility.Rule.COPY ? lib.body(id) : lib.profile.shim(id);
                    selected.put(id, model);
                    for (var e : model.code().orElseThrow())
                        if (e instanceof InvokeInstruction i && kotlin(i)) require(i, chains.get(id), false);
                } catch (UnsupportedLink ex) {
                    throw new UnsupportedLink(chains.get(id) + ": " + ex.getMessage(), ex);
                }
            }
            var byOwner = new TreeMap<String, List<Method>>();
            for (var id : chains.keySet()) byOwner.computeIfAbsent(id.owner(), _ -> new ArrayList<>()).add(id);
            if (marker) emit("Marker", _ -> {});
            byOwner.forEach((owner, ids) -> emit(owner, b -> {
                for (var id : ids) {
                    var type = MethodTypeDesc.ofDescriptor(id.descriptor());
                    b.withMethod(id.name(), type, ACC_PUBLIC | ACC_STATIC,
                            mb -> mb.transformCode(selected.get(id).code().orElseThrow(), rewrite(id.toString(), false)));
                }
            }));
            var classes = new TreeMap<String, ClassModel>();
            archive.files.forEach((path, data) -> {
                if (path.endsWith(".class")) classes.put(path.substring(0, path.length()-6), cf.parse(data));
            });
            Verification.check(classes, archive.files);
            return new Report(lib.profile.version(), archive.classes.size(), chains.size(),
                    classes.size() - archive.classes.size(), Collections.unmodifiableMap(calls));
        }

        private void emit(String owner, java.util.function.Consumer<ClassBuilder> body) {
            var data = cf.build(helper(owner), b -> {
                b.withVersion(52, 0).withFlags(ACC_PUBLIC | ACC_FINAL | ACC_SUPER | ACC_SYNTHETIC);
                body.accept(b);
            });
            if (archive.files.putIfAbsent(prefix + owner + ".class", data) != null)
                throw new IllegalArgumentException("Helper collision: " + owner);
        }

        private static boolean kotlin(InvokeInstruction i) {
            return i.owner().asInternalName().startsWith("kotlin/");
        }

        private Method require(InvokeInstruction i, String origin, boolean direct) {
            var key = new Method(i.owner().asInternalName(), i.name().stringValue(), i.type().stringValue());
            if (i.opcode() != Opcode.INVOKESTATIC || key.descriptor().contains("Lkotlin/"))
                throw new UnsupportedLink(origin + " requires Kotlin runtime: " + key + ". Use a JDK type or Java SAM.");
            Method id = lib.profile.target(lib.resolve(key));
            if (direct) calls.merge(key.toString(), 1, Integer::sum);
            if (id.owner().startsWith("java/")) return id;
            if (chains.putIfAbsent(id, origin + " -> " + id) == null) pending.add(id);
            return id;
        }

        private ClassDesc helper(String owner) { return ClassDesc.ofInternalName(prefix + owner); }

        private static boolean isMarkerConstructor(String name, String descriptor) {
            return name.equals("<init>") && descriptor.endsWith(MARKER + ")V");
        }

        private MethodTypeDesc remap(String descriptor) {
            marker = true;
            return MethodTypeDesc.ofDescriptor(descriptor.replace(MARKER, helper("Marker").descriptorString()));
        }

        private CodeTransform rewrite(String origin, boolean direct) {
            return new CodeTransform() {
                int line;
                @Override public void accept(CodeBuilder b, CodeElement e) {
                    if (e instanceof LineNumber l) line = l.line();
                    if (e instanceof InvokeInstruction i && kotlin(i)) {
                        var id = require(i, origin + (line > 0 ? ":" + line : ""), direct);
                        var owner = id.owner().startsWith("java/") ? ClassDesc.ofInternalName(id.owner()) : helper(id.owner());
                        b.invokestatic(owner, id.name(), i.typeSymbol());
                    } else if (e instanceof InvokeInstruction i && isMarkerConstructor(i.name().stringValue(), i.type().stringValue())) {
                        b.invokespecial(i.owner().asSymbol(), "<init>", remap(i.type().stringValue()));
                    } else if (!direct && e instanceof ConstantInstruction c
                            && ClassDesc.ofInternalName(INTRINSICS).equals(c.constantValue())) {
                        b.ldc(helper(INTRINSICS));
                    } else if (e instanceof FieldInstruction f && f.owner().asInternalName().startsWith("kotlin/")) {
                        throw new UnsupportedLink(origin + ": cannot link stateful field " + f.owner().asInternalName() + "." + f.name());
                    } else b.with(e);
                }
            };
        }

        private static List<Annotation> keep(List<Annotation> annotations) {
            return annotations.stream().filter(a -> {
                String type = a.className().stringValue();
                return !type.startsWith("Lkotlin/") && !type.startsWith("Lorg/jetbrains/annotations/");
            }).toList();
        }

        @SuppressWarnings("unchecked")
        private static <E extends ClassFileElement, B extends ClassFileBuilder<E,B>> void annotations(B b, E element) {
            if (element instanceof RuntimeVisibleAnnotationsAttribute a) {
                var kept = keep(a.annotations());
                if (!kept.isEmpty()) b.with((E) RuntimeVisibleAnnotationsAttribute.of(kept));
            } else if (element instanceof RuntimeInvisibleAnnotationsAttribute a) {
                var kept = keep(a.annotations());
                if (!kept.isEmpty()) b.with((E) RuntimeInvisibleAnnotationsAttribute.of(kept));
            } else b.with(element);
        }

        private static String fingerprint(Archive archive, String version) {
            try {
                var md = MessageDigest.getInstance("SHA-256");
                md.update(version.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                for (var name : archive.classes.keySet()) {
                    md.update(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    md.update((byte) 0);
                }
                return HexFormat.of().formatHex(md.digest(), 0, 12);
            } catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
        }
    }
}
