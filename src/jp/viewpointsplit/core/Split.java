package jp.viewpointsplit.core;

import java.lang.reflect.Method;
import java.net.URL;

import jp.viewpointsplit.copy.Packs;
import jp.viewpointsplit.copy.SecondLoader;
import jp.viewpointsplit.route.Calls;
import jp.viewpointsplit.settings.Settings;

// The life of player 2's copy of Viewpoint: loaded on her first render pass, parked when she leaves (its caches let
// go), running again when she is back. Lives in the game's class loader, so both copies of Viewpoint and every
// inlined patch see the same state.
//
// How split-screen works at all (the one mechanism the whole mod rests on):
//   Viewpoint is written for one local player ("player 0") and keeps its state in statics. Its add-on API forbids
//   class loaders and has no notion of a second view, so this mod cannot be a managed add-on. Instead copy.SecondLoader
//   loads a second, private copy of every Viewpoint class for player 2 and rewrites the few spots that say "player 0".
//   The game only ever calls player 1's copy (Viewpoint's patches are inlined into game classes once), so the patches
//   in this package sit on Viewpoint's hook methods and send each call to the copy it is for: core.Players decides
//   whose call it is, route.Calls makes the call into her copy.
//
// "inside": while a thread runs code in her copy, our patches must not route again (her copy's hook classes carry the
// same patches as player 1's, since patches match by class name). depth counts that per thread.
public final class Split {
    private static volatile ClassLoader second;
    private static volatile boolean ready;
    // >0 while this thread is running code inside the second copy; stops patches re-routing into it
    private static final ThreadLocal<int[]> depth = ThreadLocal.withInitial(() -> new int[1]);

    private Split() {}

    // ---- state ----

    /** True while this thread runs code inside player 2's copy. */
    public static boolean inside() { return depth.get()[0] > 0; }

    /** Mark this thread as inside her copy (pair with leave in a finally). */
    public static void enter() { depth.get()[0]++; }

    public static void leave() { depth.get()[0]--; }

    /** How deep this thread is inside her copy (0 = not inside). */
    public static int depth() { return depth.get()[0]; }

    /**
     * The hook class a generated patch runs in belongs to her copy. The patches pass their own hook class as a class
     * literal (e.g. viewpoint.Hooks.class). ZombieBuddy inlines advice (ByteBuddy Advice.to), so that literal resolves in
     * the class the advice was inlined into: player 1's viewpoint.Hooks in his copy, hers in her copy (SecondLoader
     * defines viewpoint.* child-first). Proven offline with a two-loader ByteBuddy test on 2026-11-17 (docs/REBUILD.md L15).
     */
    public static boolean herClass(Class<?> hookClass) { return hookClass != null && hookClass.getClassLoader() == second; }

    /** Her copy's class loader, or null before it is loaded. */
    public static ClassLoader second() { return second; }

    public static boolean ready() { return ready; }

    /** The whole copy is off for the session (it failed to start, or Viewpoint switched it off). */
    public static boolean broken() { return !Part.VIEW.on(); }

    /** True once the second copy is running and player 2 exists. */
    public static boolean active() {
        if (!ready || broken()) return false;
        if (Players.p2() == null) {
            ready = false;
            releasePending = true; // releaseParked, on the next UI frame
            log("player 2 left; second view parked");
            HeapRoom.split(false);
            return false;
        }
        return true;
    }

    /** Player 2's copy's class loader while it runs and this thread is not inside it, else null (for add-on mods). */
    public static ClassLoader secondCopy() { return !inside() && active() ? second : null; }

    public static void log(String s) { System.out.println("[ViewpointSplit] " + s); }

    // ---- start ----

    // The Viewpoint release line this build's hooks were made for. The other line has different hooks, and a copy of it
    // would run half-patched, so player 2 stays vanilla and the log says which build to use instead.
    public static final String VIEWPOINT_SERIES = "0.1.7";

    /** Viewpoint's own version (viewpoint/build.properties in its jar), or null if it cannot be read. */
    public static String viewpointVersion() {
        try (java.io.InputStream in = Class.forName("viewpoint.FP").getResourceAsStream("/viewpoint/build.properties")) {
            if (in == null) return null;
            java.util.Properties p = new java.util.Properties();
            p.load(in);
            return p.getProperty("version");
        } catch (Throwable t) {
            return null;
        }
    }

    /** First player-2 render pass, game thread (where stock Viewpoint starts too): load and start her copy. */
    public static synchronized void start() {
        if (ready || broken()) return;
        String vp = viewpointVersion();
        if (vp != null && !vp.startsWith(VIEWPOINT_SERIES)) {
            Part.VIEW.off("this build is for Viewpoint " + VIEWPOINT_SERIES + ".x, but Viewpoint " + vp + " is loaded");
            return;
        }
        try {
            if (second == null) {
                URL jar = Class.forName("viewpoint.FP").getProtectionDomain().getCodeSource().getLocation();
                second = new SecondLoader(jar, Split.class.getClassLoader());
                log("second Viewpoint loaded from " + jar);
            }
            enter();
            try {
                // Settings first, as SettingsWindow.update does for the stock copy each UI frame (all three run once).
                // Without them the second copy never reads viewpoint-live.properties, so its setup screen counts as
                // unfinished and first person never switches on.
                m("viewpoint.platform.Graphics", "start", 0).invoke(null);
                m("viewpoint.platform.Keys", "start", 0).invoke(null);
                m("viewpoint.platform.LiveSettings", "load", 0).invoke(null);
                // Game sounds load through the stock copy, so a second pre-decoded sound cache is ~128 MiB never used.
                // put() changes the in-memory value only; nothing in the second copy saves settings.
                m("viewpoint.platform.LiveSettings", "put", 2).invoke(null, "assets.soundFiles", "false");
                // As SettingsWindow.update does next for the stock copy: list the shader packs and re-apply the saved
                // pick. Without it the saved pack (e.g. trueweathers) is not a known choice yet and the second copy
                // draws the plain default pack: no pack passes, no eye adaptation, black at night.
                m("viewpoint.platform.Graphics", "update", 0).invoke(null);
                Settings.forceOff(); // after update, so every listed pack's upscaling is there to switch off
                // ...then, as SettingsWindow.update goes on to do: controller binds and glyphs, and Graphics.changed,
                // which is what actually switches to the chosen pack with its presets and options.
                // (Not LiveSettings.save: the second copy never writes the settings file.)
                m("viewpoint.platform.PadGlyphs", "update", 0).invoke(null);
                m("viewpoint.platform.PadBinds", "refresh", 0).invoke(null);
                m("viewpoint.platform.Graphics", "changed", 0).invoke(null);
                Packs.replay();
                // Same start-up the stock copy gets from its own hooks; gameLoaded also clears stale caches on re-join.
                m("viewpoint.Hooks", "gameLoaded", 0).invoke(null);
                m("viewpoint.assets.Warmup", "playStarted", 0).invoke(null);
                m("viewpoint.game.AnimalSets", "load", 0).invoke(null);
            } finally {
                leave();
            }
            Settings.restarted(); // a fresh copy: let the next sync bring it in line with player 1 again
            Packs.restarted(); // from before she left: her caches started over
            releasePending = false; // back before her caches were let go: keep them
            drainFrames = 0;
            ready = true;
            log("second view ready for player 2");
            HeapRoom.split(true); // let the heap give unused memory back while two play (core/HeapRoom)
        } catch (Throwable t) {
            // never retry a failed start every frame
            Part.VIEW.off("second view failed to start: " + t);
            t.printStackTrace(System.out);
        }
    }

    private static Method m(String cls, String name, int argc) throws Exception { return Calls.method(cls, name, argc); }

    // ---- player 2's Viewpoint switched itself off ----

    private static java.lang.reflect.Field drawerFailed;
    private static boolean drawerUnknown;

    /**
     * Viewpoint switches a copy off for good after an error while drawing (SceneDrawer.fail). Player 2's copy then
     * draws nothing and places nothing, but routing went on: her hooks still went to it, so her view stayed blank and
     * the sounds near her (listener, emitters) were left to a copy that no longer placed them. Once a UI frame: stop
     * routing to it, so she falls back to the game's own view and sound until the game restarts.
     */
    public static boolean secondFailed() {
        if (drawerUnknown) return false;
        try {
            java.lang.reflect.Field f = drawerFailed;
            if (f == null) {
                f = Class.forName("viewpoint.SceneDrawer", false, second).getDeclaredField("failed");
                f.setAccessible(true);
                drawerFailed = f;
            }
            if (!f.getBoolean(null)) return false;
        } catch (Throwable t) {
            drawerUnknown = true;
            log("cannot watch player 2's view for errors: " + t);
            return false;
        }
        Part.VIEW.off("player 2's Viewpoint stopped after an error (the [Viewpoint] lines above)");
        return true;
    }

    // ---- letting go of a parked copy's caches (Patch_SettingsSync, Patch_ParkRelease) ----

    // Viewpoint has no teardown for a whole copy (its GL objects would leak if the loader were simply dropped, and a
    // fresh copy on re-join would leak another set), so a parked copy keeps its classes but lets go of its caches the
    // way Viewpoint itself starts over when the cell changes or the view switches (FP.resetCaches, FarWorld.clear).
    // Those retire their GPU memory to Retirement, which frees it after a GPU fence passes; the copy's own frames
    // drive that, and a parked copy has none, so the render thread drives it here for a few frames.
    // (Lesson 2026-10-14: never cap her copy's pools instead. Below the working set they thrash GPU memory until the
    // system kills the game. Share, and release on leave.)
    private static volatile boolean releasePending;
    private static volatile int drainFrames;
    private static String releasedFrom;

    /** UI frame end, main thread (where Viewpoint resets its own caches): a parked copy lets go of its caches. */
    public static void releaseParked() {
        if (!releasePending || ready || broken() || second == null || inside()) return;
        releasePending = false;
        releasedFrom = poolReport();
        Packs.released();
        Calls.call("viewpoint.FP", "resetCaches", Calls.NO_ARGS);
        Calls.call("viewpoint.far.FarWorld", "clear", Calls.NO_ARGS);
        enter();
        try {
            // CPU caches (Caches.balance's): all of them, oldest first, as far as they go.
            java.lang.reflect.Field f = Class.forName("viewpoint.platform.Caches", true, second).getDeclaredField("caches");
            f.setAccessible(true);
            Method evict = Class.forName("viewpoint.platform.Caches$Cache", true, second).getMethod("evictBefore", long.class);
            for (Object cache : new java.util.ArrayList<>((java.util.List<?>) f.get(null))) evict.invoke(cache, Long.MAX_VALUE);
        } catch (Throwable t) {
            log("could not empty player 2's CPU caches: " + t);
        } finally {
            leave();
        }
        drainFrames = 8;
    }

    /** After each frame is presented, render thread: free what the parked copy retired once the GPU is done with it. */
    public static void frameSwapped() {
        if (!inside()) Players.frameDone(); // the reticles are done for this frame (Players.reticleNow2)
        if (drainFrames <= 0 || inside()) return;
        if (ready) { drainFrames = 0; return; } // she is back: her own frames drive it again
        Calls.call("viewpoint.render.Retirement", "drawn", new Object[] { Long.MAX_VALUE });
        Calls.call("viewpoint.render.Retirement", "collect", Calls.NO_ARGS);
        if (--drainFrames == 0) log("player 2's view let go of its caches; memory MiB used/cap before:" + releasedFrom + " after:" + poolReport());
    }

    // ---- for the memory log (MemLog) ----

    /** Whether player 2's copy is loaded, running or parked, and which parts are off. */
    public static String state() {
        String off = Part.offList();
        String s = broken() ? "failed" : second == null ? "not loaded" : ready ? "in" : drainFrames > 0 ? "parked, releasing" : "parked";
        return off.isEmpty() || broken() ? s : s + " (off: " + off + ")";
    }

    /** Player 2's copy's pools, or nothing before it is loaded. */
    public static String secondPools() {
        return second == null || broken() || inside() ? "" : " | player 2:" + poolReport();
    }

    private static String poolReport() {
        Object r = Calls.call("viewpoint.platform.Pool", "report", Calls.NO_ARGS);
        if (!(r instanceof String)) return " ?";
        String s = (String) r;
        int at = s.indexOf(':');
        return at < 0 ? s : s.substring(at + 1);
    }
}
