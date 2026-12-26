package io.heapy.kld

import java.io.BufferedReader
import java.io.StringReader
import java.lang.classfile.*
import java.lang.classfile.Annotation
import java.lang.classfile.ClassFile.*
import java.lang.classfile.attribute.*
import java.lang.classfile.constantpool.*
import java.lang.constant.ClassDesc
import java.nio.charset.StandardCharsets.UTF_8

internal object Verification {
    fun context(classes: Map<String, ClassModel>): ClassFile {
        val interfaces = ArrayList<ClassDesc>()
        val supers = HashMap<ClassDesc, ClassDesc>()
        for (c in classes.values) {
            val id = c.thisClass().asSymbol()
            if (c.flags().flagsMask() and ACC_INTERFACE != 0) interfaces.add(id)
            else supers[id] = c.superclass().orElseThrow().asSymbol()
        }
        val resolver = ClassHierarchyResolver.of(interfaces, supers)
            .orElse(ClassHierarchyResolver.ofResourceParsing(ClassLoader.getPlatformClassLoader())).cached()
        return ClassFile.of(
            ClassHierarchyResolverOption.of(resolver),
            ConstantPoolSharingOption.NEW_POOL, AttributesProcessingOption.DROP_UNSTABLE_ATTRIBUTES
        )
    }

    fun check(classes: Map<String, ClassModel>, files: Map<String, ByteArray>) {
        val known = HashSet(classes.keys)
        val cf = context(classes)
        for ((origin, model) in classes) {
            Types(known, origin).inspect(model)
            val errors = cf.verify(model)
            require(errors.isEmpty()) { "$origin: ${errors[0]}" }
        }
        val prefix = "META-INF/services/"
        for ((path, bytes) in files) {
            if (!path.startsWith(prefix)) continue
            val types = Types(known, path)
            types.checkType(path.substring(prefix.length).replace('.', '/'))
            val reader = BufferedReader(StringReader(String(bytes, UTF_8)))
            while (true) {
                val line = reader.readLine() ?: break
                val name = line.takeWhile { it != '#' }.trim()
                if (name.isNotEmpty()) types.checkType(name.replace('.', '/'))
            }
        }
    }

    // Descriptor-shaped string constants are data. Only visit structural references.
    private class Types(private val known: MutableSet<String>, private val origin: String) {
        fun inspect(model: ClassModel) {
            attributes(model)
            for (method in model.methods()) {
                descriptor(method.methodType().stringValue(), "$origin.${method.methodName()}")
                attributes(method)
                method.code().ifPresent { attributes(it) }
            }
            for (field in model.fields()) {
                descriptor(field.fieldType().stringValue(), "$origin.${field.fieldName()}")
                attributes(field)
            }
            for (entry in model.constantPool()) {
                when (entry) {
                    is ClassEntry -> {
                        val name = entry.asInternalName()
                        if (name.startsWith("[")) descriptor(name) else checkType(name)
                    }
                    is NameAndTypeEntry -> descriptor(entry.type().stringValue())
                    is MethodTypeEntry -> descriptor(entry.descriptor().stringValue())
                    else -> continue
                }
            }
        }

        private fun descriptor(text: String, from: String = origin) {
            var i = 0
            while (i < text.length) {
                if (text[i++] != 'L') continue
                val start = i
                while (i < text.length && text[i] != ';') i++
                require(i < text.length) { "$from: bad descriptor $text" }
                checkType(text.substring(start, i++), from)
            }
        }

        fun checkType(name: String, from: String = origin) {
            if (name in known) return
            if (ClassLoader.getPlatformClassLoader().getResource("$name.class") == null) {
                val hint = if (name.startsWith("kotlin/")) "Use Java-compatible types and callbacks."
                    else "Only JDK and input classes are supported."
                throw UnsupportedLink("$from references missing $name. $hint")
            }
            known.add(name)
        }

        private fun attributes(element: AttributedElement) {
            for (attr in element.attributes()) {
                when (attr) {
                    is SignatureAttribute -> when (element) {
                        is ClassModel -> with(attr.asClassSignature()) {
                            typeParameters().forEach { parameter(it) }
                            signature(superclassSignature())
                            superinterfaceSignatures().forEach { signature(it) }
                        }
                        is MethodModel -> with(attr.asMethodSignature()) {
                            typeParameters().forEach { parameter(it) }
                            arguments().forEach { signature(it) }
                            signature(result())
                            throwableSignatures().forEach { signature(it) }
                        }
                        else -> signature(attr.asTypeSignature())
                    }
                    is RecordAttribute -> attr.components().forEach {
                        descriptor(it.descriptor().stringValue())
                        attributes(it)
                    }
                    is RuntimeVisibleAnnotationsAttribute -> attr.annotations().forEach { annotation(it) }
                    is RuntimeInvisibleAnnotationsAttribute -> attr.annotations().forEach { annotation(it) }
                    is RuntimeVisibleParameterAnnotationsAttribute -> attr.parameterAnnotations().forEach { p -> p.forEach { annotation(it) } }
                    is RuntimeInvisibleParameterAnnotationsAttribute -> attr.parameterAnnotations().forEach { p -> p.forEach { annotation(it) } }
                    is RuntimeVisibleTypeAnnotationsAttribute -> attr.annotations().forEach { annotation(it.annotation()) }
                    is RuntimeInvisibleTypeAnnotationsAttribute -> attr.annotations().forEach { annotation(it.annotation()) }
                    is AnnotationDefaultAttribute -> value(attr.defaultValue())
                    else -> continue
                }
            }
        }

        private fun parameter(param: Signature.TypeParam) {
            param.classBound().ifPresent { signature(it) }
            param.interfaceBounds().forEach { signature(it) }
        }

        private fun signature(sig: Signature) {
            if (sig is Signature.ClassTypeSig) {
                descriptor(sig.classDesc().descriptorString())
                sig.outerType().ifPresent { signature(it) }
                for (arg in sig.typeArgs()) if (arg is Signature.TypeArg.Bounded) signature(arg.boundType())
            } else if (sig is Signature.ArrayTypeSig) signature(sig.componentSignature())
        }

        private fun annotation(a: Annotation) {
            descriptor(a.className().stringValue())
            a.elements().forEach { value(it.value()) }
        }

        private fun value(v: AnnotationValue) {
            when (v) {
                is AnnotationValue.OfAnnotation -> annotation(v.annotation())
                is AnnotationValue.OfArray -> v.values().forEach { value(it) }
                is AnnotationValue.OfClass -> descriptor(v.className().stringValue())
                is AnnotationValue.OfEnum -> descriptor(v.className().stringValue())
                else -> return
            }
        }
    }
}
