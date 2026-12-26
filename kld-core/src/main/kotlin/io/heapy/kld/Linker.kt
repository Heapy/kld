package io.heapy.kld

import io.heapy.kld.Stdlib.Method
import java.io.IOException
import java.lang.classfile.*
import java.lang.classfile.Annotation
import java.lang.classfile.ClassFile.*
import java.lang.classfile.attribute.*
import java.lang.classfile.instruction.*
import java.lang.constant.ClassDesc
import java.lang.constant.MethodTypeDesc
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.Collections
import java.util.HexFormat
import java.util.TreeMap
import java.util.function.Consumer

/** Stateless entry point. Input classes are parsed without executing their code. */
object Linker {
    @JvmRecord
    data class Report(
        val version: String,
        val inputs: Int,
        val methods: Int,
        val helpers: Int,
        val calls: Map<String, Int>
    ) {
        fun summary() = "KLD verified $inputs input classes, $methods linked methods in " +
            "$helpers helper classes (kotlin-stdlib $version)"
    }

    @JvmStatic
    @Throws(IOException::class)
    fun analyze(input: Path, stdlib: Path): Report = run(input, stdlib, null)

    /** Replace a distinct output file only after the transformed classes pass verification. */
    @JvmStatic
    @Throws(IOException::class)
    fun link(input: Path, stdlib: Path, output: Path): Report {
        require(!Files.exists(output) || (!Files.isSameFile(input, output) && !Files.isSameFile(stdlib, output))) {
            "Output must differ from input and stdlib"
        }
        return run(input, stdlib, output)
    }

    private fun run(input: Path, stdlib: Path, output: Path?): Report {
        val archive = Archive.read(input)
        val report = Stdlib(stdlib).use { Session(archive, it).link() }
        if (report.methods > 0) archive.attribution(report.version)
        if (output != null) archive.write(output)
        return report
    }

    @JvmStatic
    @Throws(IOException::class)
    fun verify(input: Path) {
        val jar = Archive.read(input)
        Verification.check(jar.classes, jar.files)
    }
}

private const val MARKER = "Lkotlin/jvm/internal/DefaultConstructorMarker;"
private const val INTRINSICS = "kotlin/jvm/internal/Intrinsics"
private val intrinsicsClass = ClassDesc.ofInternalName(INTRINSICS)
private val kotlinType = java.util.regex.Pattern.compile("Lkotlin/")

private class Session(private val archive: Archive, private val lib: Stdlib) {
    private val prefix = "kld/internal/h${fingerprint()}/"
    private val cf = Verification.context(archive.classes)
    private val calls = TreeMap<String, Int>()
    private val selected = LinkedHashMap<Method, MethodModel>()
    private val chains = LinkedHashMap<Method, String>()
    private val pending = ArrayDeque<Method>()
    private var marker = false

    fun link(): Linker.Report {
        for ((name, model) in archive.classes) {
            val file = model.findAttribute(Attributes.sourceFile()).map { it.sourceFile().stringValue() }.orElse(name)
            archive.files["$name.class"] = cf.transformClass(model) { builder, element ->
                when (element) {
                    is MethodModel -> transform(builder, element, "$name.${element.methodName()} ($file)")
                    is FieldModel -> builder.transformField(element) { b, e -> annotations(b, e) }
                    else -> annotations(builder, element)
                }
            }
        }
        discover()
        if (marker) emit("Marker") {}
        for ((owner, ids) in selected.keys.groupBy { it.owner }) {
            emit(owner) { b ->
                for (id in ids) {
                    val type = MethodTypeDesc.ofDescriptor(id.descriptor)
                    val body = checkNotNull(selected[id]).code().orElseThrow()
                    b.withMethod(id.name, type, ACC_PUBLIC or ACC_STATIC) { it.transformCode(body, rewrite(id.toString(), false, body)) }
                }
            }
        }
        val classes = TreeMap<String, ClassModel>()
        for ((path, data) in archive.files) {
            if (path.endsWith(".class")) classes[path.substring(0, path.length - 6)] = cf.parse(data)
        }
        Verification.check(classes, archive.files)
        return Linker.Report(lib.profile.version, archive.classes.size, selected.size,
            classes.size - archive.classes.size, Collections.unmodifiableMap(calls))
    }

    private fun transform(builder: ClassBuilder, method: MethodModel, origin: String) {
        val code = rewrite(origin, true, method.code().orElse(null))
        val descriptor = method.methodType().stringValue()
        val flags = method.flags().flagsMask()
        if (isMarkerConstructor(method.methodName().stringValue(), descriptor) && flags and ACC_SYNTHETIC != 0) {
            builder.withMethod("<init>", remap(descriptor), flags) { it.transformCode(method.code().orElseThrow(), code) }
            return
        }
        builder.transformMethod(method) { mb, element ->
            when (element) {
                is CodeModel -> mb.transformCode(element, code)
                is RuntimeInvisibleParameterAnnotationsAttribute -> mb.with(
                    RuntimeInvisibleParameterAnnotationsAttribute.of(element.parameterAnnotations().map { keep(it) })
                )
                else -> annotations(mb, element)
            }
        }
    }

    // Finish discovery before emission. A later method can revisit an earlier owner.
    private fun discover() {
        while (pending.isNotEmpty()) {
            val id = pending.remove()
            val chain = checkNotNull(chains[id])
            val model = try {
                lib.profile.rule(id).body(lib, id)
            } catch (e: UnsupportedLink) {
                throw UnsupportedLink("$chain: ${e.message}", e)
            }
            selected[id] = model
            for (e in model.code().orElseThrow()) {
                if (e is InvokeInstruction && e.isKotlin()) resolve(e, chain, false)
            }
        }
    }

    private fun emit(owner: String, body: Consumer<ClassBuilder>) {
        val data = cf.build(helper(owner)) { b ->
            b.withVersion(52, 0).withFlags(ACC_PUBLIC or ACC_FINAL or ACC_SUPER or ACC_SYNTHETIC)
            body.accept(b)
        }
        require(archive.files.putIfAbsent("$prefix$owner.class", data) == null) { "Helper collision: $owner" }
    }

    private fun InvokeInstruction.isKotlin() = owner().asInternalName().startsWith("kotlin/")

    private fun resolve(call: InvokeInstruction, origin: String, direct: Boolean): Method {
        val key = Method(call.owner().asInternalName(), call.name().stringValue(), call.type().stringValue())
        if (call.opcode() != Opcode.INVOKESTATIC || kotlinType.matcher(key.descriptor).find()) {
            throw UnsupportedLink("$origin requires Kotlin runtime: $key. Use a JDK type or Java SAM.")
        }
        val id = lib.profile.target(lib.resolve(key))
        if (direct) calls.merge(key.toString(), 1) { a, b -> a + b }
        if (!id.owner.startsWith("java/") && chains.putIfAbsent(id, "$origin -> $id") == null) pending.add(id)
        return id
    }

    private fun helper(owner: String) = ClassDesc.ofInternalName(prefix + owner)

    private fun isMarkerConstructor(name: String, descriptor: String) =
        name == "<init>" && descriptor.endsWith("$MARKER)V")

    private fun remap(descriptor: String): MethodTypeDesc {
        marker = true
        val args = descriptor.substring(0, descriptor.length - MARKER.length - 2)
        return MethodTypeDesc.ofDescriptor(args + helper("Marker").descriptorString() + ")V")
    }

    private fun rewrite(origin: String, direct: Boolean, source: CodeModel?): CodeTransform = object : CodeTransform {
        private var line = 0
        private var unitIndex = 0

        override fun accept(b: CodeBuilder, e: CodeElement) {
            if (e is LineNumber) line = e.line()
            when {
                e is InvokeInstruction && e.isKotlin() -> {
                    val id = resolve(e, if (line > 0) "$origin:$line" else origin, direct)
                    val owner = if (id.owner.startsWith("java/")) ClassDesc.ofInternalName(id.owner) else helper(id.owner)
                    b.invokestatic(owner, id.name, e.typeSymbol())
                }
                e is InvokeInstruction && isMarkerConstructor(e.name().stringValue(), e.type().stringValue()) ->
                    b.invokespecial(e.owner().asSymbol(), "<init>", remap(e.type().stringValue()))
                !direct && e is ConstantInstruction && intrinsicsClass == e.constantValue() -> b.ldc(helper(INTRINSICS))
                e is FieldInstruction && e.isUnit() && source?.discardsUnit(unitIndex++) == true -> b.aconst_null()
                e is FieldInstruction && e.owner().asInternalName().startsWith("kotlin/") ->
                    throw UnsupportedLink("$origin: cannot link stateful field ${e.owner().asInternalName()}.${e.name()}")
                else -> b.with(e)
            }
        }
    }

    private fun keep(annotations: List<Annotation>) = annotations.filter {
        val type = it.className().stringValue()
        !type.startsWith("Lkotlin/") && !type.startsWith("Lorg/jetbrains/annotations/")
    }

    @Suppress("UNCHECKED_CAST")
    private fun <E : ClassFileElement, B : ClassFileBuilder<E, B>> annotations(builder: B, element: E) {
        when (element) {
            is RuntimeVisibleAnnotationsAttribute -> {
                val kept = keep(element.annotations())
                if (kept.isNotEmpty()) builder.with(RuntimeVisibleAnnotationsAttribute.of(kept) as E)
            }
            is RuntimeInvisibleAnnotationsAttribute -> {
                val kept = keep(element.annotations())
                if (kept.isNotEmpty()) builder.with(RuntimeInvisibleAnnotationsAttribute.of(kept) as E)
            }
            else -> builder.with(element)
        }
    }

    private fun fingerprint(): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(lib.profile.version.toByteArray(UTF_8))
        for (name in archive.classes.keys) {
            md.update(name.toByteArray(UTF_8))
            md.update(0.toByte())
        }
        return HexFormat.of().formatHex(md.digest(), 0, 12)
    }
}
