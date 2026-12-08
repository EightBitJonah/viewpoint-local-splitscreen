package jp.viewpointsplit;

import jp.viewpointsplit.copy.Rewrite;
import jp.viewpointsplit.copy.SecondLoader;
import jp.viewpointsplit.copy.SharedAccess;

import java.net.URL;
import java.util.Arrays;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

// Offline check, no game needed: rewrite every class in Viewpoint.jar through SecondLoader and make the JVM verify
// the ones that changed. Run via tools/selfcheck.sh. Fails on any VerifyError or a missing FP gate rewrite.
public final class SelfCheck {
    public static void main(String[] args) throws Exception {
        if (args[0].equals("--lua-names")) { // for check.sh: "original renamed" for each per-player call this jar makes
            java.util.Set<String> made = new java.util.TreeSet<>();
            try (JarFile jar = new JarFile(args[1])) {
                for (JarEntry e : java.util.Collections.list(jar.entries()))
                    if (e.getName().startsWith("viewpoint/") && e.getName().endsWith(".class"))
                        for (String[] c : luaConstants(jar.getInputStream(e).readAllBytes()))
                            if (!Rewrite.luaName(c[0]).equals(c[0])) made.add(c[0]);
            }
            for (String c : made) System.out.println(c + " " + Rewrite.luaName(c));
            return;
        }
        String jarPath = args[0];
        int changed = 0, verified = 0, bad = 0;
        SecondLoader loader = new SecondLoader(new java.io.File(jarPath).toURI().toURL(), SelfCheck.class.getClassLoader());
        try (JarFile jar = new JarFile(jarPath)) {
            for (JarEntry e : java.util.Collections.list(jar.entries())) {
                String n = e.getName();
                if (!n.startsWith("viewpoint/") || !n.endsWith(".class")) continue;
                byte[] in = jar.getInputStream(e).readAllBytes();
                if (Arrays.equals(in, Rewrite.rewrite(in))) continue;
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
            byte[] fp = Rewrite.rewrite(jar.getInputStream(jar.getEntry("viewpoint/FP.class")).readAllBytes());
            if (!gateRewritten(fp)) { bad++; System.out.println("BAD   FP.renderWorld player-index gate was not rewritten"); }
            for (String missed : panelDraws(jar)) {
                bad++;
                System.out.println(missed.indexOf(' ') > 0 ? "BAD   player 2's panel: " + missed
                        : "BAD   LootPanel draws through " + missed + ", which Rewrite.panelClass leaves out: player 2's"
                        + " panel would draw those pieces in player 1's part of the screen");
            }
        }
        bad += rewriteTargets(jar2(jarPath));
        bad += reflected(loader);
        bad += luaCalls(jarPath);
        bad += lootMirror(loader);
        System.out.println("rewritten classes: " + changed + ", passed verification: " + verified + ", failures: " + bad);
        System.exit(bad == 0 && changed > 0 ? 0 : 1);
    }

    // Static methods the mod (core.Split, settings.Settings, MemLog) calls in the second copy by name only for memory work (release on leave, the settings
    // scan): a Viewpoint update that renames one would otherwise just log an error once in game. {class, name, argc}
    private static final String[][] REFLECTED = { { "viewpoint.FP", "resetCaches", "0" }, { "viewpoint.far.FarWorld", "clear", "0" },
            { "viewpoint.render.Retirement", "drawn", "1" }, { "viewpoint.render.Retirement", "collect", "0" },
            { "viewpoint.platform.Pool", "report", "0" }, { "viewpoint.platform.LiveSettings", "put", "2" },
            { "viewpoint.platform.LiveSettings", "value", "1" }, { "viewpoint.platform.LiveSettings", "all", "0" },
            // view.FirstWait: player 2's switch and her renderer's progress
            { "viewpoint.FP", "switchView", "2" }, { "viewpoint.assets.Warmup", "rendererWanted", "0" },
            { "viewpoint.assets.Warmup", "rendererReady", "0" }, { "viewpoint.render.WorldRenderer", "started", "0" },
            { "viewpoint.render.WorldRenderer", "preparedShare", "0" }, { "viewpoint.platform.ProgramsAhead", "busy", "0" },
            { "viewpoint.platform.ProgramsAhead", "made", "0" }, { "viewpoint.platform.ProgramsAhead", "listed", "0" } };

    static int reflected(ClassLoader loader) {
        int bad = 0;
        for (String[] r : REFLECTED) {
            boolean found = false;
            try {
                for (java.lang.reflect.Method m : Class.forName(r[0], false, loader).getDeclaredMethods())
                    found |= m.getName().equals(r[1]) && m.getParameterCount() == Integer.parseInt(r[2])
                            && java.lang.reflect.Modifier.isStatic(m.getModifiers());
            } catch (Throwable t) {
                // not loadable offline: reported below as missing
            }
            if (!found) { bad++; System.out.println("BAD   the mod calls " + r[0] + "." + r[1] + " (" + r[2] + " args), which is gone"); }
        }
        String[][] members = { { "viewpoint.platform.Caches", "caches" }, { "viewpoint.platform.LiveSettings$Setting", "key" },
                { "viewpoint.UiBetween", "passing" }, // view.Panel.uiPass (0.1.7 final)
                { "viewpoint.assets.Warmup", "loading" } }; // view.FirstWait.boost
        for (String[] f : members) {
            try {
                Class.forName(f[0], false, loader).getDeclaredField(f[1]);
            } catch (Throwable t) {
                bad++;
                System.out.println("BAD   the mod reads " + f[0] + "." + f[1] + ", which is gone");
            }
        }
        return bad;
    }

    // ---- Lua functions Viewpoint's Java calls by name (LootActions.call, BuildDriver.call, LuaManager.env) ----
    // Every one needs a decision, as every hook does (GenSigs): a Viewpoint update that adds or renames one fails here
    // instead of quietly calling player 1's Lua from player 2's copy.

    // Called under player 2's own name (Rewrite.LUA_PER_PLAYER): her copy of Viewpoint's inventory Lua must define
    // each one under that name (ViewpointInventory2.open, ...). tools/check.sh looks for them in our Lua.
    static final java.util.Set<String> LUA_PER_PLAYER_CALLS = java.util.Set.of("ViewpointInventory.open", "ViewpointInventory.close",
            "ViewpointInventory.up", "ViewpointInventory.tab", "ViewpointInventory.release", "ViewpointInventory.away",
            "ViewpointLoot.explore", "ViewpointLoot.take", "ViewpointLoot.place", "ViewpointLoot.takeAll", "ViewpointLoot.select", "ViewpointLoot.use");

    // Renamed too, but only in a Viewpoint that is still checked and not required of a current one (0.1.6.1's loot window).
    static final java.util.Set<String> LUA_PER_PLAYER_OLD = java.util.Set.of("ViewpointLoot.openWindow", "ViewpointLoot.closeWindow");

    // Called under the same name from both copies: each takes the player (or the build cursor) and works for whoever
    // it is given. The value says why, or what is still player 1's inside it.
    static final java.util.Map<String, String> LUA_SHARED_CALLS = java.util.Map.ofEntries(
            java.util.Map.entry("ViewpointLoot", "ModLua.load: is Viewpoint's Lua loaded at all"),
            java.util.Map.entry("ViewpointInvData.type", "item only: an item's type for the panel rows (0.1.7 final)"),
            java.util.Map.entry("ViewpointFurniture.putAway", "player"), java.util.Map.entry("ViewpointFurniture.harvest", "player"),
            java.util.Map.entry("ViewpointFurniture.place", "player"),
            java.util.Map.entry("ViewpointForage.found", "player"), java.util.Map.entry("ViewpointForage.harvest", "player"),
            java.util.Map.entry("ViewpointGround.squares", "player"), java.util.Map.entry("ViewpointGround.harvest", "player"),
            java.util.Map.entry("ViewpointInteract.harvest", "player"), java.util.Map.entry("ViewpointInteract.harvestVehicle", "player"),
            java.util.Map.entry("ViewpointInteract.run", "player"),
            java.util.Map.entry("ViewpointBuild.place", "cursor"), java.util.Map.entry("ViewpointBuild.done", "cursor"),
            java.util.Map.entry("ViewpointBuild.none", "cursor"));

    private static final java.util.regex.Pattern LUA_NAME = java.util.regex.Pattern.compile("Viewpoint[A-Za-z0-9_]+(\\.[A-Za-z_][A-Za-z0-9_]*)?");

    /** Lua-name constants in a class: "name\tclass.method (kind)". Concatenation recipes count up to their first slot. */
    static java.util.List<String[]> luaConstants(byte[] b) {
        java.util.List<String[]> out = new java.util.ArrayList<>();
        net.bytebuddy.jar.asm.ClassReader r = new net.bytebuddy.jar.asm.ClassReader(b);
        String cls = r.getClassName();
        java.util.function.BiConsumer<Object, String> add = new java.util.function.BiConsumer<>() {
            @Override public void accept(Object v, String where) {
                if (v instanceof String s) {
                    int slot = s.length();
                    for (char c : new char[] { '\u0001', '\u0002' }) if (s.indexOf(c) >= 0) slot = Math.min(slot, s.indexOf(c));
                    String text = s.substring(0, slot);
                    if (LUA_NAME.matcher(text).matches()) out.add(new String[] { text, where });
                } else if (v instanceof net.bytebuddy.jar.asm.ConstantDynamic cd) {
                    for (int i = 0; i < cd.getBootstrapMethodArgumentCount(); i++) accept(cd.getBootstrapMethodArgument(i), where + " condy");
                }
            }
        };
        r.accept(new net.bytebuddy.jar.asm.ClassVisitor(net.bytebuddy.jar.asm.Opcodes.ASM9) {
            @Override public net.bytebuddy.jar.asm.FieldVisitor visitField(int a, String n, String d, String sig, Object value) {
                add.accept(value, cls + "." + n + " (field)");
                return null;
            }
            @Override public net.bytebuddy.jar.asm.MethodVisitor visitMethod(int a, String n, String d, String sig, String[] e) {
                String where = cls + "." + n;
                return new net.bytebuddy.jar.asm.MethodVisitor(net.bytebuddy.jar.asm.Opcodes.ASM9) {
                    @Override public void visitLdcInsn(Object v) { add.accept(v, where + " (ldc)"); }
                    @Override public void visitInvokeDynamicInsn(String name, String desc, net.bytebuddy.jar.asm.Handle bsm, Object... args) {
                        for (Object v : args) add.accept(v, where + " (indy " + bsm.getName() + ")");
                    }
                };
            }
        }, net.bytebuddy.jar.asm.ClassReader.SKIP_DEBUG | net.bytebuddy.jar.asm.ClassReader.SKIP_FRAMES);
        return out;
    }

    static int luaCalls(String jarPath) throws Exception {
        int bad = 0, perPlayer = 0, renamed = 0, shared = 0;
        java.util.Set<String> found = new java.util.TreeSet<>();
        try (JarFile jar = new JarFile(jarPath)) {
            for (JarEntry e : java.util.Collections.list(jar.entries())) {
                String n = e.getName();
                if (!n.startsWith("viewpoint/") || !n.endsWith(".class")) continue;
                byte[] in = jar.getInputStream(e).readAllBytes();
                java.util.List<String[]> before = luaConstants(in);
                if (before.isEmpty()) continue;
                for (String[] c : before) {
                    String name = c[0];
                    found.add(name);
                    boolean mine = !Rewrite.luaName(name).equals(name);
                    if (mine) {
                        perPlayer++;
                        if (!LUA_PER_PLAYER_CALLS.contains(name) && !LUA_PER_PLAYER_OLD.contains(name)) {
                            bad++;
                            System.out.println("BAD   Viewpoint's Java calls Lua " + name + " (" + c[1] + "): new for player 2's copy, add it to"
                                    + " SelfCheck.LUA_PER_PLAYER_CALLS and to her Lua copy as " + Rewrite.luaName(name));
                        }
                    } else if (LUA_SHARED_CALLS.containsKey(name)) {
                        shared++;
                    } else {
                        bad++;
                        System.out.println("BAD   Viewpoint's Java calls Lua " + name + " (" + c[1] + "), which has no decision:"
                                + " SelfCheck.LUA_SHARED_CALLS if it works for any player, else Rewrite.LUA_PER_PLAYER");
                    }
                }
                // her copy: not one of player 1's per-player names left, every one renamed (lambdas and recipes too)
                for (String[] c : luaConstants(Rewrite.rewrite(in))) {
                    if (c[0].indexOf('.') < 0) continue; // bare global names stay shared (ModLua.load)
                    String head = c[0].substring(0, c[0].indexOf('.'));
                    if (Rewrite.LUA_PER_PLAYER.containsKey(head)) {
                        bad++;
                        System.out.println("BAD   player 2's copy still calls player 1's Lua " + c[0] + " (" + c[1] + ")");
                    } else if (Rewrite.LUA_PER_PLAYER.containsValue(head)) renamed++;
                }
            }
        }
        // Per global: all pinned calls there, or (a Viewpoint from before that global's calls) none of them.
        for (String global : new java.util.TreeSet<>(Rewrite.LUA_PER_PLAYER.keySet())) {
            java.util.Set<String> pinned = new java.util.TreeSet<>(), missing = new java.util.TreeSet<>();
            for (String c : LUA_PER_PLAYER_CALLS) if (c.startsWith(global + ".")) pinned.add(c);
            for (String c : pinned) if (!found.contains(c)) missing.add(c);
            if (missing.isEmpty()) continue;
            if (missing.size() == pinned.size()) {
                System.out.println("note  this Viewpoint's Java calls none of " + pinned + " (before 0.1.7)");
                continue;
            }
            // 0.1.6.1's loot window: some ViewpointLoot calls, not 0.1.7's place and select
            if (global.equals("ViewpointLoot") && found.contains("ViewpointLoot.openWindow")) {
                System.out.println("note  this Viewpoint's Java has the old loot window (0.1.6.1), without " + missing);
                continue;
            }
            bad++;
            System.out.println("BAD   Viewpoint's Java no longer calls Lua " + missing + ": renamed? Update SelfCheck.LUA_PER_PLAYER_CALLS"
                    + " and player 2's Lua copy");
        }
        if (renamed != perPlayer) {
            bad++;
            System.out.println("BAD   " + perPlayer + " per-player Lua call sites in Viewpoint, " + renamed + " renamed in player 2's copy");
        }
        System.out.println("lua calls from Viewpoint's Java: " + found.size() + " names, " + perPlayer + " sites renamed for player 2 ("
                + renamed + " checked in her copy), " + shared + " sites shared");
        return bad;
    }

    /**
     * SplitLoot (Lua: ViewpointSplit.Loot) runs viewpoint.LootLua's functions in player 2's copy by name, for her Lua
     * copy of the inventory screen. It must offer exactly LootLua's public functions, with the same signatures.
     */
    static int lootMirror(ClassLoader loader) {
        java.util.function.Function<Class<?>, java.util.Set<String>> api = c -> {
            java.util.Set<String> out = new java.util.TreeSet<>();
            for (java.lang.reflect.Method m : c.getDeclaredMethods())
                if (java.lang.reflect.Modifier.isPublic(m.getModifiers()) && java.lang.reflect.Modifier.isStatic(m.getModifiers()))
                    out.add(m.getName() + net.bytebuddy.jar.asm.Type.getMethodDescriptor(m));
            return out;
        };
        Class<?> theirs;
        try {
            theirs = Class.forName("viewpoint.LootLua", false, loader);
            Class.forName("viewpoint.interact.InventoryScreen", false, loader);
        } catch (Throwable t) {
            System.out.println("note  this Viewpoint has no inventory screen (before 0.1.7): ViewpointSplit.Loot is not checked");
            return 0;
        }
        java.util.Set<String> want = api.apply(theirs), have = api.apply(SplitLoot.class);
        if (want.equals(have)) {
            System.out.println("ViewpointSplit.Loot mirrors Viewpoint.Loot: " + want.size() + " functions");
            return 0;
        }
        java.util.Set<String> missing = new java.util.TreeSet<>(want), extra = new java.util.TreeSet<>(have);
        missing.removeAll(have);
        extra.removeAll(want);
        System.out.println("BAD   ViewpointSplit.Loot (SplitLoot) differs from Viewpoint.Loot (viewpoint.LootLua): missing " + missing
                + ", not in Viewpoint " + extra);
        return 1;
    }

    // Classes LootPanel calls (directly or through each other) that draw (SpriteRenderer, TextManager draws), and that
    // Rewrite.panelClass does not cover.
    static java.util.List<String> panelDraws(java.util.jar.JarFile jar) throws java.io.IOException {
        java.util.List<String> missed = new java.util.ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        java.util.ArrayDeque<String> todo = new java.util.ArrayDeque<>(java.util.List.of("viewpoint/interact/LootPanel"));
        while (!todo.isEmpty()) {
            String cls = todo.pop();
            if (!seen.add(cls)) continue;
            java.util.zip.ZipEntry e = jar.getEntry(cls + ".class");
            if (e == null) continue;
            boolean[] draws = new boolean[1];
            new net.bytebuddy.jar.asm.ClassReader(jar.getInputStream(e).readAllBytes()).accept(new net.bytebuddy.jar.asm.ClassVisitor(net.bytebuddy.jar.asm.Opcodes.ASM9) {
                @Override public net.bytebuddy.jar.asm.MethodVisitor visitMethod(int a, String n, String d, String sig, String[] ex) {
                    return new net.bytebuddy.jar.asm.MethodVisitor(net.bytebuddy.jar.asm.Opcodes.ASM9) {
                        @Override public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) {
                            if ((owner.equals("zombie/core/SpriteRenderer") && name.startsWith("render"))
                                    || (owner.equals("zombie/ui/TextManager") && name.startsWith("Draw"))) {
                                draws[0] = true;
                                // a draw call the panel rewrite does not move (another overload) would land in player 1's part
                                if (Rewrite.panelClass(cls) && Rewrite.panelDraw(owner, name, desc) == null)
                                    missed.add(cls.replace('/', '.') + "." + n + " (its call " + name + desc + " has no player 2 version: Rewrite.panelDraw)");
                            }
                            if (owner.startsWith("viewpoint/interact/") && op == net.bytebuddy.jar.asm.Opcodes.INVOKESTATIC) todo.add(owner);
                        }
                    };
                }
            }, 0);
            if (draws[0] && !Rewrite.panelClass(cls)) missed.add(cls.replace('/', '.'));
        }
        return missed;
    }

    static java.util.jar.JarFile jar2(String path) throws java.io.IOException { return new java.util.jar.JarFile(path); }

    /**
     * Every call the rewrite puts into player 2's classes that goes into this mod (jp/viewpointsplit/...) must name a
     * public static method of a public class with exactly that descriptor. The names are strings in copy.Rewrite, so
     * the compiler cannot check them, and a wrong one would only throw NoSuchMethodError in game, in her copy, where
     * Viewpoint then switches her view off (lesson L3; added with the rebuild, when the targets moved to new classes).
     */
    static int rewriteTargets(java.util.jar.JarFile jar) throws java.io.IOException {
        java.util.Set<String> calls = new java.util.TreeSet<>();
        try (jar) {
            for (java.util.jar.JarEntry e : java.util.Collections.list(jar.entries())) {
                if (!e.getName().endsWith(".class") || !e.getName().startsWith("viewpoint/")) continue;
                byte[] in = jar.getInputStream(e).readAllBytes(), out = Rewrite.rewrite(in);
                if (!Arrays.equals(in, out)) collectTargets(out, calls);
            }
        }
        return verifyTargets(calls);
    }

    /** The calls into this mod in one rewritten class, as "owner name descriptor isStatic". */
    static void collectTargets(byte[] rewritten, java.util.Set<String> calls) {
        new net.bytebuddy.jar.asm.ClassReader(rewritten).accept(new net.bytebuddy.jar.asm.ClassVisitor(net.bytebuddy.jar.asm.Opcodes.ASM9) {
            @Override public net.bytebuddy.jar.asm.MethodVisitor visitMethod(int a, String n, String d, String sig, String[] ex) {
                return new net.bytebuddy.jar.asm.MethodVisitor(net.bytebuddy.jar.asm.Opcodes.ASM9) {
                    @Override public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) {
                        if (owner.startsWith("jp/viewpointsplit/")) calls.add(owner + " " + name + " " + desc + " " + (op == net.bytebuddy.jar.asm.Opcodes.INVOKESTATIC));
                    }
                };
            }
        }, 0);
    }

    /** Used by ShareCheck too, whose loader shares the packs, so the Packs targets are among its calls. */
    static int verifyTargets(java.util.Set<String> calls) {
        int bad = 0;
        for (String c : calls) {
            String[] p = c.split(" ");
            boolean ok = false;
            try {
                Class<?> k = Class.forName(p[0].replace('/', '.'));
                if (java.lang.reflect.Modifier.isPublic(k.getModifiers()))
                    for (java.lang.reflect.Method m : k.getDeclaredMethods())
                        ok |= m.getName().equals(p[1]) && net.bytebuddy.jar.asm.Type.getMethodDescriptor(m).equals(p[2])
                                && java.lang.reflect.Modifier.isPublic(m.getModifiers()) && java.lang.reflect.Modifier.isStatic(m.getModifiers());
            } catch (Throwable t) {
                // not found: reported below
            }
            if (!ok || !p[3].equals("true")) { bad++; System.out.println("BAD   the rewrite calls " + p[0] + "." + p[1] + p[2] + ", which is not a public static method of a public class"); }
        }
        System.out.println("rewrite targets in this mod: " + calls.size() + " distinct calls, " + (calls.size() - bad) + " resolve");
        return bad + (calls.isEmpty() ? 1 : 0);
    }

    // The stock gate is "iload_1; ifeq"; the rewrite must turn it into "iload_1; iconst_1; if_icmpeq".
    static boolean gateRewritten(byte[] b) {
        for (int i = 0; i + 2 < b.length; i++)
            if ((b[i] & 0xff) == 0x1b && (b[i + 1] & 0xff) == 0x04 && (b[i + 2] & 0xff) == 0x9f) return true;
        return false;
    }
}
