import net.bytebuddy.ByteBuddy;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.dynamic.ClassFileLocator;
import net.bytebuddy.pool.TypePool;
import static net.bytebuddy.matcher.ElementMatchers.named;

// Lesson L15 rests on one fact about ZombieBuddy, which applies @Patch classes with ByteBuddy's Advice.to (inlined):
// a class literal written in advice resolves in the class the advice was INLINED into, not in the patch class. So
// "viewpoint.Hooks.class" in a generated patch is player 1's Hooks in his copy and hers in hers (core.Split.herClass).
// If ByteBuddy ever stopped inlining, every patch would think it sits in player 1's copy; this check fails first.
public class AdviceSiteTest {
    public static class Rec { public static Class<?> seen; }
    public static class Site { @Advice.OnMethodExit public static void exit() { Rec.seen = t.T.class; } }

    public static void main(String[] a) throws Exception {
        ClassFileLocator loc = ClassFileLocator.ForClassLoader.of(AdviceSiteTest.class.getClassLoader());
        byte[] patched = new ByteBuddy().redefine(TypePool.Default.of(loc).describe("t.T").resolve(), loc)
                .visit(Advice.to(Site.class).on(named("m"))).make().getBytes();
        ClassLoader second = new ClassLoader(AdviceSiteTest.class.getClassLoader()) { // child-first for t.*, like SecondLoader
            protected Class<?> loadClass(String n, boolean r) throws ClassNotFoundException {
                if (!n.equals("t.T")) return super.loadClass(n, r);
                synchronized (this) { Class<?> c = findLoadedClass(n); return c != null ? c : defineClass(n, patched, 0, patched.length); }
            }
        };
        Class<?> her = second.loadClass("t.T");
        her.getMethod("m").invoke(null);
        if (Rec.seen != her) { System.out.println("BAD   a class literal in inlined advice did not resolve in the copy it was inlined into"); System.exit(1); }
        System.out.println("ok    a class literal in inlined advice resolves in the copy it was inlined into (Split.herClass)");
    }
}
