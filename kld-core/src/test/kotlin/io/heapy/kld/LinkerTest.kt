package io.heapy.kld

import java.io.IOException
import java.lang.classfile.ClassFile
import java.lang.classfile.ClassFile.*
import java.lang.classfile.CodeBuilder
import java.lang.classfile.Signature
import java.lang.classfile.attribute.SignatureAttribute
import java.lang.constant.ClassDesc
import java.lang.constant.ConstantDescs.*
import java.lang.constant.MethodTypeDesc
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarOutputStream
import java.util.zip.ZipEntry
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class LinkerTest {
    @TempDir lateinit var temp: Path
    private val stdlib = Path.of(System.getProperty("kld.stdlib"))
    private val probe = ClassDesc.of("probe.Math")
    private val output get() = temp.resolve("out.jar")

    private fun jar(body: ByteArray, extra: String = "data.txt"): Path {
        val path = temp.resolve("input.jar")
        JarOutputStream(Files.newOutputStream(path)).use {
            it.putNextEntry(ZipEntry("probe/Math.class"))
            it.write(body)
            it.putNextEntry(ZipEntry(extra))
            it.write("Hello".toByteArray())
        }
        return path
    }

    private fun example(method: String = "sum"): ByteArray = ClassFile.of().build(probe) { c ->
        c.withFlags(ACC_PUBLIC).withVersion(52, 0)
        val type = MethodTypeDesc.of(CD_int, CD_int.arrayType())
        for (name in listOf("one", "two")) {
            c.withMethodBody(name, type, ACC_PUBLIC or ACC_STATIC) {
                it.aload(0).invokestatic(ClassDesc.of("kotlin.collections.ArraysKt"), method, type).ireturn()
            }
        }
    }

    @Test fun linksOnceAndRunsWithoutStdlib() {
        val input = jar(example())
        val report = Linker.analyze(input, stdlib)
        assertFalse(Files.exists(output))
        assertEquals(2, report.calls.values.single())
        assertEquals(report, Linker.link(input, stdlib, output))
        Linker.verify(output)
        URLClassLoader(arrayOf(output.toUri().toURL()), ClassLoader.getPlatformClassLoader()).use { loader ->
            assertThrows<ClassNotFoundException> { loader.loadClass("kotlin.jvm.internal.Intrinsics") }
            val cls = loader.loadClass("probe.Math")
            for (method in listOf("one", "two")) {
                assertEquals(42, cls.getMethod(method, IntArray::class.java).invoke(null, intArrayOf(40, 2)))
            }
            assertEquals("Hello", loader.getResourceAsStream("data.txt")!!.bufferedReader().use { it.readText() })
        }
        val first = Files.readAllBytes(output)
        Linker.link(input, stdlib, output)
        assertArrayEquals(first, Files.readAllBytes(output))
    }

    @ParameterizedTest
    @ValueSource(strings = ["kotlin.Pair", "kotlin.jvm.functions.Function1", "kotlin.coroutines.Continuation",
        "kotlin.jvm.internal.DefaultConstructorMarker", "org.example.Absent", "kotlin.Unit"])
    fun rejectsMissingTypesInDescriptors(type: String) {
        val bytes = ClassFile.of().build(probe) {
            it.withField("field", ClassDesc.of(type).arrayType(), ACC_PUBLIC)
        }
        val input = jar(bytes)
        val ex = assertThrows<UnsupportedLink> { Linker.link(input, stdlib, output) }
        assertTrue(ex.message!!.contains(type.replace('.', '/'))) { ex.message }
    }

    @Test fun rejectsGenericTypeInSignatureOnly() {
        val bytes = ClassFile.of().build(probe) { c ->
            c.withField("xs", CD_List) { f ->
                f.with(SignatureAttribute.of(Signature.parseFrom("Ljava/util/List<Lkotlin/Unit;>;")))
            }
        }
        assertThrows<UnsupportedLink> { Linker.verify(jar(bytes)) }
    }

    private fun CodeBuilder.unitInstance(): CodeBuilder {
        val unit = ClassDesc.of("kotlin.Unit")
        return getstatic(unit, "INSTANCE", unit)
    }

    private fun unitJar(code: CodeBuilder.() -> Unit) = jar(ClassFile.of().build(probe) {
        it.withMethodBody("run", MethodTypeDesc.of(CD_Object), ACC_STATIC) { b -> b.code() }
    })

    @Test fun discardsOnlyUnreadUnitValues() {
        val input = unitJar { unitInstance().pop().unitInstance().astore(0).aconst_null().areturn() }
        Linker.link(input, stdlib, output)
        Linker.verify(output)
    }

    @Test fun escapingUnitFailsEvenAfterDiscardedUnit() {
        val input = unitJar { unitInstance().pop().unitInstance().areturn() }
        assertThrows<UnsupportedLink> { Linker.link(input, stdlib, output) }
    }

    @Test fun rejectsUnitReadFromLocal() {
        val input = unitJar { unitInstance().astore(0).aload(0).areturn() }
        assertThrows<UnsupportedLink> { Linker.link(input, stdlib, output) }
    }

    @Test fun rejectsUnitReadThroughBackEdge() {
        val input = unitJar {
            val read = newLabel()
            val store = newLabel()
            goto_(store).labelBinding(read).aload(0).areturn()
            labelBinding(store).unitInstance().astore(0).goto_(read)
        }
        assertThrows<UnsupportedLink> { Linker.link(input, stdlib, output) }
    }

    @ParameterizedTest
    @ValueSource(strings = ["module-info.class", "META-INF/versions/9/X.class", "META-INF/input.SF",
        "META-INF/X.RSA", "kotlin/Unit.class", "../escape", "/abs", "nested.jar", "META-INF/services/java.lang.Runnable"])
    fun neverReplacesExistingOutputOnFailure(name: String) {
        val input = jar(example(), name)
        Files.writeString(output, "keep")
        assertThrows<IllegalArgumentException> { Linker.link(input, stdlib, output) }
        assertEquals("keep", Files.readString(output))
    }

    @Test fun rejectsInPlaceAndMismatchedInputs() {
        val input = jar(example("missing"))
        assertThrows<IllegalArgumentException> { Linker.link(input, stdlib, input) }
        assertThrows<IllegalArgumentException> { Linker.link(input, stdlib, stdlib) }
        assertThrows<IllegalArgumentException> { Linker.analyze(input, input) }
        assertThrows<IllegalArgumentException> { Linker.verify(input) }
        val ex = assertThrows<IllegalArgumentException> { Linker.analyze(input, stdlib) }
        assertTrue(ex.message!!.contains("missing"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["1.8.22", "2.6.0", "2.5.0-Beta1", "3.0.0", "2.5", "dev"])
    fun unsupportedProfiles(version: String) {
        assertThrows<IllegalArgumentException> { Compatibility.of(version) }
    }

    @Test fun signaturesAreExact() {
        val profile = Compatibility.of("1.9.24-release-822")
        assertEquals(24, profile.patch)
        val radix = Stdlib.Method("kotlin/text/CharsKt__CharJVMKt", "checkRadix", "(I)I")
        assertEquals(Compatibility.Rule.JvmShim, profile.rule(radix))
        assertEquals(Compatibility.Rule.Copy, profile.rule(radix.copy(descriptor = "(J)J")))
    }

    @Test fun onlyDependencyFindingsCanBecomeWarnings() {
        val warnings = mutableListOf<String>()
        val incompatible = Mode.Audit { throw UnsupportedLink("test") }
        Mode.WARN.check(incompatible, warnings::add)
        assertEquals(1, warnings.size)
        assertThrows<UnsupportedLink> { Mode.ERROR.check(incompatible, warnings::add) }
        assertThrows<IOException> { Mode.WARN.check({ throw IOException() }, warnings::add) }
        assertThrows<IllegalArgumentException> { Mode.WARN.check({ Compatibility.of("9.0.0") }, warnings::add) }
    }

    @Test fun compareMapsToJdkWithoutHelpers() {
        val body = ClassFile.of().build(probe) { c ->
            val type = MethodTypeDesc.of(CD_int, CD_int, CD_int)
            c.withMethodBody("cmp", type, ACC_PUBLIC or ACC_STATIC) {
                it.iload(0).iload(1).invokestatic(ClassDesc.of("kotlin.jvm.internal.Intrinsics"), "compare", type).ireturn()
            }
        }
        assertEquals(0, Linker.link(jar(body), stdlib, output).helpers)
        Linker.verify(output)
    }

    @Test fun snapshotCannotClaimTheMislabelledReleaseByName() {
        val impostor = Files.writeString(temp.resolve("kotlin-stdlib-1.9.20.jar"), "other content")
        assertThrows<IllegalArgumentException> { Compatibility.identify(impostor, "1.9.255-SNAPSHOT") }
    }
}
