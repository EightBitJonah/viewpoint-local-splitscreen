package jp.viewpointsplit.view;

import java.util.Locale;

import zombie.characters.IsoGameCharacter;
import zombie.characters.IsoPlayer;

import jp.viewpointsplit.core.Players;
import jp.viewpointsplit.core.Split;
import jp.viewpointsplit.route.Calls;

// Player 2's first switch into first person without freezing the game (Workshop report 2026-11-17: "switching player 2
// into viewpoint mode stalls the whole client for 2-3 minutes; player 1 transitions smoothly").
//
// Why it froze: Viewpoint prepares its renderer (shader programs, renderer steps) ahead, while the save loads, but only
// while Onboarding.mayPrepare() says yes. That needs Collector.done(), which only viewpoint.Main starts. Player 2's copy
// never runs Main (nor Hooks.playStarted, so not Onboarding.playStarted either), so in her copy mayPrepare was always
// false and so was Warmup.rendererWanted(). Then:
//   - nothing prepared her renderer in the background, and
//   - ViewSwitch.toggle skipped Viewpoint's own wait ("Preparing first person") and switched at once,
// so her first first-person frame ran WorldRenderer.begin -> prepare(Long.MAX_VALUE): the whole renderer start in one
// call on the render thread, both players frozen until it was done. 305 ms on the test machine (137 programs from the
// disk cache); minutes on a machine that compiles them from source.
//
// What changes, in her copy only (copy.Rewrite):
//   1. Onboarding.mayPrepare() -> mayPrepare2(): player 1's copy's answer. Same machine, same settings, and player 1's
//      copy has run the checks. Her renderer now prepares a little each frame from the moment she joins (Warmup's
//      own 3 ms step, through the forwarded Hooks.frameSwapped).
//   2. ViewSwitch.toggle(character, in) from FP and ViewHold -> toggle2(). Asked into first person before her renderer
//      is ready, she stays in the isometric view and the switch waits here: her Warmup steps with its loading-screen
//      budget meanwhile (12 ms a frame, shader programs compiled ahead on the driver's threads), and frame() switches
//      her once it is ready. Nothing blocks. Otherwise it does what her copy did before: FP.switchView at once
//      (ViewSwitch.toggle always went there for her, since her rendererReady() was always false).
//   3. (Removed 2026-12-05, REBUILD.md 21.) IsoUpkeep's Warmup.rendererReady() was forced false in her copy, so she
//      never kept her first-person world built while isometric; FP.switchView then threw it away on every switch back
//      (FP.resetCaches when !IsoUpkeep.fresh()), a stall on slow machines. She now keeps it built, as player 1 does.
// Her progress is shown in her part of the screen by media/lua/client/ViewpointSplit_FirstWait.lua (status2).
//
// Not used on purpose: Viewpoint's own wait (ViewSwitch.startWaiting). It runs FrameAhead's world build, which builds
// for IsoPlayer.players[0] and holds the switch up to 45 s after the renderer is ready, sets ViewWait (which hides keys
// and makes LoadingFrames swap buffers on its own), and its bar is drawn by her SettingsWindow, which never runs.
public final class FirstWait {
    private FirstWait() {}

    // Same as ViewSwitch's own give-up time for a wait whose renderer makes no progress.
    private static final long STALLED_NANOS = 120_000_000_000L;

    private static volatile boolean pending;
    private static long since, movedAt;
    private static float lastShare = -1;
    private static int lastMade = -1;
    private static java.lang.reflect.Field warmupLoading;
    private static boolean boostFailed;

    // ---- 1. her prepare gate ----

    /** Her copy's Onboarding.mayPrepare(): player 1's copy's answer. */
    public static boolean mayPrepare2() {
        return viewpoint.platform.Onboarding.mayPrepare();
    }

    // ---- 2. her switch ----

    /** Her copy's ViewSwitch.toggle(character, in), from FP (key, pad, wheel) and ViewHold. Her game thread, inside her copy. */
    public static void toggle2(IsoGameCharacter character, boolean in) {
        if (in && pending) return; // asked again while waiting (ViewHold asks every frame it is held): keep waiting
        if (!in && pending) { cancel("asked back to the isometric view"); return; }
        if (in && wantedNotReady()) {
            pending = true;
            since = movedAt = System.nanoTime();
            lastShare = -1;
            lastMade = -1;
            boost(true);
            Split.log("player 2's first person waits for her renderer to start (" + percent() + "%); she stays isometric meanwhile");
            return;
        }
        switchView(character, in);
    }

    /** UI frame end, main thread (Patch_SettingsSync): switch her in once her renderer is ready; give up on a stalled one. */
    public static void frame() {
        if (!pending || Split.inside()) return;
        IsoPlayer p = Players.p2();
        if (!Split.active() || p == null || p.isDead()) { cancel("player 2 left or died"); return; }
        long now = System.nanoTime();
        if (ready()) {
            pending = false;
            boost(false);
            Split.log(String.format(Locale.ROOT, "player 2's renderer ready after %.1f s: first person on", (now - since) * 1e-9));
            switchView(p, true);
            return;
        }
        float share = share();
        int made = made();
        if (share != lastShare || made != lastMade) { lastShare = share; lastMade = made; movedAt = now; }
        if (now - movedAt > STALLED_NANOS) cancel("her renderer made no progress in 120 s (at " + percent() + "%)");
    }

    /** Text for her progress box, or null when she isn't waiting (Lua: ViewpointSplit.View.wait2). */
    public static String status2() {
        if (!pending || Split.inside() || !Split.active()) return null;
        String s = "Preparing first person: " + percent() + "%";
        Object busy = Calls.call("viewpoint.platform.ProgramsAhead", "busy", Calls.NO_ARGS);
        int listed = intOf(Calls.call("viewpoint.platform.ProgramsAhead", "listed", Calls.NO_ARGS));
        if (Boolean.TRUE.equals(busy) && listed > 0) s += "\nShaders: " + made() + " of " + listed;
        return s;
    }

    // ---- her copy, by name ----

    private static void switchView(IsoGameCharacter character, boolean in) {
        Calls.call("viewpoint.FP", "switchView", new Object[] { character, in });
    }

    private static boolean wantedNotReady() {
        return Boolean.TRUE.equals(Calls.call("viewpoint.assets.Warmup", "rendererWanted", Calls.NO_ARGS))
                && !Boolean.TRUE.equals(Calls.call("viewpoint.assets.Warmup", "rendererReady", Calls.NO_ARGS));
    }

    /**
     * Ready to switch: started, or its start is over and failed (preparedShare 1, not started). A failed start is left
     * to her copy, as for player 1: begin() reports it, her SceneDrawer fails, Split.secondFailed puts her on vanilla.
     */
    private static boolean ready() {
        return Boolean.TRUE.equals(Calls.call("viewpoint.render.WorldRenderer", "started", Calls.NO_ARGS)) || share() >= 1f
                || !Boolean.TRUE.equals(Calls.call("viewpoint.assets.Warmup", "rendererWanted", Calls.NO_ARGS));
    }

    private static float share() {
        Object r = Calls.call("viewpoint.render.WorldRenderer", "preparedShare", Calls.NO_ARGS);
        return r instanceof Float f ? f : 0f;
    }

    private static int made() { return intOf(Calls.call("viewpoint.platform.ProgramsAhead", "made", Calls.NO_ARGS)); }

    private static int percent() { return Math.round(Math.min(1f, share()) * 100f); }

    private static int intOf(Object r) { return r instanceof Integer i ? i : 0; }

    /**
     * Her Warmup.loading: true gives her Warmup.step the loading screen's budget (12 ms a frame instead of 3) and lets it
     * compile shader programs ahead in parallel (ProgramsAhead.beforeStart). Only while she waits, so the rest of the
     * time her background preparing costs player 1 no more than Viewpoint's own in-game step. Nothing else in her copy
     * reads it but WarmupBar, which her copy never draws.
     */
    private static void boost(boolean on) {
        if (boostFailed) return;
        try {
            java.lang.reflect.Field f = warmupLoading;
            if (f == null) {
                f = Class.forName("viewpoint.assets.Warmup", true, Split.second()).getDeclaredField("loading");
                f.setAccessible(true);
                warmupLoading = f;
            }
            f.setBoolean(null, on);
        } catch (Throwable t) {
            boostFailed = true; // she still prepares, at the 3 ms step
            Split.log("cannot speed up player 2's renderer start: " + t);
        }
    }

    private static void cancel(String why) {
        if (!pending) return;
        pending = false;
        boost(false);
        Split.log(String.format(Locale.ROOT, "player 2's first person no longer waits: %s (after %.1f s)", why, (System.nanoTime() - since) * 1e-9));
    }
}
