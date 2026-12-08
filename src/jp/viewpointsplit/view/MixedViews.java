package jp.viewpointsplit.view;

import java.lang.reflect.Method;

import zombie.characters.IsoGameCharacter;

import jp.viewpointsplit.core.Split;

// One player in Viewpoint's view (first or third person), the other in the game's own isometric view: "mixed".
// Zombies are shared game objects, and each copy of Viewpoint changes some of their state on the assumption that
// Viewpoint draws every view of them. In split-screen one view can be the game's own, which reads that state too.
// This class says when that is so (mixed(), worked out once per UI frame) and fixes the zombies' looks for it.
//
// Looks: "Zombies appearing invisible (or only their clothes and hair rendering) when one player is in first/third
// person and the other in isometric mode" (Normmta2, Workshop, 2026-12; Melo 2026-11-22: "half of every zombie player 2
// sees is invisible"). Viewpoint 0.1.7's layered looks (models.CharacterLooks, setting lod.layeredLooks, on by default)
// draw a zombie's clothes, blood, dirt and holes in its model shader, and to save the video memory of the texture the
// game would make for that zombie's body it clears the zombie's IsoGameCharacter.updateModelTextures
// (CharacterLooks.mark(zombie, false)). The game builds that body texture only from IsoGameCharacter.render ->
// checkUpdateModelTextures, while the flag is set. So a zombie Viewpoint has seen first never gets one: the other
// player's isometric view draws its body with no texture (invisible); its clothes and hair are models with their own
// textures and still show. Single-player never shows this: FP.switchView calls Characters.forget when the view goes
// back to isometric, which sets the flag again on every zombie it cleared.
//
// Here, while mixed: CharacterLooks.mark(zombie, false) in either copy (Patch_LooksMark) makes the game's texture
// instead (checkUpdateModelTextures: what the isometric view would do the next time it draws that zombie; the flag
// ends cleared just as Viewpoint wants). Viewpoint keeps drawing its layered look. On becoming mixed, both copies'
// CharacterLooks.forget() sets the flag again on the zombies they cleared, as FP.switchView does in single-player.
// Cost while mixed: the game's body textures for the zombies the first-person player sees, as with lod.layeredLooks
// off. Not mixed (both players in Viewpoint's view, or no player 2): nothing changes.
//
// Bones: route.Merges asks mixed() too: Viewpoint's animation pacing (CharacterRate) must not hold back the bones of a
// zombie that the game's own view may be drawing.
public final class MixedViews {
    private MixedViews() {}

    private static volatile boolean mixed;
    private static boolean failed;
    private static java.lang.reflect.Field herView;

    /** One player's part of the screen is drawn by the game's own isometric view while the other's is Viewpoint's. */
    public static boolean mixed() { return mixed; }

    /** The rule (tools/tests): split-screen, one player in Viewpoint's view and the other not (both isometric: the game's own split-screen, Viewpoint draws nothing). */
    public static boolean mixed(boolean split, boolean viewpoint1, boolean viewpoint2) {
        return split && viewpoint1 != viewpoint2;
    }

    /** End of each UI frame, main thread (Patch_SettingsSync). */
    public static void frame() {
        if (failed) return;
        try {
            boolean split = !Split.inside() && Split.active();
            boolean now = split && mixed(true, viewpoint.core.View.enabled, herViewOn());
            if (now && !mixed) {
                forgetLooks(Split.class.getClassLoader());
                forgetLooks(Split.second());
                Split.log("one player in first/third person, the other isometric: zombies' body textures made by the game too");
            }
            mixed = now;
        } catch (Throwable t) {
            failed = true;
            mixed = false;
            Split.log("mixed views: could not tell the players' views apart: " + t);
        }
    }

    private static boolean herViewOn() throws ReflectiveOperationException {
        java.lang.reflect.Field f = herView;
        if (f == null) {
            f = Class.forName("viewpoint.core.View", true, Split.second()).getField("enabled");
            herView = f;
        }
        return f.getBoolean(null);
    }

    /**
     * A copy's CharacterLooks.forget(): sets updateModelTextures again on every zombie that copy cleared it on, so the
     * game makes their textures (what FP.switchView does going back to isometric). Separate so tools/tests can run it on
     * the real Viewpoint jar.
     */
    public static void forgetLooks(ClassLoader copy) throws ReflectiveOperationException {
        if (copy == null) return;
        Method m = Class.forName("viewpoint.models.CharacterLooks", true, copy).getDeclaredMethod("forget");
        m.setAccessible(true);
        m.invoke(null);
    }

    /** The rule (tools/tests): CharacterLooks.mark(character, due) is left to the game's own texture instead. */
    public static boolean gameMakesLook(boolean mixed, boolean due) {
        return mixed && !due;
    }

    /** Before CharacterLooks.mark(character, due), in either copy (Patch_LooksMark). True: skip mark. Main thread. */
    public static boolean marking(IsoGameCharacter character, boolean due) { return marking(character, due, mixed); }

    /** marking() with the mixed state given (tools/tests). */
    public static boolean marking(IsoGameCharacter character, boolean due, boolean mixed) {
        if (!gameMakesLook(mixed, due) || character == null) return false;
        character.checkUpdateModelTextures(); // the game's texture, flag cleared (Viewpoint's look is built already)
        return true;
    }
}
