package jp.vpsplitblood;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;

import jp.viewpointsplit.Router;

// Blood FX keeps its blood in statics and is only told about hits once, in player 1's copy (its hit and giblet
// patches sit on game classes). Player 2's view runs its own copy of Blood FX, which draws nothing because nothing
// reaches it. Every blood spray player 1's copy turns into drops (BloodFx.emit) and every pool it lays (BloodFx.pools,
// drained in BloodFx.step) is handed to player 2's copy as well, which simulates and draws its own. Player 2's copy
// also takes player 1's Blood FX settings (including the slow-motion factor), since only player 1's copy hears the
// options menu.
public final class Mirror {
    private static final String FX = "bloodfx.BloodFx";
    // Settings classes: their public, non-final statics are copied over as they are.
    private static final String[] SETTINGS = { "bloodfx.BloodFx", "bloodfx.SlowMo", "bloodfx.Gore", "bloodfx.GoreGpu",
            "bloodfxaddon.Addon", "bloodfxaddon.Fences" };

    private static volatile boolean failed;
    private static Method inside;
    private static Field secondField;
    private static ClassLoader bound; // player 2's loader the handles below belong to
    private static Queue<Object> inbox2, pools2;
    private static Queue<?> pools1;
    private static Constructor<?> spawn2, pool2;
    private static final List<Field[]> settings = new ArrayList<>(); // {player 1's field, player 2's field}

    private Mirror() {}

    /** BloodFx.emit, player 1's copy: the same spray for player 2's copy. */
    public static void spawn(Object spawn) {
        if (spawn == null || !mine(spawn.getClass()) || !ready()) return;
        try {
            inbox2.add(copy(spawn, spawn2));
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** BloodFx.step, player 1's copy, before it drains its pools: the same pools and settings for player 2's copy. */
    public static void step() {
        if (!ready()) return;
        try {
            for (Object p : pools1) pools2.add(copy(p, pool2));
            for (Field[] f : settings) f[1].set(null, f[0].get(null));
        } catch (Throwable t) {
            fail(t);
        }
    }

    // Player 1's copy only: player 2's copy runs these patches too (inlined by class name), always inside one of
    // Router's calls into it, and its records come from player 2's loader.
    private static boolean mine(Class<?> c) {
        return c.getClassLoader() == Router.class.getClassLoader();
    }

    private static boolean ready() {
        // Player 2's copy of Blood FX loads its own copy of this class (it names bloodfx.*); only the shared one acts.
        if (failed || !mine(Mirror.class) || !Router.active()) return false;
        try {
            if (inside == null) {
                inside = Router.class.getDeclaredMethod("inside");
                inside.setAccessible(true);
                secondField = Router.class.getDeclaredField("second");
                secondField.setAccessible(true);
            }
            if ((Boolean) inside.invoke(null)) return false;
            ClassLoader second = (ClassLoader) secondField.get(null);
            if (second == null) return false;
            if (second != bound) bind(second);
            return true;
        } catch (Throwable t) {
            fail(t);
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static void bind(ClassLoader second) throws Exception {
        ClassLoader app = Router.class.getClassLoader();
        Class<?> fx1 = Class.forName(FX, false, app), fx2 = Class.forName(FX, true, second);
        if (fx1 == fx2) throw new IllegalStateException("player 2's view has no copy of Blood FX");
        pools1 = (Queue<?>) stat(fx1, "pools");
        inbox2 = (Queue<Object>) stat(fx2, "inbox");
        pools2 = (Queue<Object>) stat(fx2, "pools");
        spawn2 = canonical(Class.forName(FX + "$Spawn", true, second));
        pool2 = canonical(Class.forName(FX + "$Pool", true, second));
        settings.clear();
        Field clear1 = fx1.getDeclaredField("clearRequested"), clear2 = fx2.getDeclaredField("clearRequested");
        clear1.setAccessible(true);
        clear2.setAccessible(true);
        settings.add(new Field[] { clear1, clear2 }); // "clear blood": read before player 1's step resets it
        for (String name : SETTINGS) {
            Class<?> c1, c2;
            try {
                c1 = Class.forName(name, false, app);
                c2 = Class.forName(name, true, second);
            } catch (ClassNotFoundException e) {
                continue; // that mod is not installed
            }
            if (c1 == c2) continue;
            for (Field f1 : c1.getDeclaredFields()) {
                int m = f1.getModifiers();
                if (!Modifier.isPublic(m) || !Modifier.isStatic(m) || Modifier.isFinal(m)) continue;
                if (!f1.getType().isPrimitive() && f1.getType() != String.class) continue;
                try {
                    Field f2 = c2.getDeclaredField(f1.getName());
                    if (f2.getType() != f1.getType() || Modifier.isFinal(f2.getModifiers())) continue;
                    f1.setAccessible(true);
                    f2.setAccessible(true);
                    settings.add(new Field[] { f1, f2 });
                } catch (NoSuchFieldException ignored) {
                }
            }
        }
        bound = second;
        log("player 2's view gets player 1's blood (" + settings.size() + " settings followed)");
    }

    private static Object stat(Class<?> c, String name) throws Exception {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(null);
    }

    private static Constructor<?> canonical(Class<?> record) throws Exception {
        RecordComponent[] rc = record.getRecordComponents();
        Class<?>[] types = new Class<?>[rc.length];
        for (int i = 0; i < rc.length; i++) types[i] = rc[i].getType();
        Constructor<?> k = record.getDeclaredConstructor(types);
        k.setAccessible(true);
        return k;
    }

    // A record from player 1's copy rebuilt as the same record in player 2's copy (same components, same order).
    private static Object copy(Object record, Constructor<?> into) throws Exception {
        RecordComponent[] rc = record.getClass().getRecordComponents();
        Object[] args = new Object[rc.length];
        for (int i = 0; i < rc.length; i++) {
            Method get = rc[i].getAccessor();
            get.setAccessible(true);
            args[i] = get.invoke(record);
        }
        return into.newInstance(args);
    }

    private static void fail(Throwable t) {
        if (failed) return;
        failed = true;
        log("off after an error, player 2's view shows no blood: " + t);
        t.printStackTrace(System.out);
    }

    private static void log(String s) { System.out.println("[ViewpointSplit BloodFX] " + s); }
}
