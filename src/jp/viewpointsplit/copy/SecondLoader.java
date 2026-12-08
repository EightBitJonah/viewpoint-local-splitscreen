package jp.viewpointsplit.copy;

import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;

import net.bytebuddy.jar.asm.ClassReader;
import net.bytebuddy.jar.asm.ClassVisitor;
import net.bytebuddy.jar.asm.MethodVisitor;
import net.bytebuddy.jar.asm.Opcodes;

import jp.viewpointsplit.core.Part;
import jp.viewpointsplit.core.Split;

// Loads a private copy of Viewpoint's own classes (child-first), so every static is separate from player 1's copy.
// Viewpoint add-ons (other Java mods built against Viewpoint) get a private copy too: their patches are inlined into
// the second copy's viewpoint.* classes, and calling the shared add-on from there fails with a LinkageError because
// its signatures name player 1's viewpoint.* classes.
// While loading, each class goes through copy.Rewrite, which changes the few spots that assume "the local player is
// player 0". What is shared instead of copied is in ShareSets (generated from Viewpoint's jar).
public final class SecondLoader extends URLClassLoader {
    // Add-on jars copied so far (whole jars, so a package never splits across loaders), and the packages they hold.
    // A jar is copied when it names viewpoint.* or a package of a jar already copied (add-ons of add-ons, e.g. BloodFXAddon).
    private final java.util.Set<String> copiedJars = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.Set<String> copiedPackages = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.Map<String, Integer> sharedJars = new java.util.concurrent.ConcurrentHashMap<>(); // jar -> packages known when it was judged

    // Viewpoint classes player 2's copy shares with player 1's (loaded parent-first) instead of copying: ShareSets,
    // generated from the jar by tools/ShareSet.java. Player 2's copy reaches their package-private members through
    // SharedAccess (see Rewrite), and what must stay per copy is handed over by Packs.
    // -Dvpsplit.sharePacks=false: copy them (costs about 760 MiB of GPU memory, see Packs).
    private volatile boolean sharePacks;

    public SecondLoader(URL jar, ClassLoader parent) {
        super(new URL[] { jar }, parent);
        // Only where player 1's loader has Viewpoint (not in the offline SelfCheck, whose parent lacks it).
        sharePacks = parent.getResource("viewpoint/render/PackModels.class") != null;
        if (sharePacks && "false".equals(System.getProperty("vpsplit.sharePacks"))) {
            sharePacks = false;
            Part.PACKS.off("-Dvpsplit.sharePacks=false");
        }
        if (sharePacks) sharePacks = auditShare(jar);
    }

    // ---- before sharing: would every class player 2's copy loads reach the shared ones? ----

    /**
     * Run every class that names a shared class through the rewrite, from Viewpoint's jar and from every Java mod jar
     * ZombieBuddy loaded (the add-ons player 2's copy may copy), and look for anything still out of player 2's reach
     * (a non-public shared class or member the rewrite cannot route through SharedAccess). One left would throw
     * IllegalAccessError in player 2's copy, and Viewpoint switches that copy off on the first error, so: share
     * nothing, and say what stood in the way. Covers Viewpoint and add-on updates the list above did not see.
     */
    private boolean auditShare(URL viewpointJar) {
        long t0 = System.nanoTime();
        java.util.List<String> blocked = new java.util.ArrayList<>();
        int scanned = 0, jars = 0;
        try {
            java.util.Set<String> paths = new java.util.LinkedHashSet<>();
            paths.add(new java.io.File(viewpointJar.toURI()).getPath());
            java.lang.reflect.Field known = Class.forName("me.zed_0xff.zombie_buddy.Loader").getDeclaredField("g_known_jars");
            known.setAccessible(true);
            for (Object path : new java.util.ArrayList<>((java.util.Collection<?>) known.get(null))) paths.add(path.toString());
            String[][] sharedNames = ShareSets.SHARED.stream().map(c -> new String[] { c.replace('.', '/'), "L" + c.replace('.', '/'), c })
                    .toArray(String[][]::new);
            for (String path : paths) {
                if (path.endsWith("/ZombieBuddy.jar") || path.endsWith("/ViewpointSplit.jar")) continue;
                jars++;
                try (java.util.jar.JarFile jf = new java.util.jar.JarFile(path)) {
                    for (java.util.jar.JarEntry e : java.util.Collections.list(jf.entries())) {
                        String n = e.getName();
                        if (!n.endsWith(".class") || n.startsWith("META-INF/")) continue;
                        String cls = n.substring(0, n.length() - 6).replace('/', '.');
                        if (shared(cls)) continue;
                        byte[] b;
                        try (InputStream in = jf.getInputStream(e)) { b = in.readAllBytes(); }
                        if (!refs(b, sharedNames)) continue;
                        scanned++;
                        unreachable(Rewrite.rewrite(b, this), cls, blocked);
                    }
                }
            }
        } catch (Throwable t) {
            Part.PACKS.off("could not check the classes player 2's view loads (" + t + ")");
            return false;
        }
        long ms = (System.nanoTime() - t0) / 1_000_000;
        if (blocked.isEmpty()) {
            Split.log("model packs can be shared: " + scanned + " classes in " + jars + " jars reach them, all checked (" + ms + " ms)");
            return true;
        }
        Part.PACKS.off("player 2's view would not reach " + blocked.size() + " members of the shared pack classes: "
                + String.join("; ", blocked.subList(0, Math.min(8, blocked.size()))) + (blocked.size() > 8 ? "; ..." : ""));
        return false;
    }

    /** What in this (rewritten) class still names a shared class or member that player 2's copy cannot reach. */
    private void unreachable(byte[] b, String from, java.util.List<String> out) {
        new ClassReader(b).accept(new ClassVisitor(Opcodes.ASM9) {
            void cls(String internal) {
                if (internal != null && !reachable(internal)) out.add(from + " -> class " + internal);
            }
            void member(int op, String owner, String name, String desc) {
                if (!shared(owner.replace('/', '.'))) return;
                // A constructor this Viewpoint does not have (an add-on built for an older one) fails in player 1's
                // copy too, so it is not a reason to share nothing; hidden() already passes missing methods and fields.
                if (!reachable(owner) || hidden(op, owner, name, desc) || (name.startsWith("<") && constructor(owner, desc) == 0))
                    out.add(from + " -> " + owner + "." + name + desc);
            }
            void handle(net.bytebuddy.jar.asm.Handle h) {
                int op = switch (h.getTag()) {
                    case Opcodes.H_GETFIELD -> Opcodes.GETFIELD; case Opcodes.H_PUTFIELD -> Opcodes.PUTFIELD;
                    case Opcodes.H_GETSTATIC -> Opcodes.GETSTATIC; case Opcodes.H_PUTSTATIC -> Opcodes.PUTSTATIC;
                    case Opcodes.H_INVOKESTATIC -> Opcodes.INVOKESTATIC; case Opcodes.H_INVOKEINTERFACE -> Opcodes.INVOKEINTERFACE;
                    default -> Opcodes.INVOKEVIRTUAL;
                };
                member(op, h.getOwner(), h.getName(), h.getDesc());
            }
            void constant(Object v) {
                if (v instanceof net.bytebuddy.jar.asm.Handle h) handle(h);
                else if (v instanceof net.bytebuddy.jar.asm.Type t && t.getSort() == net.bytebuddy.jar.asm.Type.OBJECT) cls(t.getInternalName());
            }
            @Override public void visit(int v, int a, String n, String sig, String sup, String[] itfs) {
                cls(sup);
                if (itfs != null) for (String i : itfs) cls(i);
            }
            @Override public MethodVisitor visitMethod(int a, String n, String d, String sig, String[] e) {
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override public void visitFieldInsn(int op, String owner, String name, String desc) { member(op, owner, name, desc); }
                    @Override public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) { member(op, owner, name, desc); }
                    @Override public void visitTypeInsn(int op, String type) { cls(type); }
                    @Override public void visitLdcInsn(Object v) { constant(v); }
                    @Override public void visitMultiANewArrayInsn(String desc, int dims) { cls(net.bytebuddy.jar.asm.Type.getType(desc).getElementType().getInternalName()); }
                    @Override public void visitInvokeDynamicInsn(String name, String desc, net.bytebuddy.jar.asm.Handle bsm, Object... args) {
                        handle(bsm);
                        for (Object v : args) constant(v);
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    /** The shared class's constructor with this descriptor: 1 public, 0 not public (or not looked up), -1 not there. */
    private int constructor(String owner, String desc) {
        try {
            for (java.lang.reflect.Constructor<?> c : Class.forName(owner.replace('/', '.'), false, getParent()).getDeclaredConstructors())
                if (net.bytebuddy.jar.asm.Type.getConstructorDescriptor(c).equals(desc)) return java.lang.reflect.Modifier.isPublic(c.getModifiers()) ? 1 : 0;
            return -1;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public boolean sharesPacks() { return sharePacks; }

    /** Is this class (or the class it is nested in) one player 2's copy shares with player 1's? */
    public boolean shared(String name) {
        if (!sharePacks) return false;
        int nest = name.indexOf('$');
        return ShareSets.SHARED.contains(nest < 0 ? name : name.substring(0, nest));
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (shared(name)) return getParent().loadClass(name);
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
            byte[] b = Rewrite.rewrite(in.readAllBytes(), this);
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
                Split.log("second copy of add-on " + jarUrl.substring(jarUrl.lastIndexOf('/') + 1));
                return true;
            }
        } catch (Exception e) {
            Split.log("could not scan " + jarUrl + ": " + e);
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

    // A member of a shared class that player 2's copy cannot reach directly: a shared class is in player 1's runtime
    // package, so its package-private members are out of reach of player 2's viewpoint.* classes. Static and instance
    // fields and methods only. A non-public shared class as the receiver or an argument is named Object in the call
    // site (Rewriter.erased), since the JVM checks access to the classes a call site's type names (PackGroups calling
    // PackManifest$Bind.x() in 0.1.7); as the result it cannot be, since the caller's code expects that class back,
    // so such a member is left (and logged).
    private final java.util.Map<String, Boolean> hiddenMembers = new java.util.concurrent.ConcurrentHashMap<>();

    boolean hidden(int op, String owner, String name, String desc) {
        String cls = owner.replace('/', '.');
        if (!shared(cls) || name.startsWith("<")) return false;
        return hiddenMembers.computeIfAbsent(op + " " + owner + "." + name + desc, k -> {
            try {
                Class<?> c = Class.forName(cls, false, getParent());
                boolean field = op == Opcodes.GETFIELD || op == Opcodes.PUTFIELD || op == Opcodes.GETSTATIC || op == Opcodes.PUTSTATIC;
                int mods = -1;
                for (Class<?> k2 = c; k2 != null && mods < 0; k2 = k2.getSuperclass()) {
                    if (field) {
                        for (java.lang.reflect.Field f : k2.getDeclaredFields())
                            if (f.getName().equals(name)) { mods = f.getModifiers(); break; }
                    } else {
                        for (java.lang.reflect.Method m : k2.getDeclaredMethods())
                            if (m.getName().equals(name) && net.bytebuddy.jar.asm.Type.getMethodDescriptor(m).equals(desc)) { mods = m.getModifiers(); break; }
                    }
                }
                if (mods < 0) return false;
                if (java.lang.reflect.Modifier.isPublic(c.getModifiers()) && java.lang.reflect.Modifier.isPublic(mods)) return false;
                net.bytebuddy.jar.asm.Type result = op == Opcodes.GETFIELD || op == Opcodes.GETSTATIC ? net.bytebuddy.jar.asm.Type.getType(desc)
                        : field ? net.bytebuddy.jar.asm.Type.VOID_TYPE : net.bytebuddy.jar.asm.Type.getReturnType(desc);
                if (!reachableType(result)) {
                    Split.log("player 2's view cannot reach shared " + cls + "." + name + desc + " (it gives back a non-public type)");
                    return false;
                }
                return true;
            } catch (Throwable t) {
                Split.log("could not look up shared " + cls + "." + name + ": " + t);
                return false;
            }
        });
    }

    private boolean reachable(String internal) {
        String cls = internal.replace('/', '.');
        if (!shared(cls)) return true;
        try {
            return java.lang.reflect.Modifier.isPublic(Class.forName(cls, false, getParent()).getModifiers());
        } catch (Throwable t) {
            return false;
        }
    }

    /** The call site type with every non-public shared class among the parameters named Object (see hidden). */
    String erased(String type) {
        net.bytebuddy.jar.asm.Type m = net.bytebuddy.jar.asm.Type.getMethodType(type);
        net.bytebuddy.jar.asm.Type[] args = m.getArgumentTypes();
        boolean changed = false;
        for (int i = 0; i < args.length; i++)
            if (!reachableType(args[i])) { args[i] = net.bytebuddy.jar.asm.Type.getObjectType("java/lang/Object"); changed = true; }
        return changed ? net.bytebuddy.jar.asm.Type.getMethodDescriptor(m.getReturnType(), args) : type;
    }

    private boolean reachableType(net.bytebuddy.jar.asm.Type t) {
        if (t.getSort() == net.bytebuddy.jar.asm.Type.ARRAY) t = t.getElementType();
        return t.getSort() != net.bytebuddy.jar.asm.Type.OBJECT || reachable(t.getInternalName());
    }

    /** A functional interface player 2's copy can make a proxy of (MethodHandleProxies needs a public interface). */
    boolean publicInterface(String internal) {
        try {
            Class<?> c = Class.forName(internal.replace('/', '.'), false, this);
            return c.isInterface() && java.lang.reflect.Modifier.isPublic(c.getModifiers());
        } catch (Throwable t) {
            return false;
        }
    }

}
