package io.heapy.kld;

import java.lang.classfile.*;
import java.lang.classfile.constantpool.*;
import java.lang.classfile.attribute.*;
import java.lang.constant.ClassDesc;
import java.nio.charset.StandardCharsets;
import java.util.*;


import static java.lang.classfile.ClassFile.*;

final class Verification {
    static ClassFile context(Map<String, ClassModel> classes) {
        List<ClassDesc> interfaces = new ArrayList<>();
        Map<ClassDesc, ClassDesc> supers = new HashMap<>();
        for (var c : classes.values()) {
            var id = c.thisClass().asSymbol();
            if ((c.flags().flagsMask() & ACC_INTERFACE) != 0) interfaces.add(id);
            else supers.put(id, c.superclass().orElseThrow().asSymbol());
        }
        var resolver = ClassHierarchyResolver.of(interfaces, supers)
                .orElse(ClassHierarchyResolver.ofResourceParsing(ClassLoader.getPlatformClassLoader())).cached();
        return ClassFile.of(ClassHierarchyResolverOption.of(resolver),
                ConstantPoolSharingOption.NEW_POOL, AttributesProcessingOption.DROP_UNSTABLE_ATTRIBUTES);
    }

    static void check(Map<String, ClassModel> classes, Map<String, byte[]> files) {
        Set<String> known = new HashSet<>(classes.keySet());
        var cf = context(classes);
        for (var c : classes.values()) {
            String origin = c.thisClass().asInternalName();
            var types = new Types(known, origin);
            types.attributes(c);
            for (var m : c.methods()) {
                descriptor(known, origin + "." + m.methodName(), m.methodType().stringValue());
                types.attributes(m);
                m.code().ifPresent(types::attributes);
            }
            for (var f : c.fields()) {
                descriptor(known, origin + "." + f.fieldName(), f.fieldType().stringValue());
                types.attributes(f);
            }
            for (var e : c.constantPool()) {
                if (e instanceof ClassEntry cl) {
                    var name = cl.asInternalName();
                    if (name.startsWith("[")) descriptor(known, origin, name);
                    else checkType(known, origin, name);
                } else if (e instanceof NameAndTypeEntry nt) descriptor(known, origin, nt.type().stringValue());
                else if (e instanceof MethodTypeEntry mt) descriptor(known, origin, mt.descriptor().stringValue());
            }
            var errors = cf.verify(c);
            if (!errors.isEmpty()) throw new IllegalArgumentException(origin + ": " + errors.getFirst());
        }
        files.forEach((name, data) -> {
            String prefix = "META-INF/services/";
            if (name.startsWith(prefix)) {
                checkType(known, name, name.substring(prefix.length()).replace('.', '/'));
                new String(data, StandardCharsets.UTF_8).lines().map(s -> s.split("#", 2)[0].trim())
                        .filter(s -> !s.isEmpty()).forEach(s -> checkType(known, name, s.replace('.', '/')));
            }
        });
    }

    private static void descriptor(Set<String> known, String origin, String text) {
        for (int i = text.indexOf('L'); i >= 0; i = text.indexOf('L', i + 1)) {
            int end = text.indexOf(';', i);
            if (end < 0) throw new IllegalArgumentException(origin + ": bad descriptor " + text);
            checkType(known, origin, text.substring(i + 1, end));
            i = end;
        }
    }

    private static void checkType(Set<String> known, String origin, String name) {
        if (known.contains(name)) return;
        if (ClassLoader.getPlatformClassLoader().getResource(name + ".class") == null)
            throw new IllegalArgumentException(origin + " references missing " + name +
                    (name.startsWith("kotlin/") ? ". Use Java-compatible types and callbacks." : ". Only JDK and input classes are supported."));
        known.add(name);
    }

    // Descriptor-shaped string constants are data. Only visit structural references.
    private record Types(Set<String> known, String origin) {
        void attributes(AttributedElement element) {
            for (var attr : element.attributes()) {
                switch (attr) {
                    case SignatureAttribute a -> {
                        if (element instanceof ClassModel) {
                            var s = a.asClassSignature();
                            s.typeParameters().forEach(this::parameter);
                            signature(s.superclassSignature());
                            s.superinterfaceSignatures().forEach(this::signature);
                        } else if (element instanceof MethodModel) {
                            var s = a.asMethodSignature();
                            s.typeParameters().forEach(this::parameter);
                            s.arguments().forEach(this::signature);
                            signature(s.result());
                            s.throwableSignatures().forEach(this::signature);
                        } else signature(a.asTypeSignature());
                    }
                    case RecordAttribute r -> r.components().forEach(component -> {
                        descriptor(known, origin, component.descriptor().stringValue());
                        attributes(component);
                    });
                    case RuntimeVisibleAnnotationsAttribute a -> a.annotations().forEach(this::annotation);
                    case RuntimeInvisibleAnnotationsAttribute a -> a.annotations().forEach(this::annotation);
                    case RuntimeVisibleParameterAnnotationsAttribute a -> a.parameterAnnotations().forEach(p -> p.forEach(this::annotation));
                    case RuntimeInvisibleParameterAnnotationsAttribute a -> a.parameterAnnotations().forEach(p -> p.forEach(this::annotation));
                    case RuntimeVisibleTypeAnnotationsAttribute a -> a.annotations().forEach(t -> annotation(t.annotation()));
                    case RuntimeInvisibleTypeAnnotationsAttribute a -> a.annotations().forEach(t -> annotation(t.annotation()));
                    case AnnotationDefaultAttribute a -> value(a.defaultValue());
                    default -> {}
                }
            }
        }

        void parameter(Signature.TypeParam param) {
            param.classBound().ifPresent(this::signature);
            param.interfaceBounds().forEach(this::signature);
        }

        void signature(Signature sig) {
            if (sig instanceof Signature.ClassTypeSig type) {
                descriptor(known, origin, type.classDesc().descriptorString());
                type.outerType().ifPresent(this::signature);
                for (var arg : type.typeArgs())
                    if (arg instanceof Signature.TypeArg.Bounded bounded) signature(bounded.boundType());
            } else if (sig instanceof Signature.ArrayTypeSig array) signature(array.componentSignature());
        }

        void annotation(Annotation a) {
            descriptor(known, origin, a.className().stringValue());
            a.elements().forEach(e -> value(e.value()));
        }

        void value(AnnotationValue v) {
            switch (v) {
                case AnnotationValue.OfAnnotation a -> annotation(a.annotation());
                case AnnotationValue.OfArray a -> a.values().forEach(this::value);
                case AnnotationValue.OfClass c -> descriptor(known, origin, c.className().stringValue());
                case AnnotationValue.OfEnum e -> descriptor(known, origin, e.className().stringValue());
                default -> {}
            }
        }
    }
}
