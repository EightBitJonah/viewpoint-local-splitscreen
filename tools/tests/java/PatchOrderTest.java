import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.bytebuddy.jar.asm.*;

// Start-up order of our patches on Viewpoint's own classes (2026-12-05 regression, 1.3.3): a patch on viewpoint.FP made
// ZombieBuddy retransform FP at start-up, and FP's static initializer creates player 1's viewpoint.core.SplitScreen,
// which then never got Patch_OnePlayer: Viewpoint refused first person for player 1 whenever player 2 was in.
// Rule checked here, on our real jar and Viewpoint's real jar: no class we patch has a static initializer that loads
// (new, static call or static field of) another class we patch. Also: SplitScreen.count is still patched.
public class PatchOrderTest {
    static Map<String, String> targets(ZipFile ours) throws Exception {
        Map<String, String> out = new TreeMap<>(); // target class (internal name) -> our patch class
        for (ZipEntry e : Collections.list(ours.entries())) {
            if (!e.getName().endsWith(".class")) continue;
            String patch = e.getName();
            new ClassReader(ours.getInputStream(e).readAllBytes()).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                    if (!desc.equals("Lme/zed_0xff/zombie_buddy/Patch;")) return null;
                    return new AnnotationVisitor(Opcodes.ASM9) {
                        @Override public void visit(String name, Object value) {
                            if (name.equals("className")) out.put(((String) value).replace('.', '/'), patch);
                        }
                    };
                }
            }, ClassReader.SKIP_CODE);
        }
        return out;
    }

    static Set<String> clinitLoads(byte[] cls) {
        Set<String> out = new TreeSet<>();
        new ClassReader(cls).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                if (!n.equals("<clinit>")) return null;
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override public void visitTypeInsn(int op, String type) { if (op == Opcodes.NEW) out.add(type); }
                    @Override public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) { if (op == Opcodes.INVOKESTATIC) out.add(owner); }
                    @Override public void visitFieldInsn(int op, String owner, String name, String desc) { if (op == Opcodes.GETSTATIC || op == Opcodes.PUTSTATIC) out.add(owner); }
                };
            }
        }, 0);
        return out;
    }

    public static void main(String[] a) throws Exception {
        try (ZipFile ours = new ZipFile(a[0]); ZipFile vp = new ZipFile(a[1])) {
            Map<String, String> t = targets(ours);
            T.check("player 1's SplitScreen.count is still patched (Patch_OnePlayer)", t.containsKey("viewpoint/core/SplitScreen"), null);
            List<String> bad = new ArrayList<>();
            int checked = 0;
            for (String target : t.keySet()) {
                if (!target.startsWith("viewpoint/")) continue;
                ZipEntry e = vp.getEntry(target + ".class");
                if (e == null) continue; // check.sh reports missing targets
                checked++;
                for (String loads : clinitLoads(vp.getInputStream(e).readAllBytes()))
                    if (!loads.equals(target) && t.containsKey(loads)) bad.add(target + " (" + t.get(target) + ") loads " + loads + " in its static initializer");
            }
            T.check("no patched Viewpoint class loads another patched class while it starts (" + checked + " checked)", bad.isEmpty(), bad.isEmpty() ? null : String.join("; ", bad));
        }
        T.done("patch order");
    }
}
