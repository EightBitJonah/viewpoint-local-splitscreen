package jp.viewpointsplit.route;

import java.lang.reflect.Method;
import java.util.Map;

import jp.viewpointsplit.core.Part;
import jp.viewpointsplit.core.Players;
import jp.viewpointsplit.core.Split;
import jp.viewpointsplit.sound.Sound;

// Calls into player 2's copy of Viewpoint, by class and method name (her classes are another loader's, so they can
// only be reached by reflection). The generated patches use fwd / route / orZ; hand-written code uses call / tryCall.
//
// Failure handling (rebuild, 2026-11; see core.Part):
//   - the first failure of a call site is logged with its stack, as before;
//   - a site that has failed SITE_LIMIT times is switched off: later calls return FAILED at once, so the caller's
//     fallback applies without another exception (before, a broken hook threw on every call, every frame);
//   - when the site's part (HookParts) is not VIEW, that part goes off too, so the whole feature falls back cleanly
//     instead of half of it. A VIEW site never takes the view down: only Split does that.
public final class Calls {
    // class -> "name/argc" -> method in the second copy. Lookups reuse the patches' constant strings, so the hot path
    // (hooks fired per character per frame) neither builds a key nor takes a lock.
    private static final Map<String, Map<String, Method>> methods = new java.util.concurrent.ConcurrentHashMap<>();
    public static final Object[] NO_ARGS = {};
    /** tryCall's answer when the call threw (or its site is off). */
    public static final Object FAILED = new Object();
    static final int SITE_LIMIT = 30;
    // site ("class.name") -> failures so far; a site at SITE_LIMIT is off. Only touched after a failure.
    private static final Map<String, int[]> failures = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile boolean anyOff; // the hot path pays for the off lookup only once some site is off
    private static final Map<String, java.util.Set<String>> off = new java.util.concurrent.ConcurrentHashMap<>();
    private static long routed, forwarded, lastReport;

    private Calls() {}

    /** Fire-and-forget: run the same hook in the second copy. */
    public static void fwd(String cls, String name, Object... args) {
        if (Split.inside() || !Split.active()) return;
        forwarded++;
        call(cls, name, args);
    }

    /** fwd for hooks without arguments (modelSlotUpdated, frameSwapped, ...): no varargs array a call. */
    public static void fwd(String cls, String name) {
        if (Split.inside() || !Split.active()) return;
        forwarded++;
        call(cls, name, NO_ARGS);
    }

    /**
     * Run the hook in the second copy and return its result, or {@code fallback} if it threw. A null result is passed
     * on as it is: Viewpoint's picks answer null on purpose ("aimed at nothing", MouseTargets.picked), and the stock
     * copy hands that null straight to the game, so treating it as a failure let player 2 open the vanilla pick.
     */
    public static Object route(Object fallback, String cls, String name, Object... args) {
        routed++;
        Object r = tryCall(cls, name, args);
        report();
        return r == FAILED ? fallback : r;
    }

    public static boolean routeZ(boolean fallback, String cls, String name, Object... a) { return (Boolean) route(fallback, cls, name, a); }
    public static int routeI(int fallback, String cls, String name, Object... a) { return (Integer) route(fallback, cls, name, a); }
    public static float routeF(float fallback, String cls, String name, Object... a) { return (Float) route(fallback, cls, name, a); }

    /** Both copies have a say: true if either does. */
    public static boolean orZ(boolean primary, String cls, String name, Object... a) {
        if (Split.inside() || !Split.active()) return primary;
        Object r = call(cls, name, a);
        return primary || Boolean.TRUE.equals(r);
    }

    /** Call a static method of her copy; null if it threw (or returned null). */
    public static Object call(String cls, String name, Object[] args) {
        Object r = tryCall(cls, name, args);
        return r == FAILED ? null : r;
    }

    /** As call, but a call that threw answers FAILED, so callers can tell it from a void method or a null result. */
    public static Object tryCall(String cls, String name, Object[] args) {
        if (anyOff) {
            java.util.Set<String> dead = off.get(cls);
            if (dead != null && dead.contains(name)) return FAILED;
        }
        Split.enter();
        try {
            return method(cls, name, args.length).invoke(null, args);
        } catch (Throwable t) {
            failed(cls, name, t instanceof java.lang.reflect.InvocationTargetException ? t.getCause() : t);
            return FAILED;
        } finally {
            Split.leave();
        }
    }

    private static void failed(String cls, String name, Throwable cause) {
        String site = cls + "." + name;
        int[] n = failures.computeIfAbsent(site, k -> new int[1]);
        int count;
        synchronized (n) { count = ++n[0]; }
        if (count == 1) {
            Split.log("second view error in " + site + ": " + cause);
            if (cause != null) cause.printStackTrace(System.out);
        }
        if (count != SITE_LIMIT) return;
        off.computeIfAbsent(cls, k -> java.util.concurrent.ConcurrentHashMap.newKeySet()).add(name);
        anyOff = true;
        Part part = HookParts.of(cls, name);
        Split.log("second view: " + site + " failed " + SITE_LIMIT + " times and is no longer called (" + cause + ")");
        if (part != Part.VIEW) part.off(site + " keeps failing: " + cause);
    }

    /** A failure outside a routed call (hand-written code that caught something): counted against the same limits. */
    public static void failedAt(String cls, String name, Throwable cause) { failed(cls, name, cause); }

    // Matches on argument count too: some names are overloaded (LiveSettings.load() and load(Properties)). The name
    // key is only built on a miss; hits look up the patches' own constant strings.
    public static Method method(String cls, String name, int argc) throws Exception {
        Map<String, Method> byName = methods.get(cls);
        if (byName == null) byName = methods.computeIfAbsent(cls, k -> new java.util.concurrent.ConcurrentHashMap<>());
        Method m = byName.get(name);
        if (m != null && m.getParameterCount() == argc) return m;
        String key = name + "/" + argc;
        m = byName.get(key);
        if (m != null) return m;
        for (Method c : Class.forName(cls, true, Split.second()).getDeclaredMethods())
            if (c.getName().equals(name) && c.getParameterCount() == argc && java.lang.reflect.Modifier.isStatic(c.getModifiers())) { m = c; break; }
        if (m == null) throw new NoSuchMethodException(cls + "#" + key);
        m.setAccessible(true);
        byName.putIfAbsent(key, m);
        byName.putIfAbsent(name, m); // the first arity seen gets the allocation-free slot
        return m;
    }

    private static void report() {
        long now = System.nanoTime();
        if (now - lastReport < 30_000_000_000L) return;
        lastReport = now;
        Split.log("routed " + routed + " / forwarded " + forwarded + " calls to player 2's view in the last 30s");
        Sound.report(Players.p2());
        routed = forwarded = 0;
    }
}
