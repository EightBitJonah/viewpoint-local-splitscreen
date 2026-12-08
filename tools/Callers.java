// Finds who calls or reads what, across jars, in one pass. For surveys of Viewpoint's bytecode.
//   java tools/Callers.java <jar>[:<jar>...] <pattern>...
// A pattern matches "owner.name" of a method or field reference (internal names, e.g. viewpoint/addons/ApiHubs.frame),
// as a regex. Prints "caller.method -> owner.name descriptor" for each match.
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeElement;
import java.lang.classfile.MethodModel;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

public class Callers {
    public static void main(String[] a) throws Exception {
        List<Pattern> pats = new ArrayList<>();
        for (int i = 1; i < a.length; i++) pats.add(Pattern.compile(a[i]));
        TreeSet<String> out = new TreeSet<>();
        for (String path : a[0].split(":")) {
            try (JarFile jar = new JarFile(path)) {
                for (var e : Collections.list(jar.entries())) {
                    if (!e.getName().endsWith(".class") || e.getName().startsWith("META-INF/")) continue;
                    ClassModel cm = ClassFile.of().parse(jar.getInputStream(e).readAllBytes());
                    for (MethodModel m : cm.methods()) {
                        if (m.code().isEmpty()) continue;
                        for (CodeElement el : m.code().get()) {
                            MemberRefEntry ref = el instanceof InvokeInstruction ii ? ii.method() : el instanceof FieldInstruction fi ? fi.field() : null;
                            if (ref == null) continue;
                            String target = ref.owner().asInternalName() + "." + ref.nameAndType().name().stringValue();
                            for (Pattern p : pats)
                                if (p.matcher(target).find()) {
                                    out.add(cm.thisClass().asInternalName() + "." + m.methodName().stringValue() + " -> " + target + " " + ref.nameAndType().type().stringValue());
                                    break;
                                }
                        }
                    }
                }
            }
        }
        out.forEach(System.out::println);
    }
}
