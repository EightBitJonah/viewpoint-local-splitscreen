package jp.viewpointsplit.core;

import jp.viewpointsplit.sound.Sound;
import zombie.characters.IsoPlayer;
import zombie.iso.IsoCamera;

// "Whose call is this?" Every hook Viewpoint offers is called by the game once, in player 1's copy. Each generated
// patch (H_*.java, from tools/gen_patches.py) asks one predicate here whether the call belongs to player 2, and
// routes it to her copy when it does. All such questions live in this one class on purpose.
//
// WHY one class (rebuild, 2026-11; lesson L2 in docs/REBUILD.md): the answers used to be spread over the router and
// several of them leaned on IsoPlayer.getInstance(), "the game's current player". That is NOT the player an update
// belongs to:
//   - IngameState.updateInternal sets the instance to each player in turn and then runs IsoWorld.update() without
//     setting it back, so for the whole world update (every character's update, all combat) it is the LAST player:
//     player 2. Only IsoMovingObject.postupdate and the render passes set it per player.
//   - Seen as: snow indoors on player 1's screen (WinterFX, 2026-10-21); player 1's precision aim answered by her
//     copy (fixed 2026-11-01 with input2); and, found while writing this class, player 1's gunshots resolved by her
//     copy: BallisticsController's four hooks and shotEnded went by the instance, so player 1's shots fell through
//     to the game's own targeting and player 1's copy never heard its shot end.
//
// THE RULE: a predicate takes the player from the call's own argument whenever the call has one (the character, the
// player index, the controller, the reticle, the ballistics controller's owner, the input component's owner, the
// sound listener). Only a hook with no argument at all may use ambient2(), and each such use is listed there with
// why it is still right. A new hook gets a predicate of the first kind or a written reason.
//
// The plain predicates are false while this thread is inside her copy (Split.inside), and false when their Part is off,
// so the call then stays with player 1's copy: the fallback. The generated patches use the *At variants instead (lesson
// L15, below): those also route a call the game makes back out of her copy for her player.
public final class Players {
    private Players() {}

    public static IsoPlayer p1() {
        IsoPlayer[] ps = IsoPlayer.players;
        return ps.length > 0 ? ps[0] : null;
    }

    public static IsoPlayer p2() {
        IsoPlayer[] ps = IsoPlayer.players;
        return ps.length > 1 ? ps[1] : null;
    }

    private static boolean on() { return !Split.inside() && Split.active(); }

    // ---- lesson L15 (2026-11-17): calls the game makes back out of her copy ----
    //
    // on() says "never route while this thread is inside her copy". That stops her copy's own hook patches (her hook
    // classes carry the same patches) from routing into her again. But it also caught a second kind of call: her copy
    // calls a game method for HER character, and the game calls back into a Viewpoint hook. Those callbacks always reach
    // PLAYER 1's hook class (the game's classes link to his copy), and on() kept them there.
    //
    // Seen as (Workshop reports, 2026-11-16): "player 1 can't walk backwards unless aiming, S/A/D still walk forward",
    // only while both players are in first person. Her Controls.beforeMovement calls her player's getInputMoveVector,
    // whose hook ran player 1's Controls.moveVector(her player). That method clears player 1's `moved` flag BEFORE it
    // checks whose player it is, so player 1's strafing hook later in the frame answered "not moving" and the game turned
    // him to face where he walked (no backpedal). Aiming hid it: the game strafes on its own then.
    //
    // The *At predicates take the patch's own hook class (a class literal resolved where the advice was inlined; see
    // Split.herClass), so the two kinds of call are told apart:
    //   - patch in her hook class        -> never route (her body runs, as before)
    //   - patch in player 1's hook class -> route by the argument, inside her copy or not
    // The depth cap is only a safety net against unbounded recursion if that class literal ever resolved wrongly;
    // with it, the worst case is one extra hop and her body still runs once.
    private static boolean onAt(Class<?> site) {
        if (Split.herClass(site)) return false;
        return Split.depth() < 4 && Split.active();
    }

    /** As player2, for a generated patch on the hook class {@code site} (see L15 above). */
    public static boolean player2At(Object who, Class<?> site) { return who != null && who == p2() && onAt(site); }

    /** As index2, for a generated patch on {@code site}. */
    public static boolean index2At(int playerIndex, Class<?> site) { return playerIndex == 1 && onAt(site); }

    /** As pad2, for a generated patch on {@code site}. */
    public static boolean pad2At(int joypad, Class<?> site) {
        if (joypad < 0) return false;
        IsoPlayer p = p2();
        return p != null && joypad == p.getJoypadBind() && onAt(site);
    }

    /** As input2, for a generated patch on {@code site}. */
    public static boolean input2At(zombie.characters.component.CharacterInputComponent input, Class<?> site) {
        return Part.AIM.on() && input != null && player2At(input.getECSOwnerEntity(), site);
    }

    /** As fighter2, for a generated patch on {@code site}. */
    public static boolean fighter2At(Object who, Class<?> site) { return Part.AIM.on() && player2At(who, site); }

    /** As controller2, for a generated patch on {@code site}. */
    public static boolean controller2At(zombie.core.physics.BallisticsController controller, Class<?> site) {
        if (controller == null || !Part.AIM.on() || !onAt(site)) return false;
        return controllerIsP2(controller);
    }

    // ---- by what the call carries ----

    /** The character (or any object) the call is about is player 2. */
    public static boolean player2(Object who) { return who != null && on() && who == p2(); }

    /** The player index the call is about is player 2's. */
    public static boolean index2(int playerIndex) { return playerIndex == 1 && on(); }

    /** The controller is player 2's. */
    public static boolean pad2(int joypad) {
        if (joypad < 0 || !on()) return false;
        IsoPlayer p = p2();
        return p != null && joypad == p.getJoypadBind();
    }

    /**
     * Menu presses (Viewpoint.Pads.menuPress) from player 2's controller go to her copy only while she is alive in the
     * world. Dead, or on the new-character screen, her copy's interaction menu is frozen as it was and would swallow
     * the D-pad and bumpers the game's own menus need.
     */
    public static boolean menu2(int joypad) {
        if (!Part.PANEL.on() || !pad2(joypad)) return false;
        IsoPlayer p = p2();
        return p != null && !p.isDead() && p.getCurrentSquare() != null;
    }

    /** The render pass now drawing is player 2's. The first one also starts her copy (game thread, like stock Viewpoint). */
    public static boolean render2() {
        if (Split.inside() || Split.broken() || IsoCamera.frameState.playerIndex != 1 || p2() == null) return false;
        if (!Split.ready()) Split.start();
        return Split.ready();
    }

    // ---- aim and shooting (Part.AIM) ----

    /** The player whose input component this is (precisionAimDown, aimAxisApplied: each player's own updateInternal2). */
    public static boolean input2(zombie.characters.component.CharacterInputComponent input) {
        return Part.AIM.on() && input != null && player2(input.getECSOwnerEntity());
    }

    /** A combat hook that names its character (shotGather, hitListMade, missedShot, ...). */
    public static boolean fighter2(Object who) { return Part.AIM.on() && player2(who); }

    // CombatManager.attackCollisionCheck: Viewpoint's patch calls shotStarting(character, weapon) on enter and
    // shotEnded() on exit, same thread. shotEnded has no argument, so the shooter is remembered from shotStarting.
    private static final ThreadLocal<boolean[]> shot2 = ThreadLocal.withInitial(() -> new boolean[1]);

    /** shotStarting: is the shooter player 2? Remembered for shotEnded on this thread. */
    public static boolean shooter2(Object shooter) {
        boolean mine = fighter2(shooter);
        if (!Split.inside()) shot2.get()[0] = mine;
        return mine;
    }

    /** shotEnded: the shot that is ending was player 2's. */
    public static boolean shot2() { return !Split.inside() && shot2.get()[0] && Part.AIM.on() && Split.active(); }

    private static volatile java.lang.reflect.Field controllerOwner;
    private static volatile boolean controllerUnknown;

    /**
     * A ballistics controller's hooks (cameraTarget, barrelTarget, pelletCount, targetedPart): by the character the
     * controller belongs to. They run inside that character's attack, during the world update, where the game's
     * current player is player 2 whoever shoots (see the top of this file).
     */
    public static boolean controller2(zombie.core.physics.BallisticsController controller) {
        if (controller == null || !Part.AIM.on() || !on()) return false;
        return controllerIsP2(controller);
    }

    private static boolean controllerIsP2(zombie.core.physics.BallisticsController controller) {
        if (!controllerUnknown) {
            try {
                java.lang.reflect.Field f = controllerOwner;
                if (f == null) {
                    f = zombie.core.physics.BallisticsController.class.getDeclaredField("isoGameCharacter");
                    f.setAccessible(true);
                    controllerOwner = f;
                }
                return f.get(controller) == p2();
            } catch (Throwable t) {
                controllerUnknown = true;
                Split.log("aim: cannot read a ballistics controller's owner (" + t + "); going by the shot in progress");
            }
        }
        return shot2.get()[0]; // the shot being resolved on this thread
    }

    // The gun reticles are drawn after both views, one per player (MultiTextureFBO2.renderCursor), while
    // IsoCamera.frameState still says player 2's view: routed by render2, player 1's reticle went to her copy, so
    // player 1's own copy never drew the ring (only the centre dot was left). So they go by the reticle's own player.
    // reticleArm hooks SpriteRenderer.renderClamped, which has no player of its own: it goes by the reticle being drawn,
    // remembered from skipIsoReticle until isoReticleDone (or, failing that, the frame is presented), and by render2
    // outside the reticles.
    private static volatile int reticleDrawing = -1;
    private static java.lang.reflect.Field reticlePlayer;

    /** CombatHooks.skipIsoReticle: player 2's reticle goes to her copy. */
    public static boolean reticle2(zombie.iso.sprite.IsoReticle reticle) {
        if (reticle == null || !Part.AIM.on() || !on()) return false;
        try {
            if (reticlePlayer == null) {
                java.lang.reflect.Field f = zombie.iso.sprite.IsoReticle.class.getDeclaredField("playerIndex");
                f.setAccessible(true);
                reticlePlayer = f;
            }
            reticleDrawing = reticlePlayer.getInt(reticle);
        } catch (Throwable t) {
            reticleDrawing = -1;
            return render2(); // as before
        }
        return reticleDrawing == 1;
    }

    /** CombatHooks.isoReticleDone, after it was routed: the reticle is drawn, so reticleArm goes by render2 again. */
    public static void reticleDone() { if (!Split.inside()) reticleDrawing = -1; }

    /** The frame was presented: no reticle is being drawn any more (Split.frameSwapped). */
    static void frameDone() { reticleDrawing = -1; }

    /** CombatHooks.reticleArm and isoReticleDone: whose reticle is being drawn, or render2 outside the reticles. */
    public static boolean reticleNow2() {
        if (!Part.AIM.on()) return false;
        int drawing = reticleDrawing;
        return drawing < 0 ? render2() : drawing == 1 && on();
    }

    // ---- sound (Part.SOUND) ----

    /** Player 2's sound listener: the second copy places it at her first-person head (Hearing.listen). */
    public static boolean listener2(Object l) {
        boolean mine = Part.SOUND.on() && on() && l instanceof fmod.fmod.SoundListener && ((fmod.fmod.SoundListener) l).index == 1;
        if (mine) Sound.listenerTicked();
        return mine;
    }

    /**
     * Sounds nearer player 2 than player 1. Viewpoint's SoundLift raises each sound by the terrain height measured from
     * its copy's own scene, which is centred on that copy's player. From the stock copy, a sound by player 2 moved by
     * the ground's height difference between the two players and no longer met her ears (muffled, or lost). Her copy
     * lifts these, so they line up with her listener.
     */
    public static boolean emitter2(Object e) {
        if (!Part.SOUND.on() || !on() || !(e instanceof fmod.fmod.FMODSoundEmitter)) return false;
        fmod.fmod.FMODSoundEmitter em = (fmod.fmod.FMODSoundEmitter) e;
        IsoPlayer b = p2(), a = p1();
        if (b == null) return false;
        if (a == null) return true;
        float da = (em.x - a.getX()) * (em.x - a.getX()) + (em.y - a.getY()) * (em.y - a.getY());
        float db = (em.x - b.getX()) * (em.x - b.getX()) + (em.y - b.getY()) * (em.y - b.getY());
        return db < da;
    }

    // ---- hooks with no argument at all ----

    /**
     * The game's current player is player 2. WEAK: see the top of this file. Used only by the object picks
     * (Hooks.contextPick and the eight pick* hooks, patches on IsoObjectPicker), which carry screen coordinates or an
     * object and no player. They are called from the game's Lua (context menus, click handlers) and from
     * UIManager.update, after the world update, so "current" is in practice player 2 whenever she is in. That is
     * what player 2's picks were confirmed with on 2026-10-22 ("a deliberate null when aiming at nothing"), so it is
     * kept as it was. Known gap: player 1's picks while player 2 is in also go to her copy, which answers as "not
     * mine" (the game's own pick). Viewpoint 0.1.7's own interaction menu does not use these picks, so this only
     * touches the game's right-click and context-menu paths. A better answer needs the player of the Lua call, which
     * these hooks do not carry.
     */
    public static boolean ambient2() { return Part.PANEL.on() && on() && IsoPlayer.getInstance() == p2(); }
}
