import java.util.*;
import java.util.zip.ZipFile;
import net.bytebuddy.jar.asm.*;

// Player 2's copy of Viewpoint is made by copy.Rewrite. These check what the rewrite does to the real Viewpoint jar:
//   - 1.3.3 stall fix: her IsoUpkeep calls the real Warmup.rendererReady() (it used to be forced false, so switching her
//     from isometric back to first person threw her world away);
//   - freeze fix (FirstWait): her FP and ViewHold switch through FirstWait.toggle2, ViewSwitch's own call is left alone,
//     and her Warmup asks FirstWait.mayPrepare2 instead of Onboarding.mayPrepare.
public class RewriteTest {
    static Set<String> calls(byte[] bytes) {
        Set<String> out = new TreeSet<>();
        new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) {
                        out.add(owner + "." + name);
                    }
                };
            }
        }, 0);
        return out;
    }

    static Set<String> rewritten(ZipFile jar, String cls) throws Exception {
        byte[] in = jar.getInputStream(jar.getEntry(cls + ".class")).readAllBytes();
        return calls(jp.viewpointsplit.copy.Rewrite.rewrite(in));
    }

    public static void main(String[] a) throws Exception {
        try (ZipFile jar = new ZipFile(a[0])) {
            Set<String> upkeep = rewritten(jar, "viewpoint/IsoUpkeep");
            T.check("her IsoUpkeep asks the real Warmup.rendererReady (isometric -> first person keeps her world)",
                    upkeep.contains("viewpoint/assets/Warmup.rendererReady"), null);
            for (String c : List.of("viewpoint/FP", "viewpoint/ViewHold")) {
                Set<String> s = rewritten(jar, c);
                T.check("her " + c + " switches through FirstWait.toggle2 (no blocking renderer start)",
                        s.contains("jp/viewpointsplit/view/FirstWait.toggle2") && !s.contains("viewpoint/ViewSwitch.toggle"), null);
            }
            Set<String> sw = rewritten(jar, "viewpoint/ViewSwitch");
            T.check("her ViewSwitch keeps its own toggle call", !sw.contains("jp/viewpointsplit/view/FirstWait.toggle2"), null);
            Set<String> warm = rewritten(jar, "viewpoint/assets/Warmup");
            T.check("her Warmup asks FirstWait.mayPrepare2 (renderer prepared ahead)",
                    warm.contains("jp/viewpointsplit/view/FirstWait.mayPrepare2") && !warm.contains("viewpoint/platform/Onboarding.mayPrepare"), null);
        }
        T.done("rewrite");
    }
}
