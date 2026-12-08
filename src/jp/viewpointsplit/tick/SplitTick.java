package jp.viewpointsplit.tick;

import java.lang.reflect.Field;

import jp.viewpointsplit.core.Part;
import jp.viewpointsplit.core.Players;
import jp.viewpointsplit.core.Split;
import jp.viewpointsplit.view.CursorPass;
import zombie.characters.IsoPlayer;
import zombie.core.skinnedmodel.model.ModelOutlines;
import zombie.core.sprite.SpriteRenderState;
import zombie.core.textures.TextureDraw;

// Viewpoint 0.1.7's fixed tick in split-screen (2026-11-17). Read docs/REBUILD.md section 12 first.
//
// WHAT 0.1.7 DOES ALONE: the game steps at a fixed 30 Hz (viewpoint.game.FixedTick) and, between steps, the render
// thread replays the last recorded frame (FrameBetween.play -> SpriteRenderer.buildStateDrawBuffer) while each
// first-person SceneDrawer in it redraws with a fresh camera. The view runs at the GPU's rate; the game's expensive
// update runs 30 times a second. That is most of 0.1.7's speed over 0.1.6.
//
// WHY IT WAS OFF IN SPLIT-SCREEN (every session's log since 2026-11-04: "fixed tick: off, more than one local
// player"; and "frames between the game's: none while a frame holds viewpoint.SceneDrawer"):
//   1. FixedTick.why refuses when IsoPlayer.numPlayers > 1.
//   2. FrameBetween.check replays a frame only if every generic drawer in it is one it knows by `instanceof`. Her
//      copy's SceneDrawer is her loader's class, so the frame is refused.
//   3. Both copies ran FrameBetween.frame, which sets GAME-WIDE state (RenderThread.setWaitForRenderState,
//      UIManager.useUiFbo via UiOffscreen) every frame. Hers ran last, so whatever she said won.
//   4. Hooks.renderStateTaken was forwarded to her copy even with no new state (null), where her FrameBetween.taken
//      could wait up to 50 ms on the render thread, or, once (2) is solved, play the frame a second time.
//
// THE FIX: player 1's copy alone owns the game-wide pacing; it may decouple only when the WHOLE split frame can be
// replayed, i.e. both players are in first person and her copy runs (both()). Then:
//   - her FrameBetween.frame is skipped; player 1's is told "decouple" only when both() (frameArg);
//   - FixedTick.why's "more than one local player" becomes Viewpoint's own next answer when both() (why);
//   - FrameBetween.check also accepts her copy's drawers, by name, plus our CursorPass viewport drawers (check);
//   - renderStateTaken reaches her copy only with a new state (her frame timing), never null (Patch_RenderStateTaken);
//   - the UI-only frames between steps (UiBetween) stay off with two players (uiBetween): they rerun the game's whole
//     UI update, pin the current player to player 1 and rewrite every controller's pressed/was-pressed edges. That is
//     the likeliest home of 2026-11-13's "player 2 presses A forever", and the speed is not there: with them off the
//     game's menus refresh at the 30 Hz step while both 3D views run at full rate.
// Anything else (one player, her in the isometric view, her copy not started) answers exactly what Viewpoint would
// alone, or what 1.3.0 did. -Dvpsplit.fixedTick=false, or any failure here (Part.TICK), goes back to 1.3.0's pacing.
public final class SplitTick {
    private SplitTick() {}

    private static final String TWO_PLAYERS = "more than one local player";
    // FixedTick.why's next answer after the player count (0.1.7 final; watched in tools/hook_bodies.txt).
    private static final String NOT_DECOUPLED = "first person is not drawn decoupled (the isometric view, or debug.frameBetween off)";
    private static final String BODY_JOB = "zombie.core.skinnedmodel.DeadBodyAtlas$RenderJob";
    private static final boolean DISABLED = "false".equals(System.getProperty("vpsplit.fixedTick"));

    private static volatile boolean announced;

    // ---- the one question ----

    /** Two local players, both in first person, her copy running: the whole split frame can be paced and replayed. */
    public static boolean both() {
        if (DISABLED || !Part.TICK.on() || IsoPlayer.numPlayers != 2 || Players.p2() == null) return false;
        if (!Split.active() || !herViewOn()) return false;
        if (!announced) {
            announced = true;
            Split.log("fixed tick: allowed in split-screen while both players are in first person (UI between steps off)");
        }
        return true;
    }

    private static volatile Field herEnabled;
    private static volatile ClassLoader herEnabledLoader;

    // Her copy's viewpoint.core.View.enabled (public static; View is not shared, ShareSets).
    private static boolean herViewOn() {
        ClassLoader second = Split.second();
        if (second == null) return false;
        try {
            Field f = herEnabled;
            if (f == null || herEnabledLoader != second) {
                f = Class.forName("viewpoint.core.View", false, second).getField("enabled");
                herEnabled = f;
                herEnabledLoader = second;
            }
            return f.getBoolean(null);
        } catch (Throwable t) {
            Part.TICK.off("cannot read player 2's view state: " + t);
            return false;
        }
    }

    // ---- the patches' answers (site: the copy the advice runs in, see Split.herClass) ----

    private static volatile java.lang.reflect.Method stockFrame;

    /**
     * FrameBetween.frame entry; true skips the call. Her copy: always skipped (she never sets the game-wide render
     * pacing or UI buffer). Player 1's copy, two players, asked to decouple but the split frame cannot be replayed:
     * this makes the call frame(false) itself (that inner call passes straight through) and skips the original.
     */
    public static boolean frameEnter(boolean decouple, Class<?> site) {
        if (Split.herClass(site)) return true;
        if (!decouple || IsoPlayer.numPlayers < 2 || both()) return false;
        try {
            java.lang.reflect.Method m = stockFrame;
            if (m == null) {
                m = Class.forName("viewpoint.FrameBetween", false, site.getClassLoader()).getDeclaredMethod("frame", boolean.class);
                m.setAccessible(true);
                stockFrame = m;
            }
            m.invoke(null, false);
            return true;
        } catch (Throwable t) {
            // Fallback: let Viewpoint's own call through, as 1.3.0 did.
            Part.TICK.off("could not hold player 1's view to one frame a step: " + t);
            return false;
        }
    }

    /** FixedTick.why's answer: "more than one local player" is lifted while both() holds. */
    public static String why(String why, boolean decoupled) {
        if (!TWO_PLAYERS.equals(why) || !both()) return why;
        return decoupled ? "" : NOT_DECOUPLED;
    }

    /** UiBetween.ready's answer: no UI-only frames between steps with two local players (see the header). */
    public static boolean uiBetween(boolean ready) {
        return ready && IsoPlayer.numPlayers < 2;
    }

    /**
     * FrameBetween.check's answer in player 1's copy: Viewpoint's own rule, by class name, so that her copy's
     * SceneDrawer, OverWorldDrawer and ViewSwitch.Picture count like player 1's, and the viewport drawers of
     * view.CursorPass are accepted. A frame with anything else in it is still not replayed.
     */
    public static boolean check(boolean ok, SpriteRenderState state, Class<?> site) {
        if (ok || state == null || Split.herClass(site) || !both()) return ok;
        try {
            boolean scene = false;
            for (int i = 0; i < state.numSprites; i++) {
                TextureDraw draw = state.sprite[i];
                if (draw.type == TextureDraw.Type.DrawImGui) return false;
                TextureDraw.GenericDrawer drawer = draw.type == TextureDraw.Type.DrawModel ? draw.drawer : null;
                if (drawer == null || drawer instanceof ModelOutlines.Drawer || CursorPass.ours(drawer)) continue;
                String name = drawer.getClass().getName();
                if (name.equals("viewpoint.SceneDrawer")) { scene = true; continue; }
                if (name.equals("viewpoint.OverWorldDrawer") || name.equals("viewpoint.ViewSwitch$Picture")) continue;
                if (name.equals(BODY_JOB) && bodyDone(drawer)) continue;
                return false; // anything else (a corpse picture still being made included), as Viewpoint does
            }
            return scene;
        } catch (Throwable t) {
            Part.TICK.off("could not check a split frame for replay: " + t);
            return false;
        }
    }

    private static volatile Field bodyDone;

    // The game's corpse picture job: replayable once drawn (done == 1), as FrameBetween.bodyDrawn reads it.
    private static boolean bodyDone(TextureDraw.GenericDrawer job) throws ReflectiveOperationException {
        Field f = bodyDone;
        if (f == null) {
            f = job.getClass().getDeclaredField("done");
            f.setAccessible(true);
            bodyDone = f;
        }
        return f.getInt(job) == 1;
    }
}
