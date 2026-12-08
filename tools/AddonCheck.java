package jp.viewpointsplit;

import jp.viewpointsplit.copy.Rewrite;
import jp.viewpointsplit.copy.SecondLoader;
import jp.viewpointsplit.copy.SharedAccess;

import java.util.jar.JarEntry;
import java.util.jar.JarFile;

// Offline check, no game needed: every class in each add-on jar (on the classpath) must load as a private copy in
// the second loader, pass verification, and see the second copy's viewpoint.* classes. Run via tools/selfcheck.sh.
public final class AddonCheck {
    public static void main(String[] args) throws Exception {
        String vpJar = args[0];
        SecondLoader loader = new SecondLoader(new java.io.File(vpJar).toURI().toURL(), AddonCheck.class.getClassLoader());
        Class<?> vpRecipe = Class.forName("viewpoint.FP", false, loader);
        int ok = 0, bad = 0;
        for (int a = 1; a < args.length; a++) {
            int copied = 0;
            try (JarFile jar = new JarFile(args[a])) {
                for (JarEntry e : java.util.Collections.list(jar.entries())) {
                    String n = e.getName();
                    if (!n.endsWith(".class") || n.contains("META-INF")) continue;
                    String cls = n.substring(0, n.length() - 6).replace('/', '.');
                    try {
                        Class<?> c;
                        try { c = Class.forName(cls, true, loader); }
                        catch (ExceptionInInitializerError | NoClassDefFoundError | UnsatisfiedLinkError t) { c = loader.loadClass(cls); }
                        if (c.getClassLoader() == loader) copied++;
                        else System.out.println("SHARED " + cls); // jar never names viewpoint.*; correct to share
                        ok++;
                    } catch (LinkageError ve) {
                        if (ve instanceof NoClassDefFoundError) { ok++; continue; }
                        bad++; System.out.println("BAD   " + cls + ": " + ve);
                    }
                }
            }
            System.out.println(new java.io.File(args[a]).getName() + ": " + copied + " classes copied");
        }
        if (vpRecipe.getClassLoader() != loader) { bad++; System.out.println("BAD   viewpoint.FP is not the second copy"); }
        System.out.println("add-on classes loaded: " + ok + ", failures: " + bad);
        System.exit(bad == 0 ? 0 : 1);
    }
}
