// Prints the Lua globals that Java gives the game's Lua, one per line, for tools/lua_audit.py:
//   - Kahlua's libraries: the names in BaseLib's table, plus the library tables (string, table, math, ...)
//   - LuaManager.GlobalObject methods marked @LuaMethod(global = true)
//   - the classes LuaManager.Exposer exposes (by simple name), and ZombieBuddy @Exposer.LuaClass classes in the given jars
//   java tools/LuaJavaGlobals.java <projectzomboid.jar> [mod jars...]
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeElement;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.constant.ClassDesc;
import java.util.Collections;
import java.util.TreeSet;
import java.util.jar.JarFile;

public class LuaJavaGlobals {
    public static void main(String[] a) throws Exception {
        TreeSet<String> out = new TreeSet<>(java.util.List.of("string", "table", "math", "coroutine", "os", "_G", "_VERSION"));
        try (JarFile jar = new JarFile(a[0])) {
            // Kahlua's libraries register their names from string constants (BaseLib in <clinit>, TableLib's pairs and
            // ipairs in register). Identifier-shaped ones only; a few table.* names land here too, which is harmless.
            // Events is the table LuaEventManager makes. LuaCompiler.register (from J2SEPlatform.setupEnvironment) adds
            // loadstring and loadstream, the only identifier-shaped constants in that class.
            out.add("Events");
            for (String lib : new String[] { "se/krka/kahlua/stdlib/BaseLib", "se/krka/kahlua/stdlib/TableLib",
                    "se/krka/kahlua/luaj/compiler/LuaCompiler" }) {
                ClassModel cm = parse(jar, lib);
                for (MethodModel m : cm.methods())
                    m.code().ifPresent(code -> {
                        for (CodeElement e : code)
                            if (e instanceof ConstantInstruction c && c.constantValue() instanceof String s && s.matches("[A-Za-z_][A-Za-z0-9_]*")) out.add(s);
                    });
            }
            ClassModel global = parse(jar, "zombie/Lua/LuaManager$GlobalObject");
            for (MethodModel m : global.methods())
                m.findAttribute(Attributes.runtimeVisibleAnnotations()).ifPresent(at -> {
                    for (Annotation an : at.annotations()) {
                        if (!an.className().equalsString("Lse/krka/kahlua/integration/annotations/LuaMethod;")) continue;
                        String name = m.methodName().stringValue();
                        boolean isGlobal = false;
                        for (AnnotationElement el : an.elements()) {
                            if (el.name().equalsString("name") && el.value() instanceof AnnotationValue.OfString s) name = s.stringValue();
                            if (el.name().equalsString("global") && el.value() instanceof AnnotationValue.OfBoolean b) isGlobal = b.booleanValue();
                        }
                        if (isGlobal) out.add(name);
                    }
                });
            ClassModel exposer = parse(jar, "zombie/Lua/LuaManager$Exposer");
            for (MethodModel m : exposer.methods())
                m.code().ifPresent(code -> {
                    for (CodeElement e : code)
                        if (e instanceof ConstantInstruction c && c.constantValue() instanceof ClassDesc cd && !cd.isArray() && !cd.isPrimitive())
                            out.add(simple(cd.displayName()));
                });
        }
        for (int i = 1; i < a.length; i++) {
            try (JarFile jar = new JarFile(a[i])) {
                for (var e : Collections.list(jar.entries())) {
                    if (!e.getName().endsWith(".class") || e.getName().startsWith("META-INF/")) continue;
                    ClassModel cm = ClassFile.of().parse(jar.getInputStream(e).readAllBytes());
                    cm.findAttribute(Attributes.runtimeVisibleAnnotations()).ifPresent(at -> {
                        for (Annotation an : at.annotations()) {
                            if (!an.className().stringValue().endsWith("/Exposer$LuaClass;")) continue;
                            // name = "ViewpointSplit.View" makes the global table ViewpointSplit; no name: the simple class name
                            String name = simple(cm.thisClass().asInternalName().replace('/', '.'));
                            for (AnnotationElement el : an.elements())
                                if (el.name().equalsString("name") && el.value() instanceof AnnotationValue.OfString s) {
                                    String n = s.stringValue();
                                    name = n.contains(".") ? n.substring(0, n.indexOf('.')) : n;
                                }
                            out.add(name);
                        }
                    });
                }
            }
        }
        out.forEach(System.out::println);
    }

    static ClassModel parse(JarFile jar, String internal) throws Exception {
        return ClassFile.of().parse(jar.getInputStream(jar.getJarEntry(internal + ".class")).readAllBytes());
    }

    static String simple(String name) {
        String s = name.substring(name.lastIndexOf('.') + 1);
        return s.substring(s.lastIndexOf('$') + 1);
    }
}
