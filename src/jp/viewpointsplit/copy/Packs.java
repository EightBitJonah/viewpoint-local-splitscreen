package jp.viewpointsplit.copy;

import java.lang.reflect.Method;
import java.util.Map;

import jp.viewpointsplit.core.Part;
import jp.viewpointsplit.core.Players;
import jp.viewpointsplit.core.Split;
import jp.viewpointsplit.route.Calls;

// Model packs (the 3D models of objects and items) are loaded ONCE and used by both copies of Viewpoint: the pack
// classes named in ShareSets are loaded parent-first by SecondLoader, so player 2's copy sees player 1's objects.
// WHY: each copy loading every pack cost about 760 MiB of GPU memory for the same models in the same GL context.
// What still has to be per copy is handed over here: models that settle (each is handed out once), and each model's
// PackTexture (it draws through its own copy's draw state).
public final class Packs {
    private Packs() {}

    /** Her copy started (again): settled models queued before she left belong to caches that started over. */
    public static void restarted() { settledFor2.clear(); }

    /** Her parked copy let go of its caches: its pack textures go with them. */
    public static void released() { textures2.clear(); }

    private static final java.util.List<String[]> packs = new java.util.ArrayList<>();

    /** Player 2's copy uses player 1's model packs (SecondLoader.SHARED), so there is nothing to hand over. */
    public static boolean shared() { return Split.second() instanceof SecondLoader s && s.sharesPacks(); }

    /** A pack the stock copy accepted: keep it for the second copy, and hand it over now if that copy is running. */
    public static void packRegistered(String a, String b) {
        if (Split.inside()) return; // the second copy's own register, from the replay below
        synchronized (packs) { packs.add(new String[] { a, b }); }
        if (Split.ready() && !Split.broken() && !shared()) Calls.call("viewpoint.packs.ModelPacks", "register", new Object[] { a, b });
    }

    public static void replay() throws Exception {
        if (shared()) {
            Split.log("model packs shared with player 2's view (loaded once)");
            return;
        }
        String[][] all;
        synchronized (packs) { all = packs.toArray(new String[0][]); }
        for (String[] p : all) Calls.method("viewpoint.packs.ModelPacks", "register", 2).invoke(null, (Object) p[0], (Object) p[1]);
        if (all.length > 0) Split.log("model packs handed to player 2's view: " + all.length);
    }

    // ---- settled model packs, handed to both copies (Patch_PackSettled, SecondLoader's rewrite of ModelWaits) ----

    private static final java.util.concurrent.ConcurrentLinkedQueue<Object> settledFor2 = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static final long SETTLED_IDLE_NANOS = 500_000_000L;
    private static volatile long settled1At;
    private static final ThreadLocal<boolean[]> pumping = ThreadLocal.withInitial(() -> new boolean[1]);
    private static volatile Method realSettled;

    /** Each return of the shared PackModels.settled: player 2's copy gets its own copy of the model. */
    public static void settled1(Object model) {
        if (!shared()) return; // not shared: each copy has its own PackModels and this runs in both
        if (!pumping.get()[0]) settled1At = System.nanoTime(); // player 1's ModelWaits is polling
        if (model != null && Split.ready() && !Split.broken()) settledFor2.add(model);
    }

    /**
     * PackModels.settled as player 2's ModelWaits sees it. While player 1's copy polls the queue (it does each frame
     * it draws in 3D), its models arrive through settled1. When it does not (player 1 in isometric view), take them
     * from the queue here; settled1 still hands each over. Player 1's copy starts its caches over when it is back in 3D.
     */
    public static Object settled2() {
        Object m = settledFor2.poll();
        if (m != null || System.nanoTime() - settled1At < SETTLED_IDLE_NANOS) return m;
        boolean[] p = pumping.get();
        p[0] = true;
        try {
            Method real = realSettled;
            if (real == null) realSettled = real = Class.forName("viewpoint.render.PackModels", true, Split.class.getClassLoader()).getMethod("settled");
            real.invoke(null);
        } catch (Throwable t) {
            Calls.failedAt("viewpoint.render.PackModels", "settled", t);
        } finally {
            p[0] = false;
        }
        return settledFor2.poll();
    }

    // ---- shared model packs' textures (0.1.7: SecondLoader's rewrite of PackModel.texture() in player 2's copy) ----

    // PackModel.texture() makes the model's PackTexture once, from player 1's copy (PackModel is shared). PackTexture
    // draws through its copy's ModelMeshes and ModelDraws, so player 2's copy needs one of its own class for each
    // model: made here on first use, kept until she leaves (a few hundred small objects at most).
    private static final Map<Object, Object> textures2 = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile java.lang.reflect.Constructor<?> texture2Make;

    /** Player 2's copy's PackTexture for this shared model. */
    public static Object texture2(Object model) {
        if (model == null) return null;
        Object t = textures2.get(model);
        if (t != null) return t;
        try {
            java.lang.reflect.Constructor<?> make = texture2Make;
            if (make == null) {
                make = Class.forName("viewpoint.render.PackTexture", true, Split.second()).getDeclaredConstructor(model.getClass());
                make.setAccessible(true);
                texture2Make = make;
            }
            Object made = make.newInstance(model);
            t = textures2.putIfAbsent(model, made);
            return t != null ? t : made;
        } catch (Throwable e) {
            throw new IllegalStateException("player 2's view cannot make a pack texture", e);
        }
    }
}
