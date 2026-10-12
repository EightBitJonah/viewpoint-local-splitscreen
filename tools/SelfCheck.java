package jp.viewpointsplit;

import java.net.URL;
import java.util.Arrays;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

// Offline check, no game needed: rewrite every class in Viewpoint.jar through SecondLoader and make the JVM verify
// the ones that changed. Run via tools/selfcheck.sh. Fails on any VerifyError or a missing FP gate rewrite.
public final class SelfCheck {
    public static void main(String[] args) throws Exception {
        String jarPath = args[0];
        int changed = 0, verified = 0, bad = 0;
        SecondLoader loader = new SecondLoader(new java.io.File(jarPath).toURI().toURL(), SelfCheck.class.getClassLoader());
        try (JarFile jar = new JarFile(jarPath)) {
            for (JarEntry e : java.util.Collections.list(jar.entries())) {
                String n = e.getName();
                if (!n.startsWith("viewpoint/") || !n.endsWith(".class")) continue;
                byte[] in = jar.getInputStream(e).readAllBytes();
                if (Arrays.equals(in, SecondLoader.rewrite(in))) continue;
                changed++;
                String cls = n.substring(0, n.length() - 6).replace('/', '.');
                try {
                    // Linking verifies the bytecode before static init; init itself may fail without a running game.
                    Class.forName(cls, true, loader);
                    verified++;
                } catch (VerifyError | ClassFormatError ve) {
                    bad++;
                    System.out.println("BAD   " + cls + ": " + ve);
                } catch (Throwable t) {
                    if (t instanceof ExceptionInInitializerError || t instanceof NoClassDefFoundError || t instanceof UnsatisfiedLinkError)
                        verified++; // got past verification, then needed the live game
                    else { bad++; System.out.println("BAD   " + cls + ": " + t); }
                }
            }
            byte[] fp = SecondLoader.rewrite(jar.getInputStream(jar.getEntry("viewpoint/FP.class")).readAllBytes());
            if (!gateRewritten(fp)) { bad++; System.out.println("BAD   FP.renderWorld player-index gate was not rewritten"); }
        }
        System.out.println("rewritten classes: " + changed + ", passed verification: " + verified + ", failures: " + bad);
        System.exit(bad == 0 && changed > 0 ? 0 : 1);
    }

    // The stock gate is "iload_1; ifeq"; the rewrite must turn it into "iload_1; iconst_1; if_icmpeq".
    static boolean gateRewritten(byte[] b) {
        for (int i = 0; i + 2 < b.length; i++)
            if ((b[i] & 0xff) == 0x1b && (b[i + 1] & 0xff) == 0x04 && (b[i + 2] & 0xff) == 0x9f) return true;
        return false;
    }
}
