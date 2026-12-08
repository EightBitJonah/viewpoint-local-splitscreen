package jp.viewpointsplit.route;

import java.lang.reflect.Method;
import java.util.Map;

import jp.viewpointsplit.core.Part;
import jp.viewpointsplit.core.Players;
import jp.viewpointsplit.core.Split;
import jp.viewpointsplit.route.Calls;
import zombie.UpdateSchedulerSimulationLevel;
import zombie.core.skinnedmodel.ModelManager;
import zombie.core.skinnedmodel.animation.AnimationPlayer;

// Hooks where BOTH copies of Viewpoint have a say about one shared game object, so neither "route to her copy" nor
// "run in both" is right and the two answers are merged by hand (Patch_SimLevel, Patch_ModelRate, Patch_DrawCapture).
// These are the HAND hooks of tools/gen_patches.py. tools/hook_bodies.txt records what Viewpoint's side of each one
// calls, and the check fails when that changes, because the merge below was written against that body.
public final class Merges {
    private Merges() {}

    /**
     * Zombie simulation level: Viewpoint thins out zombies far from "player 0", so the stock copy alone starves the
     * ones around player 2. Ask the second copy too and keep whichever level simulates more.
     */
    public static UpdateSchedulerSimulationLevel simLevel(UpdateSchedulerSimulationLevel stock, Object who, UpdateSchedulerSimulationLevel in) {
        if (Split.inside() || !Split.active()) return stock;
        Object r = Calls.call("viewpoint.Hooks", "simulationLevel", new Object[] { who, in });
        if (!(r instanceof UpdateSchedulerSimulationLevel)) return stock;
        UpdateSchedulerSimulationLevel second = (UpdateSchedulerSimulationLevel) r;
        return stock == null || second.ordinal() > stock.ordinal() ? second : stock; // FULL is the last constant
    }

    private static final ThreadLocal<boolean[]> capturing2 = ThreadLocal.withInitial(() -> new boolean[1]);

    /**
     * SpriteRenderer.drawGeneric for 3D object and item models (doors, furniture, floor items). Viewpoint captures
     * them into its scene while it has the game draw nearby objects. The game only reaches the stock copy's hook, so:
     * outside the second copy, offer the drawer to the second copy as well (either may capture it); inside it (the
     * second copy is the one asking the game to draw), it belongs to the second copy, not the stock one.
     */
    public static boolean drawGeneric(boolean stock, Object drawer) {
        if (Split.broken() || Split.second() == null || !Split.ready()) return stock;
        boolean[] busy = capturing2.get();
        if (busy[0]) return stock; // the second copy's own run of this patch
        if (!Split.inside() && !Split.active()) return stock;
        busy[0] = true;
        try {
            return stock || Boolean.TRUE.equals(Calls.call("viewpoint.Hooks", "skipDrawGeneric", new Object[] { drawer }));
        } finally {
            busy[0] = false;
        }
    }

    private static boolean bonesBefore;

    /** Before the stock copy's modelSlotUpdating: remember whether the game meant to update this slot's bones. */
    public static void bonesStarting(ModelManager.ModelSlot slot) {
        if (Split.inside()) return; // the second copy's own run of this patch, from bonesUpdating
        AnimationPlayer ap = slot != null && slot.character != null ? slot.character.getAnimationPlayer() : null;
        bonesBefore = ap != null && ap.updateBones;
    }

    /**
     * After it: each copy's CharacterRate may switch off bone updates for characters it is pacing. Run the second
     * copy too, then skip the update only if every copy that paces this character wanted it skipped; otherwise a
     * zombie both players can see would animate at the slower of the two rates.
     */
    public static void bonesUpdating(ModelManager.ModelSlot slot) {
        if (Split.inside() || !Split.active()) return;
        AnimationPlayer ap = slot != null && slot.character != null ? slot.character.getAnimationPlayer() : null;
        if (ap == null || !bonesBefore) { Calls.call("viewpoint.Hooks", "modelSlotUpdating", new Object[] { slot }); return; }
        merge(slot, slot.character, ap, jp.viewpointsplit.view.MixedViews.mixed(), LIVE);
    }

    /** What merge() asks of the two copies of Viewpoint: an interface so tools/tests can run merge() with fakes. */
    public interface Copies {
        /** That copy's skeleton code has just taken this animation player to pose it itself (SkeletonPort.take). */
        boolean took(boolean secondCopy, AnimationPlayer ap);
        /** Player 2's copy's Hooks.modelSlotUpdating(slot): her CharacterRate (pacing, and "posed this frame"). */
        void askHer(Object slot);
        /** That copy's CharacterRate keeps a pacing entry for this character (it draws it). */
        boolean paces(boolean secondCopy, Object character);
    }

    private static final Copies LIVE = new Copies() {
        @Override public boolean took(boolean secondCopy, AnimationPlayer ap) { return taken(secondCopy, ap); }
        @Override public void askHer(Object slot) { Calls.call("viewpoint.Hooks", "modelSlotUpdating", new Object[] { slot }); }
        @Override public boolean paces(boolean secondCopy, Object character) { return Merges.paces(secondCopy, character); }
    };

    /**
     * The merge, after player 1's copy's modelSlotUpdating has run for this slot (ap.updateBones as it left it).
     * vanillaView: one player's part is the game's own isometric view (view.MixedViews), which draws every zombie from
     * the bones the game works out, every frame.
     */
    public static void merge(Object slot, Object character, AnimationPlayer ap, boolean vanillaView, Copies copies) {
        // Viewpoint 0.1.7's skeleton code (viewpoint.sim.SkeletonPort.take) also clears updateBones: it poses this zombie
        // itself, into the AnimationPlayer both views read, and needs the game's light path (updateAnimation_NonVisualOnly),
        // which rebuilds the live track entries it reads. That is not a pacing skip: turning bones back on made the game
        // pose the zombie too and left the live entries stale when its last track finished (or when pzopt's AnimBatch
        // deferred them), and SkeletonGather threw on them: the drop to the menu of 2026-11-04. So a zombie player 1's
        // copy has taken keeps updateBones off.
        if (copies.took(false, ap)) {
            // Player 2's copy is still told (2026-12-05). Her CharacterRate.updating marks the zombie "posed this frame"
            // (entry.posedAt), and only then does her LivePoses copy its new skeleton to the graphics card
            // (ModelCapture -> LivePoses.pose(..., CharacterRate.posedNow)). Not told, she kept drawing every near zombie
            // player 1 was also drawing in its old pose while it moved: "the zombie gets stuck in animation and floats
            // at the second player; once the first player moves away far enough it goes back to normal"
            // (ForgivableSight, Workshop, 2026-12-02). It cannot take or thin the zombie a second time: her
            // SkeletonPort.updating is a stub (SecondLoader.STUBS) and her CharacterRate only ever clears
            // updateBones, which is off already.
            copies.askHer(slot);
            ap.updateBones = false;
            return;
        }
        boolean stockSkip = !ap.updateBones;
        ap.updateBones = true;
        copies.askHer(slot);
        if (copies.took(true, ap)) { ap.updateBones = false; return; }
        boolean secondSkip = !ap.updateBones;
        boolean stockPaces = copies.paces(false, character);
        boolean secondPaces = copies.paces(true, character);
        ap.updateBones = bones(vanillaView, stockSkip, secondSkip, stockPaces, secondPaces);
    }

    /**
     * The rule (tools/tests): whether the game works this character's bones out this frame. A copy in the isometric
     * view paces nothing, but the game's view there needs every frame (2026-12-05: with one player isometric, the
     * other copy's pacing, every 2nd-6th frame far off and never for baked zombies, showed in the isometric view).
     */
    public static boolean bones(boolean vanillaView, boolean stockSkip, boolean secondSkip, boolean stockPaces, boolean secondPaces) {
        if (vanillaView) return true;
        boolean wanted = (stockPaces && !stockSkip) || (secondPaces && !secondSkip) || (!stockPaces && !secondPaces);
        return wanted || !(stockSkip || secondSkip);
    }

    // Each copy's CharacterRate.entries, looked up once: this runs for every animated character.
    private static volatile java.lang.reflect.Field stockRate, secondRate;

    /** Whether that copy's CharacterRate keeps a pacing entry for this character. */
    private static boolean paces(boolean secondCopy, Object character) {
        try {
            java.lang.reflect.Field f = secondCopy ? secondRate : stockRate;
            if (f == null) {
                ClassLoader loader = secondCopy ? Split.second() : Split.class.getClassLoader();
                f = Class.forName("viewpoint.models.CharacterRate", true, loader).getDeclaredField("entries");
                f.setAccessible(true);
                if (secondCopy) secondRate = f; else stockRate = f;
            }
            return ((Map<?, ?>) f.get(null)).containsKey(character);
        } catch (Throwable t) {
            return true; // unknown: let its skip count
        }
    }

    // Each copy's viewpoint.sim.SkeletonPort.pending and its Slot.player, looked up once (absent before Viewpoint 0.1.7).
    private static volatile java.lang.reflect.Field stockPending, secondPending, stockSlotPlayer, secondSlotPlayer;
    private static volatile boolean stockNoPort, secondNoPort;

    /** Whether that copy's skeleton code has just taken this animation player to pose it itself (SkeletonPort.take). */
    private static boolean taken(boolean secondCopy, AnimationPlayer ap) {
        if (secondCopy ? secondNoPort : stockNoPort) return false;
        try {
            java.lang.reflect.Field pending = secondCopy ? secondPending : stockPending;
            java.lang.reflect.Field player = secondCopy ? secondSlotPlayer : stockSlotPlayer;
            if (pending == null) {
                ClassLoader loader = secondCopy ? Split.second() : Split.class.getClassLoader();
                if (loader == null) return false;
                pending = Class.forName("viewpoint.sim.SkeletonPort", true, loader).getDeclaredField("pending");
                pending.setAccessible(true);
                player = Class.forName("viewpoint.sim.SkeletonSlots$Slot", true, loader).getDeclaredField("player");
                player.setAccessible(true);
                if (secondCopy) { secondSlotPlayer = player; secondPending = pending; }
                else { stockSlotPlayer = player; stockPending = pending; }
            }
            Object slot = pending.get(null);
            return slot != null && player.get(slot) == ap;
        } catch (ClassNotFoundException | NoSuchFieldException e) {
            if (secondCopy) secondNoPort = true; else stockNoPort = true;
            Split.log("bones: no skeleton port in " + (secondCopy ? "player 2's" : "player 1's") + " copy of Viewpoint (" + e + ")");
            return false;
        } catch (Throwable t) {
            return false;
        }
    }
}
