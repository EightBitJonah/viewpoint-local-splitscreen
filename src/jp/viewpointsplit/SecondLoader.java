package jp.viewpointsplit;

import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;

import net.bytebuddy.jar.asm.ClassReader;
import net.bytebuddy.jar.asm.ClassVisitor;
import net.bytebuddy.jar.asm.ClassWriter;
import net.bytebuddy.jar.asm.Label;
import net.bytebuddy.jar.asm.MethodVisitor;
import net.bytebuddy.jar.asm.Opcodes;

// Loads a private copy of Viewpoint's own classes (child-first), so every static is separate from player 1's copy.
// Viewpoint add-ons (other Java mods built against Viewpoint) get a private copy too: their patches are inlined into
// the second copy's viewpoint.* classes, and calling the shared add-on from there fails with a LinkageError because
// its signatures name player 1's viewpoint.* classes.
// While loading, it rewrites the few spots that assume "the local player is player 0".
final class SecondLoader extends URLClassLoader {
    static final String ROUTER = "jp/viewpointsplit/Router";

    // Add-on jars copied so far (whole jars, so a package never splits across loaders), and the packages they hold.
    // A jar is copied when it names viewpoint.* or a package of a jar already copied (add-ons of add-ons, e.g. BloodFXAddon).
    private final java.util.Set<String> copiedJars = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.Set<String> copiedPackages = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.Map<String, Integer> sharedJars = new java.util.concurrent.ConcurrentHashMap<>(); // jar -> packages known when it was judged

    SecondLoader(URL jar, ClassLoader parent) {
        super(new URL[] { jar }, parent);
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        URL addon = name.startsWith("viewpoint.") ? null : addonClass(name);
        if (addon == null && !name.startsWith("viewpoint.")) return super.loadClass(name, resolve);
        synchronized (getClassLoadingLock(name)) {
            Class<?> c = findLoadedClass(name);
            if (c == null) c = addon != null ? define(name, addon) : findClass(name);
            if (resolve) resolveClass(c);
            return c;
        }
    }

    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        URL url = findResource(name.replace('.', '/') + ".class");
        // An add-on may put a class into Viewpoint's own packages (Grassier Grass: viewpoint.render.GrassierGrassFloors).
        // It is not in Viewpoint's jar, so it comes from that add-on's jar, copied like the add-on's other classes.
        if (url == null && name.startsWith("viewpoint.")) url = addonClass(name);
        if (url == null) throw new ClassNotFoundException(name);
        return define(name, url);
    }

    private Class<?> define(String name, URL url) throws ClassNotFoundException {
        try (InputStream in = url.openStream()) {
            byte[] b = rewrite(in.readAllBytes());
            return defineClass(name, b, 0, b.length);
        } catch (java.io.IOException e) {
            throw new ClassNotFoundException(name, e);
        }
    }

    /** The class file URL if {@code name} belongs to a Viewpoint add-on jar, else null (load it shared). */
    private URL addonClass(String name) {
        if (name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("jdk.") || name.startsWith("sun.")
                || name.startsWith("zombie.") || name.startsWith("jp.viewpointsplit.") || name.startsWith("me.zed_0xff.")
                || name.startsWith("net.bytebuddy.")) return null;
        URL u = getParent().getResource(name.replace('.', '/') + ".class");
        if (u == null || !"jar".equals(u.getProtocol())) return null;
        String s = u.toString();
        int bang = s.indexOf("!/");
        if (bang < 0) return null;
        String jar = s.substring(0, bang);
        if (!(jar.contains("/workshop/content/") || jar.contains("/Zomboid/mods/") || jar.contains("/Zomboid/Workshop/"))
                || jar.endsWith("/ZombieBuddy.jar") || jar.endsWith("/ViewpointSplit.jar")) return null;
        if (copiedJars.contains(jar)) return u;
        synchronized (copiedJars) {
            if (copiedJars.contains(jar)) return u;
            Integer judged = sharedJars.get(jar);
            if (judged != null && judged == copiedPackages.size()) return null;
            if (!addonJar(jar)) { sharedJars.put(jar, copiedPackages.size()); return null; }
            copiedJars.add(jar);
            return u;
        }
    }

    private boolean addonJar(String jarUrl) {
        try {
            java.net.JarURLConnection c = (java.net.JarURLConnection) new URL(jarUrl + "!/").openConnection();
            c.setUseCaches(false);
            try (java.util.jar.JarFile jf = c.getJarFile()) {
                java.util.Set<String> packages = new java.util.HashSet<>();
                String[][] also = prefixes(copiedPackages);
                boolean uses = false;
                for (java.util.jar.JarEntry e : java.util.Collections.list(jf.entries())) {
                    String n = e.getName();
                    if (!n.endsWith(".class") || n.startsWith("META-INF/")) continue;
                    if (n.indexOf('/') > 0) packages.add(n.substring(0, n.lastIndexOf('/')));
                    if (!uses) try (InputStream in = jf.getInputStream(e)) { uses = refs(in.readAllBytes(), also); }
                }
                if (!uses) return false;
                copiedPackages.addAll(packages);
                Router.log("second copy of add-on " + jarUrl.substring(jarUrl.lastIndexOf('/') + 1));
                return true;
            }
        } catch (Exception e) {
            Router.log("could not scan " + jarUrl + ": " + e);
            return false;
        }
    }

    /** For each package (internal form): {"p/", "Lp/", "p."}, the three spellings refs looks for, built once a scan. */
    static String[][] prefixes(java.util.Set<String> packages) {
        return packages.stream().map(p -> new String[] { p + "/", "L" + p + "/", p.replace('/', '.') + "." }).toArray(String[][]::new);
    }

    // Any constant naming viewpoint.* (or one of {@code also}, from prefixes): class and type references, and the
    // plain strings that reflection-based add-ons and @Patch(className = "viewpoint...") use.
    static boolean refs(byte[] b, String[][] also) {
        ClassReader r = new ClassReader(b);
        for (int i = 1; i < r.getItemCount(); i++) {
            int off = r.getItem(i);
            if (off == 0 || b[off - 1] != 1) continue; // CONSTANT_Utf8: u2 length, then the bytes
            int len = ((b[off] & 0xff) << 8) | (b[off + 1] & 0xff);
            String t = new String(b, off + 2, len, java.nio.charset.StandardCharsets.ISO_8859_1); // ASCII is enough here
            if (t.startsWith("viewpoint/") || t.startsWith("viewpoint.") || t.contains("Lviewpoint/")) return true;
            for (String[] p : also) if (t.startsWith(p[0]) || t.contains(p[1]) || t.startsWith(p[2])) return true;
        }
        return false;
    }

    // Resources (shaders, textures, tables) come from the jar too, child-first, so packs resolve identically.
    @Override
    public URL getResource(String name) {
        URL u = name.startsWith("viewpoint/") ? findResource(name) : null;
        return u != null ? u : super.getResource(name);
    }

    static byte[] rewrite(byte[] in) {
        ClassReader r = new ClassReader(in);
        ClassWriter w = new ClassWriter(r, 0); // only same-size-stack swaps below, so no frame recomputation needed
        r.accept(new ClassVisitor(Opcodes.ASM9, w) {
            String owner;
            @Override public void visit(int v, int a, String n, String s, String sup, String[] i) { owner = n; super.visit(v, a, n, s, sup, i); }
            @Override public MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                MethodVisitor mv = super.visitMethod(a, n, d, s, e);
                boolean gate = owner.equals("viewpoint/FP") && n.equals("renderWorld");
                return new Rewriter(mv, gate, owner.startsWith("viewpoint/interact/LootPanel"));
            }
        }, 0);
        return w.toByteArray();
    }

    static final class Rewriter extends MethodVisitor {
        private boolean gatePending; // FP.renderWorld: "if (playerIndex != 0) return false" becomes "!= 1"
        private boolean lastWasLoad1;
        private final boolean panel; // LootPanel: full screen means player 2's part of it

        Rewriter(MethodVisitor mv, boolean gate, boolean panel) { super(Opcodes.ASM9, mv); gatePending = gate; this.panel = panel; }

        @Override public void visitVarInsn(int op, int var) {
            lastWasLoad1 = op == Opcodes.ILOAD && var == 1;
            super.visitVarInsn(op, var);
        }

        @Override public void visitJumpInsn(int op, Label l) {
            if (gatePending && lastWasLoad1 && op == Opcodes.IFEQ) {
                gatePending = false;
                super.visitInsn(Opcodes.ICONST_1);
                super.visitJumpInsn(Opcodes.IF_ICMPEQ, l);
            } else {
                super.visitJumpInsn(op, l);
            }
            lastWasLoad1 = false;
        }

        @Override public void visitFieldInsn(int op, String owner, String name, String desc) {
            lastWasLoad1 = false;
            if (op == Opcodes.GETSTATIC && owner.equals("zombie/characters/IsoPlayer") && name.equals("players")) {
                super.visitMethodInsn(Opcodes.INVOKESTATIC, ROUTER, "players2", "()[Lzombie/characters/IsoPlayer;", false);
                return;
            }
            // The Vulkan device count: one for both copies, since both create and destroy the one shared LWJGL VK
            // (Router.vkLoadersGet/Set).
            if (owner.equals("viewpoint/upscale/VulkanDevice") && name.equals("onLoader") && desc.equals("I")) {
                if (op == Opcodes.GETSTATIC) { super.visitMethodInsn(Opcodes.INVOKESTATIC, ROUTER, "vkLoadersGet", "()I", false); return; }
                if (op == Opcodes.PUTSTATIC) { super.visitMethodInsn(Opcodes.INVOKESTATIC, ROUTER, "vkLoadersSet", "(I)V", false); return; }
            }
            // A sound listener's index is a player index: the second copy's player 0 is player 2.
            if (op == Opcodes.GETFIELD && owner.equals("fmod/fmod/SoundListener") && name.equals("index")) {
                super.visitFieldInsn(op, owner, name, desc);
                super.visitMethodInsn(Opcodes.INVOKESTATIC, ROUTER, "swapIndex", "(I)I", false);
                return;
            }
            // Player 2 plays on a controller: the second copy never sees keyboard or mouse state.
            if (owner.equals("zombie/input/Mouse") || owner.equals("zombie/input/GameKeyboard")) {
                if (op == Opcodes.GETSTATIC && desc.equals("[Z")) { super.visitMethodInsn(Opcodes.INVOKESTATIC, ROUTER, "noButtons", "()[Z", false); return; }
                if (op == Opcodes.GETSTATIC && (desc.equals("I") || desc.equals("Z"))) { super.visitInsn(Opcodes.ICONST_0); return; }
                if (op == Opcodes.PUTSTATIC && (desc.equals("I") || desc.equals("Z"))) { super.visitInsn(Opcodes.POP); return; }
            }
            super.visitFieldInsn(op, owner, name, desc);
        }

        @Override public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) {
            lastWasLoad1 = false;
            if (panel && op == Opcodes.INVOKEVIRTUAL) {
                if (owner.equals("zombie/core/Core") && (name.equals("getScreenWidth") || name.equals("getScreenHeight")) && desc.equals("()I")) {
                    super.visitInsn(Opcodes.POP); // the Core instance
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, ROUTER, name.equals("getScreenWidth") ? "screenW2" : "screenH2", "()I", false);
                    return;
                }
                if (owner.equals("zombie/core/SpriteRenderer") && name.equals("renderi")
                        && desc.equals("(Lzombie/core/textures/Texture;IIIIFFFFLjava/util/function/Consumer;)V")) {
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, ROUTER, "renderi2",
                            "(Lzombie/core/SpriteRenderer;Lzombie/core/textures/Texture;IIIIFFFFLjava/util/function/Consumer;)V", false);
                    return;
                }
                if (owner.equals("zombie/ui/TextManager") && name.equals("DrawString")
                        && desc.equals("(Lzombie/ui/UIFont;DDLjava/lang/String;DDDD)V")) {
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, ROUTER, "drawString2",
                            "(Lzombie/ui/TextManager;Lzombie/ui/UIFont;DDLjava/lang/String;DDDD)V", false);
                    return;
                }
            }
            if (op == Opcodes.INVOKESTATIC) {
                if (owner.equals("zombie/characters/IsoPlayer") && name.equals("getInstance") && desc.equals("()Lzombie/characters/IsoPlayer;")) {
                    super.visitMethodInsn(op, ROUTER, "instance2", desc, false);
                    return;
                }
                if (owner.equals("fmod/javafmod") && name.equals("FMOD_Studio_Listener3D")) {
                    super.visitMethodInsn(op, ROUTER, "listener3D", desc, false); // player 2's listener slot, not 0
                    return;
                }
                if (owner.equals("viewpoint/core/SplitScreen") && name.equals("count")) {
                    super.visitMethodInsn(op, ROUTER, "one", desc, false);
                    return;
                }
                // A camera's player index: the second copy's player 0 is player 2. Controls.reticle turns its aim point
                // into reticle pixels with IsoCamera.getOffX/getOffY(0); the game turns them back into the world with
                // player 2's camera (IsoPlayer.calculateAimVector, AimingReticle.getX(1)). With player 1's camera
                // offset, player 2's aim was off by the distance between the two players and, once they were apart,
                // turned her body away from player 1 in third person.
                if (owner.equals("zombie/iso/IsoCamera") && (name.equals("getOffX") || name.equals("getOffY")) && desc.equals("(I)F")) {
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, ROUTER, "swapIndex", "(I)I", false);
                    super.visitMethodInsn(op, owner, name, desc, itf);
                    return;
                }
                // A reticle's player index too: CombatHooks.skipIsoReticle asks "reticle == IsoReticle.getInstance(0)"
                // to know its own player's reticle. Unswapped, player 2's copy took her reticle for someone else's,
                // Controls.skipReticle left it uncentred and hid it: no crosshair at all while she aimed a gun.
                if (owner.equals("zombie/iso/sprite/IsoReticle") && name.equals("getInstance") && desc.equals("(I)Lzombie/iso/sprite/IsoReticle;")) {
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, ROUTER, "swapIndex", "(I)I", false);
                    super.visitMethodInsn(op, owner, name, desc, itf);
                    return;
                }
                boolean input = owner.equals("zombie/input/GameKeyboard") || owner.equals("zombie/input/Mouse")
                        || owner.equals("org/lwjglx/input/Keyboard") || owner.equals("org/lwjglx/input/Mouse");
                if (input && desc.equals("(I)Z")) { super.visitInsn(Opcodes.POP); super.visitInsn(Opcodes.ICONST_0); return; }
                if (input && desc.equals("(I)V")) { super.visitInsn(Opcodes.POP); return; }
                if (input && desc.equals("()I")) { super.visitInsn(Opcodes.ICONST_0); return; }
            }
            // ...and its zoom (Core.getZoom(0) in Controls.reticle), which AimingReticle.getX(1) multiplies back by
            // player 2's.
            if (op == Opcodes.INVOKEVIRTUAL && owner.equals("zombie/core/Core") && name.equals("getZoom") && desc.equals("(I)F")) {
                super.visitMethodInsn(Opcodes.INVOKESTATIC, ROUTER, "swapIndex", "(I)I", false);
                super.visitMethodInsn(op, owner, name, desc, itf);
                return;
            }
            super.visitMethodInsn(op, owner, name, desc, itf);
        }

        @Override public void visitInsn(int op) { lastWasLoad1 = false; super.visitInsn(op); }
        @Override public void visitIntInsn(int op, int operand) { lastWasLoad1 = false; super.visitIntInsn(op, operand); }
        @Override public void visitTypeInsn(int op, String type) { lastWasLoad1 = false; super.visitTypeInsn(op, type); }
        @Override public void visitLdcInsn(Object v) { lastWasLoad1 = false; super.visitLdcInsn(v); }
    }
}
