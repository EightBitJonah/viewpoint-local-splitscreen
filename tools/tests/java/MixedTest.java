import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Map;
import zombie.core.skinnedmodel.animation.AnimationPlayer;
import jp.viewpointsplit.route.Merges;
import jp.viewpointsplit.view.MixedViews;

// 1.3.4 fixes for zombies shared by both players' views (view.MixedViews, route.Merges):
//   floating zombies: player 2's copy is told about a zombie player 1's skeleton code took, so her view copies its new
//     pose (ForgivableSight 2026-12-02: "the zombie gets stuck in animation and floats at the second player");
//   one player isometric: the other copy's animation pacing no longer holds back the bones the game's view draws;
//   invisible zombies: with one player isometric, Viewpoint's layered looks no longer stop the game making a zombie's
//     body texture, and on becoming mixed each copy sets the flag again on the zombies it cleared (Normmta2, Melo).
// merge() runs on a real AnimationPlayer with fake copies; forgetLooks on the real Viewpoint jar in its own loader.
public class MixedTest {
    static sun.misc.Unsafe unsafe() throws Exception {
        Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); f.setAccessible(true);
        return (sun.misc.Unsafe) f.get(null);
    }

    /** Fake copies: player 1's copy took the zombie or not; player 2's copy paces it and wants it skipped, or not. */
    static final class Fake implements Merges.Copies {
        boolean stockTook, herTakes, stockPaces, herPaces, herSkips;
        int asked;
        @Override public boolean took(boolean second, AnimationPlayer ap) { return second ? herTakes : stockTook; }
        @Override public void askHer(Object slot) { asked++; if (herSkips) ((AnimationPlayer) slot).updateBones = false; }
        @Override public boolean paces(boolean second, Object chr) { return second ? herPaces : stockPaces; }
    }

    /** updateBones as player 1's copy left it, then the merge; returns updateBones after it. */
    static boolean run(AnimationPlayer ap, boolean stockLeftOn, boolean mixed, Fake c) {
        ap.updateBones = stockLeftOn;
        Merges.merge(ap, null, ap, mixed, c);
        return ap.updateBones;
    }

    public static void main(String[] a) throws Exception {
        AnimationPlayer ap = (AnimationPlayer) unsafe().allocateInstance(AnimationPlayer.class);

        // floating zombies
        Fake c = new Fake(); c.stockTook = true; c.herPaces = true;
        boolean on = run(ap, false, false, c);
        T.check("player 1's skeleton code took the zombie: player 2's copy is still told (her pose updates)", c.asked == 1, "asked " + c.asked);
        T.check("... and the zombie stays taken (bones off, no second posing)", !on, null);

        // pacing vs the game's own view
        c = new Fake(); c.stockPaces = true;                         // player 1 draws it far off and skips this frame
        T.check("both in Viewpoint, only player 1 draws it: his pacing skip holds", !run(ap, false, false, c), null);
        c = new Fake(); c.stockPaces = true;
        T.check("player 2 isometric: player 1's pacing skip does not hold back her view's bones", run(ap, false, true, c), null);
        c = new Fake(); c.herPaces = true; c.herSkips = true;        // player 1 isometric, player 2 paces it
        T.check("player 1 isometric: player 2's pacing skip does not hold back his view's bones", run(ap, true, true, c), null);
        c = new Fake(); c.stockPaces = true; c.herPaces = true;      // he skips, she wants it
        T.check("both in Viewpoint: one copy wanting the frame wins", run(ap, false, false, c), null);
        c = new Fake(); c.herTakes = true;
        T.check("her copy took it: bones off", !run(ap, true, true, c), null);

        // the rules
        T.check("mixed: player 1 first person, player 2 isometric", MixedViews.mixed(true, true, false), null);
        T.check("mixed: player 1 isometric, player 2 first person", MixedViews.mixed(true, false, true), null);
        T.check("not mixed: both first person / both isometric / no player 2",
                !MixedViews.mixed(true, true, true) && !MixedViews.mixed(true, false, false) && !MixedViews.mixed(false, true, false), null);
        T.check("mixed: Viewpoint's 'texture not due' is left to the game's own texture", MixedViews.gameMakesLook(true, false), null);
        T.check("not mixed: Viewpoint clears the flag as before (single-player and both in first person unchanged)", !MixedViews.gameMakesLook(false, false), null);
        T.check("'due again' always goes to Viewpoint", !MixedViews.gameMakesLook(true, true), null);

        // the patch body on a real zombie (no model here, so the game makes no texture now: the flag simply stays up)
        zombie.characters.IsoZombie z = (zombie.characters.IsoZombie) unsafe().allocateInstance(zombie.characters.IsoZombie.class);
        Field up = zombie.characters.IsoGameCharacter.class.getDeclaredField("updateModelTextures"); up.setAccessible(true);
        up.setBoolean(z, true);
        boolean skipped = MixedViews.marking(z, false, true);
        T.check("mixed: Viewpoint's mark(zombie, false) is skipped and the game's texture flag is not cleared", skipped && up.getBoolean(z), null);
        T.check("not mixed: Viewpoint's mark runs as before", !MixedViews.marking(z, false, false), null);

        // invisible zombies already cleared: forgetLooks sets their flag again, on the real Viewpoint
        ClassLoader copy = new URLClassLoader(new URL[] { Path.of(a[0]).toUri().toURL(), Path.of(a[1]).toUri().toURL() }, ClassLoader.getPlatformClassLoader());
        Class<?> zc = Class.forName("zombie.characters.IsoZombie", false, copy);
        Object zombie = unsafe().allocateInstance(zc);
        Field due = Class.forName("zombie.characters.IsoGameCharacter", false, copy).getDeclaredField("updateModelTextures");
        due.setAccessible(true);
        due.setBoolean(zombie, false);                               // Viewpoint cleared it (CharacterLooks.mark(z, false))
        Class<?> looks = Class.forName("viewpoint.models.CharacterLooks", true, copy);
        Field layered = looks.getDeclaredField("layered"); layered.setAccessible(true);
        Class<?> entryClass = Class.forName("viewpoint.models.CharacterLooks$Entry", true, copy);
        Constructor<?> ec = entryClass.getDeclaredConstructor(); ec.setAccessible(true);
        Object entry = ec.newInstance();
        Field lowered = entryClass.getDeclaredField("lowered"); lowered.setAccessible(true); lowered.setBoolean(entry, true);
        @SuppressWarnings("unchecked") Map<Object, Object> map = (Map<Object, Object>) layered.get(null);
        map.put(zombie, entry);
        MixedViews.forgetLooks(copy);
        T.check("becoming mixed: a zombie whose texture flag Viewpoint cleared gets it back (the game makes its body texture)",
                due.getBoolean(zombie) && map.isEmpty(), "flag " + due.getBoolean(zombie) + ", entries " + map.size());
        MixedViews.forgetLooks(null);
        T.check("no player 2 copy: nothing to forget, no error", true, null);
        T.done("mixed views");
    }
}
