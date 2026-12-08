// Surveys the ZombieBuddy @Patch classes in mod jars: what each patches, and in what shape. For the design of shadow
// dispatch (docs/rebuild-0.1.7.md 5.4). A patch on a zombie.* class in a jar SecondLoader copies (it names viewpoint.*)
// only reaches player 1's copy of the mod today. Shapes:
//   OBSERVE  OnEnter/OnExit that only reads (no skipOn, no writable @Return/@Argument/@AllArguments): could also run
//            in player 2's copy
//   DECIDE   changes what the game does (skipOn, or a writable return value or argument): one copy decides
//   REPLACE  isAdvice = false (method delegation): replaces the game method
//   java tools/PatchSurvey.java [-v] <jar>...      -v lists every zombie.* patch in a copied jar
import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.util.*;
import java.util.jar.JarFile;

public class PatchSurvey {
    static final String ZB = "Lme/zed_0xff/zombie_buddy/Patch";

    public static void main(String[] a) throws Exception {
        boolean verbose = a.length > 0 && a[0].equals("-v");
        Map<String, int[]> totals = new TreeMap<>(); // shape -> {game in copied jars, game in shared jars, viewpoint}
        List<String> rows = new ArrayList<>(), detail = new ArrayList<>();
        String[] paths = verbose ? Arrays.copyOfRange(a, 1, a.length) : a;
        // SecondLoader's rule: a jar is copied when any of its strings names viewpoint, or a package of a jar already
        // copied (add-ons of add-ons, e.g. BloodFXAddon), so this repeats until nothing changes
        Map<String, List<ClassModel>> jars = new LinkedHashMap<>();
        Map<String, Set<String>> strings = new HashMap<>(), packages = new HashMap<>();
        for (String path : paths) {
            List<ClassModel> classes = new ArrayList<>();
            Set<String> utf = new HashSet<>(), pkgs = new HashSet<>();
            try (JarFile jar = new JarFile(path)) {
                for (var e : Collections.list(jar.entries())) {
                    if (!e.getName().endsWith(".class") || e.getName().startsWith("META-INF/")) continue;
                    ClassModel cm = ClassFile.of().parse(jar.getInputStream(e).readAllBytes());
                    classes.add(cm);
                    String n = cm.thisClass().asInternalName();
                    if (n.indexOf('/') > 0) pkgs.add(n.substring(0, n.lastIndexOf('/')));
                    for (PoolEntry pe : cm.constantPool())
                        if (pe instanceof java.lang.classfile.constantpool.Utf8Entry u) utf.add(u.stringValue());
                }
            }
            jars.put(path, classes);
            strings.put(path, utf);
            packages.put(path, pkgs);
        }
        Set<String> copiedJars = new HashSet<>(), copiedPkgs = new HashSet<>(Set.of("viewpoint"));
        for (boolean changed = true; changed; ) {
            changed = false;
            for (String path : paths) {
                if (copiedJars.contains(path)) continue;
                boolean names = false;
                for (String s : strings.get(path)) {
                    for (String p : copiedPkgs) if (s.contains(p + "/") || s.contains(p.replace('/', '.') + ".")) { names = true; break; }
                    if (names) break;
                }
                if (names) { copiedJars.add(path); copiedPkgs.addAll(packages.get(path)); changed = true; }
            }
        }
        for (String path : paths) {
            List<ClassModel> classes = jars.get(path);
            boolean copied = copiedJars.contains(path);
            Map<String, Integer> counts = new TreeMap<>();
            for (ClassModel cm : classes) {
                Optional<Annotation> patch = annotation(classAnnotations(cm), ZB + ";");
                if (patch.isEmpty()) continue;
                String target = string(patch.get(), "className", "?"), method = string(patch.get(), "methodName", "?");
                boolean advice = bool(patch.get(), "isAdvice", true);
                String shape = advice ? "OBSERVE" : "REPLACE";
                for (MethodModel m : cm.methods()) {
                    List<Annotation> ms = methodAnnotations(m);
                    Optional<Annotation> enter = annotation(ms, ZB + "$OnEnter;");
                    if (enter.isPresent() && bool(enter.get(), "skipOn", false)) shape = "DECIDE";
                    if (enter.isEmpty() && annotation(ms, ZB + "$OnExit;").isEmpty()) continue;
                    for (List<Annotation> param : parameterAnnotations(m))
                        for (Annotation an : param) {
                            String n = an.className().stringValue();
                            if ((n.equals(ZB + "$Return;") || n.equals(ZB + "$Argument;") || n.equals(ZB + "$AllArguments;"))
                                    && !bool(an, "readOnly", true)) shape = "DECIDE";
                        }
                }
                String where = target.startsWith("viewpoint.") ? "viewpoint" : copied ? "zombie-copied" : "zombie-shared";
                counts.merge(where + " " + shape, 1, Integer::sum);
                int[] t = totals.computeIfAbsent(shape, k -> new int[3]);
                t[where.equals("zombie-copied") ? 0 : where.equals("zombie-shared") ? 1 : 2]++;
                if (where.equals("zombie-copied")) detail.add(String.format("  %-7s %-34s %s.%s", shape, name(path), target, method));
            }
            if (!counts.isEmpty()) rows.add(String.format("%-38s %-7s %s", name(path), copied ? "copied" : "shared", counts));
        }
        System.out.println("jar                                    copy    patches (where shape = count)");
        rows.forEach(System.out::println);
        System.out.println();
        System.out.println("shape    on zombie.* in copied jars | on zombie.* in shared jars | on viewpoint.*");
        for (var e : totals.entrySet()) System.out.println(String.format("%-8s %8d %28d %25d", e.getKey(), e.getValue()[0], e.getValue()[1], e.getValue()[2]));
        if (verbose) { System.out.println(); System.out.println("zombie.* patches in copied jars (player 1's copy only today):"); detail.forEach(System.out::println); }
    }

    static String name(String path) {
        String[] p = path.split("/");
        for (int i = 0; i < p.length - 1; i++) if (p[i].equals("mods")) return p[i + 1] + "/" + p[p.length - 1];
        return p[p.length - 1];
    }

    static List<Annotation> classAnnotations(ClassModel cm) {
        List<Annotation> out = new ArrayList<>();
        cm.findAttribute(Attributes.runtimeVisibleAnnotations()).ifPresent(at -> out.addAll(at.annotations()));
        cm.findAttribute(Attributes.runtimeInvisibleAnnotations()).ifPresent(at -> out.addAll(at.annotations()));
        return out;
    }

    static List<Annotation> methodAnnotations(MethodModel m) {
        List<Annotation> out = new ArrayList<>();
        m.findAttribute(Attributes.runtimeVisibleAnnotations()).ifPresent(at -> out.addAll(at.annotations()));
        m.findAttribute(Attributes.runtimeInvisibleAnnotations()).ifPresent(at -> out.addAll(at.annotations()));
        return out;
    }

    static List<List<Annotation>> parameterAnnotations(MethodModel m) {
        List<List<Annotation>> out = new ArrayList<>();
        m.findAttribute(Attributes.runtimeVisibleParameterAnnotations()).ifPresent(at -> out.addAll(at.parameterAnnotations()));
        m.findAttribute(Attributes.runtimeInvisibleParameterAnnotations()).ifPresent(at -> out.addAll(at.parameterAnnotations()));
        return out;
    }

    static Optional<Annotation> annotation(List<Annotation> list, String desc) {
        return list.stream().filter(an -> an.className().equalsString(desc)).findFirst();
    }

    static String string(Annotation an, String name, String dflt) {
        for (AnnotationElement el : an.elements())
            if (el.name().equalsString(name) && el.value() instanceof AnnotationValue.OfString s) return s.stringValue();
        return dflt;
    }

    static boolean bool(Annotation an, String name, boolean dflt) {
        for (AnnotationElement el : an.elements())
            if (el.name().equalsString(name) && el.value() instanceof AnnotationValue.OfBoolean b) return b.booleanValue();
        return dflt;
    }
}
