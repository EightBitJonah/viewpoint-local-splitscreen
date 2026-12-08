// Writes tools/hook_sigs.txt from a Viewpoint.jar: every public static method of every viewpoint.*Hooks class (Hooks,
// CombatHooks, AssetHooks, FixHooks, TickHooks, InventoryHooks, ...: whatever the jar has), as "class name descriptor".
// Then checks the routing table against it: every hook gen_patches.py routes must exist with the same descriptor, and
// every hook must have a decision.
// With <src dir> it also checks what our patches lean on beyond signatures (tools/hook_bodies.txt, next to the sigs):
//   - every @Patch(className = "viewpoint...", methodName = ...) in our source names a method the jar has;
//   - the calls made by each hook whose body our routing copies in part (FWD:a+b rules, HAND hooks) and by each
//     Viewpoint method a hand-written patch wraps. A Viewpoint update that changes one of those fails here, so the
//     rule is read again against the new body (0.1.7 final: uiFrameEnding began to skip the UI-only passes).
// Run via tools/check.sh. JDK 25 (java.lang.classfile), no other dependencies.
//   java tools/GenSigs.java <Viewpoint.jar> <hook_sigs.txt> <gen_patches.py> [<src dir>]
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.lang.reflect.AccessFlag;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class GenSigs {
    // The order of the first four is hook_sigs.txt's order since 0.1.6; classes found beyond them follow by name.
    static final List<String> FIRST = List.of("viewpoint.Hooks", "viewpoint.CombatHooks", "viewpoint.AssetHooks", "viewpoint.FixHooks");
    static final Pattern HOOK_CLASS = Pattern.compile("viewpoint/[A-Za-z0-9]*Hooks\\.class");

    static List<String> hookClasses(JarFile jar) {
        List<String> found = new ArrayList<>();
        for (var e : java.util.Collections.list(jar.entries()))
            if (HOOK_CLASS.matcher(e.getName()).matches()) found.add(e.getName().replace(".class", "").replace('/', '.'));
        java.util.Collections.sort(found);
        List<String> out = new ArrayList<>();
        for (String c : FIRST) if (found.remove(c)) out.add(c);
        out.addAll(found);
        return out;
    }

    public static void main(String[] a) throws Exception {
        Path sigsFile = Path.of(a[1]);
        List<String> sigs = new ArrayList<>();
        try (JarFile jar = new JarFile(a[0])) {
            if (jar.getJarEntry("viewpoint/Hooks.class") == null) { System.out.println("BAD   viewpoint.Hooks is not in the jar"); System.exit(1); }
            for (String cls : hookClasses(jar)) {
                var e = jar.getJarEntry(cls.replace('.', '/') + ".class");
                ClassModel cm = ClassFile.of().parse(jar.getInputStream(e).readAllBytes());
                for (MethodModel m : cm.methods())
                    if (m.flags().has(AccessFlag.PUBLIC) && m.flags().has(AccessFlag.STATIC) && !m.methodName().equalsString("<clinit>"))
                        sigs.add(cls + " " + m.methodName().stringValue() + " " + m.methodType().stringValue());
            }
        }
        List<String> old = Files.exists(sigsFile) ? Files.readAllLines(sigsFile) : List.of();
        Set<String> gone = new LinkedHashSet<>(old), added = new LinkedHashSet<>(sigs);
        gone.removeAll(sigs);
        added.removeAll(old);
        Files.write(sigsFile, sigs);
        for (String s : gone) System.out.println("gone  " + s);
        for (String s : added) System.out.println("new   " + s);

        // every hook has a decision: routed (RULES), hand-written (HAND) or with player 1 on purpose (STAY)
        String py = Files.readString(Path.of(a[2]));
        Set<String> routed = names(py, "RULES = {", "'([A-Za-z0-9_]+)'\\s*:");
        Set<String> hand = names(py, "HAND = {", "'([A-Za-z0-9_]+)'");
        Set<String> stay = names(py, "STAY = {", "'([A-Za-z0-9_]+)'");
        Set<String> present = new LinkedHashSet<>();
        for (String s : sigs) present.add(s.split(" ")[1]);
        int bad = 0;
        // the routing table goes by hook name alone, so a name in two hook classes would get one decision for both
        java.util.Map<String, String> owner = new java.util.HashMap<>();
        for (String s : sigs) {
            String[] p = s.split(" ");
            String other = owner.put(p[1], p[0]);
            if (other != null && !other.equals(p[0])) { bad++; System.out.println("BAD   hook name " + p[1] + " is in both " + other + " and " + p[0]); }
        }
        if (a.length > 3) bad += bodies(a[0], sigsFile.resolveSibling("hook_bodies.txt"), py, Path.of(a[3]), hand);
        for (String n : routed) if (!present.contains(n)) { bad++; System.out.println("BAD   routed hook " + n + " is gone"); }
        for (String n : hand) if (!present.contains(n)) { bad++; System.out.println("BAD   hand-written hook " + n + " is gone"); }
        // a routed or hand-written hook whose descriptor changed: its patch was written for the old one
        for (String s : gone) {
            String n = s.split(" ")[1];
            if ((routed.contains(n) || hand.contains(n)) && present.contains(n)) { bad++; System.out.println("BAD   hook " + n + " changed: was " + s.split(" ")[2]); }
        }
        for (String s : sigs) {
            String n = s.split(" ")[1];
            if (!routed.contains(n) && !hand.contains(n) && !stay.contains(n)) { bad++; System.out.println("DECIDE " + s + " (not in RULES, HAND or STAY)"); }
        }
        System.out.println("hooks: " + sigs.size() + ", routed: " + routed.size() + ", hand-written: " + hand.size()
                + ", stay with player 1: " + stay.size() + ", gone: " + gone.size() + ", new: " + added.size() + (bad > 0 ? ", BAD: " + bad : ""));
        if (bad > 0) System.exit(1);
    }

    /**
     * The calls inside the Viewpoint methods our patches depend on by more than a signature, kept in hook_bodies.txt as
     * "class name descriptor :: call call ...". Returns how many are missing from the jar or changed since the file was
     * written (the file is rewritten either way, so the run after a review passes).
     */
    static int bodies(String jarPath, Path file, String py, Path src, Set<String> hand) throws Exception {
        // hook name -> why: a rule that names the methods to run in her copy stands in for the hook's own body
        java.util.Map<String, String> hooks = new java.util.TreeMap<>();
        Matcher part = Pattern.compile("'([A-Za-z0-9_]+)'\\s*:\\s*'FWD:").matcher(py);
        while (part.find()) hooks.put(part.group(1), "partial forward");
        for (String h : hand) hooks.put(h, "hand-written");
        // class.method -> the source file of a hand-written @Patch on it (generated H_ files only route hooks)
        java.util.Map<String, String> targets = new java.util.TreeMap<>();
        int bad = 0;
        Pattern patch = Pattern.compile("@Patch\\(\\s*className\\s*=\\s*\"(viewpoint[A-Za-z0-9_.$]*)\"\\s*,\\s*methodName\\s*=\\s*\"([A-Za-z0-9_<>]+)\"");
        try (var files = Files.list(src)) {
            for (Path f : (Iterable<Path>) files.sorted()::iterator) {
                String name = f.getFileName().toString();
                if (!name.endsWith(".java")) continue;
                Matcher m = patch.matcher(Files.readString(f));
                while (m.find()) targets.merge(m.group(1) + " " + m.group(2), name, (x, y) -> x.startsWith("H_") ? y : x);
            }
        }
        List<String> lines = new ArrayList<>();
        try (JarFile jar = new JarFile(jarPath)) {
            for (var t : targets.entrySet()) {
                String[] cm = t.getKey().split(" ");
                var e = jar.getJarEntry(cm[0].replace('.', '/') + ".class");
                List<MethodModel> ms = new ArrayList<>();
                if (e != null)
                    for (MethodModel m : ClassFile.of().parse(jar.getInputStream(e).readAllBytes()).methods())
                        if (m.methodName().equalsString(cm[1])) ms.add(m);
                if (ms.isEmpty()) {
                    bad++;
                    System.out.println("BAD   " + t.getValue() + " patches " + cm[0] + "." + cm[1] + ", which this Viewpoint does not have"
                            + " (the game would log \"ERROR transforming\")");
                    continue;
                }
                boolean generated = t.getValue().startsWith("H_");
                if (generated && !hooks.containsKey(cm[1])) continue; // a plain routed hook: its signature is all we use
                for (MethodModel m : ms) lines.add(cm[0] + " " + cm[1] + " " + m.methodType().stringValue() + " :: " + calls(m));
            }
        }
        java.util.Map<String, String> old = new java.util.HashMap<>();
        if (Files.exists(file))
            for (String l : Files.readAllLines(file)) { int i = l.indexOf(" :: "); if (i > 0) old.put(l.substring(0, i), l.substring(i + 4)); }
        boolean first = old.isEmpty();
        for (String l : lines) {
            int i = l.indexOf(" :: ");
            String key = l.substring(0, i), was = old.remove(key);
            if (first || l.substring(i + 4).equals(was)) continue;
            bad++;
            System.out.println("BAD   " + key + " changed inside; a patch or partial rule of ours depends on it. Read it again, then rerun:");
            System.out.println("        was " + (was == null ? "(not recorded)" : was));
            System.out.println("        now " + l.substring(i + 4));
        }
        Files.write(file, lines);
        System.out.println("patch targets: " + targets.size() + " (all in this jar: " + (bad == 0 ? "yes" : "see BAD") + "), bodies watched: " + lines.size());
        return bad;
    }

    /** The methods a method calls, in order, without Viewpoint's own call counter. */
    static String calls(MethodModel m) {
        StringBuilder sb = new StringBuilder();
        m.code().ifPresent(code -> {
            for (var el : code) {
                if (el instanceof java.lang.classfile.instruction.InvokeInstruction inv) {
                    String c = inv.owner().asInternalName() + "." + inv.name().stringValue() + inv.type().stringValue();
                    if (c.startsWith("viewpoint/Compat.hit")) continue;
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(c);
                }
            }
        });
        return sb.length() == 0 ? "(no calls)" : sb.toString();
    }

    /** The quoted names inside the Python dict or set that starts with {@code start}. */
    static Set<String> names(String py, String start, String pattern) {
        Set<String> out = new LinkedHashSet<>();
        int i = py.indexOf(start);
        if (i < 0) return out;
        Matcher k = Pattern.compile(pattern).matcher(py.substring(i, py.indexOf("}", i))); // the values hold no braces
        while (k.find()) out.add(k.group(1));
        return out;
    }
}
