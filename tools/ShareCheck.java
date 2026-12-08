// Offline check of the shared model packs (SecondLoader.SHARED): runs the same check the game runs before sharing them
// over Viewpoint.jar and the add-on jars, then binds every SharedAccess call site in player 2's rewritten classes.
// Run via tools/selfcheck.sh. Fails if the packs would not be shared or a call site does not bind.
package jp.viewpointsplit;

import jp.viewpointsplit.copy.Rewrite;
import jp.viewpointsplit.copy.SecondLoader;
import jp.viewpointsplit.copy.SharedAccess;

import java.net.URL;
import java.net.URLClassLoader;

public class ShareCheck {
    public static void main(String[] a) throws Throwable {
        String[] addons = java.util.Arrays.copyOfRange(a, 1, a.length);
        // what ZombieBuddy would have loaded: Viewpoint and every add-on
        java.lang.reflect.Field known = Class.forName("me.zed_0xff.zombie_buddy.Loader").getDeclaredField("g_known_jars");
        known.setAccessible(true);
        @SuppressWarnings("unchecked") java.util.Set<Object> set = (java.util.Set<Object>) known.get(null);
        set.add(java.nio.file.Path.of(a[0]));
        java.util.List<URL> urls = new java.util.ArrayList<>(java.util.List.of(new java.io.File(a[0]).toURI().toURL()));
        for (String j : addons) { set.add(java.nio.file.Path.of(j)); urls.add(new java.io.File(j).toURI().toURL()); }
        URL vp = new java.io.File(a[0]).toURI().toURL();
        SecondLoader second = new SecondLoader(vp, new URLClassLoader(urls.toArray(new URL[0]), ShareCheck.class.getClassLoader()));
        System.out.println("sharesPacks=" + second.sharesPacks());
        if (!second.sharesPacks()) { System.out.println("BAD   model packs would not be shared (see above)"); System.exit(1); }
        // bind every SharedAccess call site in every rewritten Viewpoint class, as the game would on first use
        int sites = 0, bad = 0;
        java.util.Set<String> targets = new java.util.TreeSet<>(); // calls into this mod, shared-pack rewrites included
        try (java.util.jar.JarFile jar = new java.util.jar.JarFile(a[0])) {
            for (var e : java.util.Collections.list(jar.entries())) {
                String n = e.getName();
                if (!n.startsWith("viewpoint/") || !n.endsWith(".class")) continue;
                String cls = n.substring(0, n.length() - 6).replace('/', '.');
                if (second.shared(cls)) continue;
                byte[] out = Rewrite.rewrite(jar.getInputStream(e).readAllBytes(), second);
                SelfCheck.collectTargets(out, targets);
                java.util.List<Object[]> found = new java.util.ArrayList<>();
                new net.bytebuddy.jar.asm.ClassReader(out).accept(new net.bytebuddy.jar.asm.ClassVisitor(net.bytebuddy.jar.asm.Opcodes.ASM9) {
                    @Override public net.bytebuddy.jar.asm.MethodVisitor visitMethod(int ac, String nm, String d, String s, String[] ex) {
                        return new net.bytebuddy.jar.asm.MethodVisitor(net.bytebuddy.jar.asm.Opcodes.ASM9) {
                            @Override public void visitInvokeDynamicInsn(String name, String desc, net.bytebuddy.jar.asm.Handle bsm, Object... args) {
                                if (bsm.getOwner().equals("jp/viewpointsplit/copy/SharedAccess")) found.add(new Object[] { name, desc, bsm.getName(), args });
                            }
                        };
                    }
                }, 0);
                if (found.isEmpty()) continue;
                Class<?> copied = Class.forName(cls, false, second);
                var lookup = java.lang.invoke.MethodHandles.privateLookupIn(copied, java.lang.invoke.MethodHandles.lookup());
                for (Object[] f : found) {
                    sites++;
                    try {
                        var type = java.lang.invoke.MethodType.fromMethodDescriptorString((String) f[1], second);
                        Object[] args = (Object[]) f[3];
                        if (f[2].equals("bootstrap")) SharedAccess.bootstrap(lookup, (String) f[0], type, (Integer) args[0], (String) args[1]);
                        else if (f[2].equals("erased")) SharedAccess.erased(lookup, (String) f[0], type, (Integer) args[0], (String) args[1], (String) args[2]);
                        else {
                            var sam = java.lang.invoke.MethodType.fromMethodDescriptorString(((net.bytebuddy.jar.asm.Type) args[0]).getDescriptor(), second);
                            var inst = java.lang.invoke.MethodType.fromMethodDescriptorString(((net.bytebuddy.jar.asm.Type) args[5]).getDescriptor(), second);
                            SharedAccess.lambda(lookup, (String) f[0], type, sam, (Integer) args[1], (String) args[2], (String) args[3], (String) args[4], inst);
                        }
                        if (Boolean.getBoolean("verbose")) System.out.println("ok   " + cls + " " + f[2] + " " + f[0] + f[1]);
                    } catch (Throwable t) { bad++; System.out.println("BAD  " + cls + " " + f[0] + f[1] + ": " + t); }
                }
            }
        }
        bad += SelfCheck.verifyTargets(targets);
        System.out.println("shared model packs: call sites bound " + (sites - bad) + " of " + sites);
        if (bad > 0) System.exit(1);
    }
}
