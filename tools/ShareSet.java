// Checks, from the bytecode alone, whether player 2's copy can share the classes in copy.ShareSets.SHARED (loaded
// parent-first) with player 1's, using the same rules as SecondLoader's audit and rewrite:
//   - a public member of a public shared class: called directly;
//   - any other member: the rewrite routes it through SharedAccess, which works unless the call site would have to
//     name a non-public shared class (the receiver of an instance call, or a type in the descriptor);
//   - a class constant (new, checkcast, instanceof, ldc, superclass) of a non-public shared class: unreachable.
// Each problem is sorted:
//   ERASE   a non-public shared class as the receiver or an argument: the rewrite names it Object in the
//           SharedAccess call site (SecondLoader.erased; rc2's PackGroups -> PackManifest$Bind accessors). Passes
//   CLASS   a class constant of a non-public shared class, or a member that gives one back: unreachable
//   CROSS   a shared member called with a viewpoint type that is not shared: each copy names its own class, so the
//           call throws LinkageError (a loader constraint)
//   BROKEN  an add-on calls a shared member that does not exist in this Viewpoint: broken in player 1's view too,
//           so it must not stop the sharing (the runtime audit treats it as unreachable today)
// ERASE sites are listed but pass: the rewrite handles them. Exit 1 on CLASS or CROSS.
// It also GENERATES that set: src/jp/viewpointsplit/copy/ShareSets.java is computed from SEEDS (below) and the jar,
// and the check fails when the file on disk is not what this jar gives (--write rewrites it).
//   java tools/ShareSet.java <Viewpoint.jar> <ShareSets.java> <Rewrite.java> [--write] [add-on jars...]
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.NewMultiArrayInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.classfile.instruction.NewReferenceArrayInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.lang.constant.ClassDesc;
import java.lang.reflect.AccessFlag;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ShareSet {
    static final Map<String, ClassModel> VP = new HashMap<>(); // internal name -> class, Viewpoint's jar
    static Set<String> shared, redirected;

    // What we WANT both copies to share: the registry of model packs and the loaded models themselves (the memory).
    // Everything else in the shared set follows from these two by the closure below, so a Viewpoint update that moves
    // pack code around changes the set here, not by hand (lesson L4: the hand-written list went stale on 0.1.7-rc2).
    // The seeds are the classes that OWN the shared state, each for a reason the bytecode cannot tell us:
    //   ModelPacks   the registry of packs and what each object binds to
    //   PackModels   the loaded models (and the queue of settled ones)
    //   PackLoads    drives each PackModel through its loading states; two of them would load every model twice
    //   PackManifest the parsed pack manifests the registry is built from
    //   PackArena, PackArt   the GPU buffers and textures themselves: the ~760 MiB this whole thing saves
    //   PackData     a model's parsed data. The closure does not find it on 0.1.7 (no descriptor hands it across), but
    //                it travels inside collections, which descriptors do not show, and every build tested in game
    //                shared it. Do not drop a seed because the closure "doesn't need it": a ClassCastException from a
    //                generic container only shows in game.
    // The closure then adds the types these hand across (PackBind, PackModel as of 0.1.7).
    static final List<String> SEEDS = List.of("viewpoint/packs/ModelPacks", "viewpoint/render/PackModels", "viewpoint/packs/PackLoads",
            "viewpoint/packs/PackManifest", "viewpoint/render/PackArena", "viewpoint/render/PackArt", "viewpoint/render/PackData");

    /**
     * The boundary the closure cannot judge: unshared Viewpoint classes WITH static state that shared code calls into.
     * Shared code runs in player 1's loader, so it reaches player 1's copy of such a class; if player 2's copy reads the
     * same class, it reads its own, separate statics. Whether that matters needs a look at the class (is it a cache
     * hint? a setting? the pack memory itself?), so each one is listed with a verdict in tools/share_boundary.txt and
     * a class that is new there fails the check until someone has read it. Returns "class :: members shared code uses".
     */
    static Map<String, String> boundary() {
        Map<String, Set<String>> used = new TreeMap<>();
        for (ClassModel cm : VP.values()) {
            String from = cm.thisClass().asInternalName();
            if (!isShared(from)) continue;
            for (MethodModel mm : cm.methods()) {
                if (mm.code().isEmpty()) continue;
                for (CodeElement e : mm.code().get()) {
                    MemberRefEntry m = e instanceof InvokeInstruction i && i.opcode().name().contains("STATIC") ? i.method()
                            : e instanceof FieldInstruction f && f.opcode().name().contains("STATIC") ? f.field() : null;
                    if (m == null) continue;
                    String owner = internal(m.owner().asInternalName());
                    String top = owner.indexOf('$') < 0 ? owner : owner.substring(0, owner.indexOf('$'));
                    if (!VP.containsKey(top) || isShared(top) || !hasState(top)) continue;
                    used.computeIfAbsent(top, k -> new TreeSet<>()).add(m.nameAndType().name().stringValue());
                }
            }
        }
        Map<String, String> out = new TreeMap<>();
        for (var e : used.entrySet()) out.put(e.getKey().replace('/', '.'), String.join(",", e.getValue()));
        return out;
    }

    /** Static fields that can hold state: anything but a final primitive or String (the class and its nested classes). */
    static boolean hasState(String top) {
        for (ClassModel cm : VP.values()) {
            String n = cm.thisClass().asInternalName();
            if (!n.equals(top) && !n.startsWith(top + "$")) continue;
            for (FieldModel f : cm.fields()) {
                if (!f.flags().has(AccessFlag.STATIC)) continue;
                String t = f.fieldType().stringValue();
                if (!f.flags().has(AccessFlag.FINAL) || !(t.length() == 1 || t.equals("Ljava/lang/String;"))) return true;
            }
        }
        return false;
    }

    /** Compare the boundary with the reviewed file ("class :: members :: verdict"); with write, add what is new as TODO. */
    static int boundaryCheck(Path file, boolean write) throws Exception {
        Map<String, String> now = boundary();
        Map<String, String[]> reviewed = new TreeMap<>();
        List<String> header = new ArrayList<>();
        if (Files.exists(file))
            for (String l : Files.readAllLines(file)) {
                if (l.startsWith("#") || l.isBlank()) { header.add(l); continue; }
                String[] p = l.split(" :: ", 3);
                if (p.length == 3) reviewed.put(p[0], p);
            }
        int bad = 0;
        List<String> lines = new ArrayList<>(header);
        for (var e : now.entrySet()) {
            String[] r = reviewed.get(e.getKey());
            String verdict = r == null ? "TODO read this class: does player 2's copy need the state shared code puts there?" : r[2];
            if (r == null || !r[1].equals(e.getValue()) || verdict.startsWith("TODO")) {
                bad++;
                System.out.println("REVIEW " + e.getKey() + ": shared code uses its " + e.getValue() + (r == null ? " (new)" : r[1].equals(e.getValue()) ? " (verdict still TODO)" : " (was " + r[1] + ")")
                        + "; write a verdict in " + file.getFileName());
                if (r != null && !r[1].equals(e.getValue()) && !verdict.startsWith("TODO")) verdict = "TODO members changed; was: " + verdict;
            }
            lines.add(e.getKey() + " :: " + e.getValue() + " :: " + verdict);
        }
        if (write) Files.write(file, lines);
        return bad;
    }

    /**
     * The closed set: start from SEEDS; whenever a class outside the set uses a member of a class inside it, every
     * Viewpoint type in that member's descriptor must be inside too (the two copies would otherwise each name their
     * own class there, a LinkageError). Members the rewrite redirects (REDIRECTED) and bodies it empties (STUBS) do
     * not count: that is how a type is deliberately kept per copy (PackTexture).
     */
    static Set<String> closure(Set<String> stubs) {
        Set<String> set = new TreeSet<>(SEEDS);
        for (boolean grew = true; grew; ) {
            grew = false;
            shared = set;
            for (ClassModel cm : List.copyOf(VP.values())) {
                String from = cm.thisClass().asInternalName();
                if (isShared(from)) continue;
                for (MethodModel mm : cm.methods()) {
                    Optional<CodeModel> code = mm.code();
                    if (code.isEmpty() || stubs.contains(from + "." + mm.methodName().stringValue())) continue;
                    for (CodeElement e : code.get()) {
                        MemberRefEntry m = e instanceof InvokeInstruction i ? i.method() : e instanceof FieldInstruction f ? f.field() : null;
                        if (m == null) continue;
                        String owner = internal(m.owner().asInternalName());
                        if (!isShared(owner) || redirected.contains(owner + "." + m.nameAndType().name().stringValue())) continue;
                        for (String t : viewpointTypes(m.nameAndType().type().stringValue())) {
                            String top = t.indexOf('$') < 0 ? t : t.substring(0, t.indexOf('$'));
                            if (VP.containsKey(top) && set.add(top)) grew = true;
                        }
                    }
                }
            }
        }
        return set;
    }

    static String source(Set<String> set, String jarName) {
        StringBuilder sb = new StringBuilder("// Generated by tools/ShareSet.java from Viewpoint's bytecode (tools/check.sh; REGEN=1 rewrites it). Do not edit by hand.\n"
                + "package jp.viewpointsplit.copy;\n\n"
                + "// The Viewpoint classes player 2's copy shares with player 1's instead of copying (see Packs for why). Closed\n"
                + "// over tools/ShareSet.java's SEEDS: no class outside the set hands one of its own Viewpoint types to a class\n"
                + "// inside it. SecondLoader still audits this at start, against the Viewpoint and add-ons actually loaded.\n"
                + "public final class ShareSets {\n    private ShareSets() {}\n\n    public static final java.util.Set<String> SHARED = java.util.Set.of(\n");
        int i = 0;
        for (String c : set) sb.append("            \"").append(c.replace('/', '.')).append(++i < set.size() ? "\",\n" : "\");\n");
        return sb.append("}\n").toString();
    }

    public static void main(String[] a) throws Exception {
        // java tools/ShareSet.java <Viewpoint.jar> <ShareSets.java> <Rewrite.java> [--write] [add-on jars...]
        readJar(a[0], VP);
        Path setFile = Path.of(a[1]);
        String rewriteSource = Files.readString(Path.of(a[2]));
        Set<String> stubs = names(rewriteSource, "Set<String> STUBS = "); // bodies player 2's copy never runs
        redirected = names(rewriteSource, "Set<String> REDIRECTED = "); // shared calls the rewrite sends to copy.Packs
        int rest = 3;
        boolean write = a.length > 3 && a[3].equals("--write");
        if (write) rest++;
        Set<String> computed = closure(stubs);
        String want = source(computed, a[0]);
        Set<String> onFile = Files.exists(setFile) ? seeds(Files.readString(setFile)) : Set.of();
        boolean drift = !onFile.equals(computed);
        if (drift) {
            Set<String> plus = new TreeSet<>(computed), minus = new TreeSet<>(onFile);
            plus.removeAll(onFile);
            minus.removeAll(computed);
            System.out.println((write ? "note  " : "BAD   ") + "the shared set for this Viewpoint differs from " + setFile.getFileName()
                    + ": to add " + plus + ", to drop " + minus + (write ? " (rewritten)" : " (REGEN=1 tools/check.sh rewrites it; read the change first)"));
        }
        if (write && (drift || !Files.exists(setFile) || !Files.readString(setFile).equals(want))) Files.writeString(setFile, want);
        shared = computed;
        Map<String, ClassModel> addons = new HashMap<>();
        for (int i = rest; i < a.length; i++) readJar(a[i], addons);

        Map<String, Set<String>> found = new TreeMap<>();
        for (String k : List.of("ERASE", "CLASS", "CROSS", "BROKEN")) found.put(k, new TreeSet<>());
        int direct = 0, routed = 0;
        List<ClassModel> scan = new ArrayList<>();
        for (ClassModel cm : VP.values()) if (!isShared(cm.thisClass().asInternalName())) scan.add(cm);
        scan.addAll(addons.values());
        for (ClassModel cm : scan) {
            String from = cm.thisClass().asInternalName();
            boolean addon = addons.containsKey(from);
            cm.superclass().ifPresent(s -> classConstant(from, s.asInternalName(), found));
            for (ClassEntry i : cm.interfaces()) classConstant(from, i.asInternalName(), found);
            for (MethodModel mm : cm.methods()) {
                Optional<CodeModel> code = mm.code();
                if (code.isEmpty() || (!addon && stubs.contains(from + "." + mm.methodName().stringValue()))) continue;
                for (CodeElement e : code.get()) {
                    switch (e) {
                        case InvokeInstruction ins -> { int r = member(from, ins.method(), ins.opcode().name(), addon, found); if (r == 1) direct++; else if (r == 2) routed++; }
                        case FieldInstruction ins -> { int r = member(from, ins.field(), ins.opcode().name(), addon, found); if (r == 1) direct++; else if (r == 2) routed++; }
                        case NewObjectInstruction ins -> classConstant(from, ins.className().asInternalName(), found);
                        case NewReferenceArrayInstruction ins -> classConstant(from, ins.componentType().asInternalName(), found);
                        case NewMultiArrayInstruction ins -> classConstant(from, ins.arrayType().asInternalName(), found);
                        case TypeCheckInstruction ins -> classConstant(from, ins.type().asInternalName(), found);
                        case ConstantInstruction ins when ins.constantValue() instanceof ClassDesc cd && !cd.isPrimitive() ->
                                classConstant(from, internal(cd.descriptorString()), found);
                        default -> { }
                    }
                }
            }
        }
        for (var e : found.entrySet()) for (String s : e.getValue()) System.out.println(String.format("%-6s ", e.getKey()) + s);
        int erase = found.get("ERASE").size(), cls = found.get("CLASS").size(), cross = found.get("CROSS").size();
        System.out.println("shared: " + shared.size() + " classes; calls from outside: " + direct + " direct, " + routed
                + " through SharedAccess (" + erase + " of them erased); CLASS: " + cls + ", CROSS: " + cross
                + ", BROKEN (not blocking): " + found.get("BROKEN").size());
        int review = boundaryCheck(Path.of("tools/share_boundary.txt"), write);
        if (cls > 0 || cross > 0 || (drift && !write) || review > 0) System.exit(1);
    }

    /** 0 not shared, 1 direct, 2 through SharedAccess, 3 a problem (recorded). */
    static int member(String from, MemberRefEntry m, String opcode, boolean addon, Map<String, Set<String>> found) {
        boolean instance = !opcode.contains("STATIC");
        String owner = internal(m.owner().asInternalName());
        if (!isShared(owner)) return 0;
        String name = m.nameAndType().name().stringValue(), desc = m.nameAndType().type().stringValue();
        if (!addon && redirected.contains(owner + "." + name)) return 2;
        String what = from + " -> " + owner + "." + name + desc;
        Optional<Boolean> pub = memberPublic(owner, name, desc);
        if (pub.isEmpty()) { found.get(addon ? "BROKEN" : "CROSS").add(what + (addon ? "" : " (missing in this jar)")); return 3; }
        for (String t : viewpointTypes(desc))
            if (!isShared(t)) { found.get("CROSS").add(what + " takes " + t); return 3; }
        if (pub.get() && isPublic(owner)) return 1;
        if (name.startsWith("<")) { found.get("CLASS").add(what + " (non-public constructor)"); return 3; }
        // SecondLoader names non-public shared classes Object in the call site's parameters (receiver included); a
        // result of such a class it cannot erase, since the caller's code expects that class back
        boolean field = opcode.startsWith("GET") || opcode.startsWith("PUT");
        String result = field ? desc : desc.substring(desc.indexOf(')') + 1);
        boolean getter = !opcode.startsWith("PUT");
        for (String t : viewpointTypes(result)) if (getter && !isPublic(t)) { found.get("CLASS").add(what + " (gives back non-public " + t + ")"); return 3; }
        boolean hiddenType = instance && !isPublic(owner);
        for (String t : viewpointTypes(field ? (getter ? "" : desc) : desc.substring(0, desc.indexOf(')') + 1))) if (!isPublic(t)) hiddenType = true;
        if (hiddenType) { found.get("ERASE").add(what); return 2; }
        return 2;
    }

    static void classConstant(String from, String ref, Map<String, Set<String>> found) {
        if (isShared(ref) && !isPublic(ref)) found.get("CLASS").add(from + " -> class " + ref);
    }

    static boolean isShared(String internal) {
        int d = internal.indexOf('$');
        return shared.contains(d < 0 ? internal : internal.substring(0, d));
    }

    static String internal(String n) {
        while (n.startsWith("[")) n = n.substring(1);
        if (n.startsWith("L") && n.endsWith(";")) n = n.substring(1, n.length() - 1);
        return n;
    }

    static Set<String> seeds(String src) {
        Set<String> out = new TreeSet<>();
        for (String s : names(src, "Set<String> SHARED = ")) out.add(s.replace('.', '/'));
        return out;
    }

    /** The string literals of the Set.of(...) that follows {@code start} in a source file. */
    static Set<String> names(String src, String start) {
        int i = src.indexOf(start);
        Set<String> out = new TreeSet<>();
        if (i < 0) return out;
        Matcher m = Pattern.compile("\"([a-zA-Z0-9_./$]+)\"").matcher(src.substring(i, src.indexOf(");", i)));
        while (m.find()) out.add(m.group(1));
        return out;
    }

    static void readJar(String path, Map<String, ClassModel> into) throws Exception {
        try (JarFile jar = new JarFile(path)) {
            for (var e : Collections.list(jar.entries())) {
                String n = e.getName();
                if (!n.endsWith(".class") || n.startsWith("META-INF/") || n.equals("module-info.class")) continue;
                ClassModel cm = ClassFile.of().parse(jar.getInputStream(e).readAllBytes());
                into.putIfAbsent(cm.thisClass().asInternalName(), cm);
            }
        }
    }

    static boolean isPublic(String internal) {
        ClassModel cm = VP.get(internal);
        return cm == null || cm.flags().has(AccessFlag.PUBLIC); // outside the jar: JDK or game, not ours to judge
    }

    static Set<String> viewpointTypes(String desc) {
        Set<String> out = new HashSet<>();
        Matcher m = Pattern.compile("L(viewpoint/[^;]+);").matcher(desc);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    /** Whether the member is public, looking up through Viewpoint superclasses and interfaces; empty if it does not exist. */
    static Optional<Boolean> memberPublic(String owner, String name, String desc) {
        for (String c = owner; c != null; ) {
            ClassModel cm = VP.get(c);
            if (cm == null) return Optional.of(true); // a JDK or game superclass (Record, Object): its members
            for (MethodModel mm : cm.methods())
                if (mm.methodName().equalsString(name) && mm.methodType().equalsString(desc)) return Optional.of(mm.flags().has(AccessFlag.PUBLIC));
            for (FieldModel fm : cm.fields())
                if (fm.fieldName().equalsString(name) && fm.fieldType().equalsString(desc)) return Optional.of(fm.flags().has(AccessFlag.PUBLIC));
            if (name.equals("<init>")) return Optional.empty();
            for (ClassEntry i : cm.interfaces()) {
                if (!VP.containsKey(i.asInternalName())) continue;
                Optional<Boolean> r = memberPublic(i.asInternalName(), name, desc);
                if (r.isPresent()) return r;
            }
            c = cm.superclass().map(ClassEntry::asInternalName).orElse(null);
        }
        return Optional.empty();
    }
}
