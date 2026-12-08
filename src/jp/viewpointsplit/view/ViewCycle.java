package jp.viewpointsplit.view;

import java.lang.reflect.Field;

import zombie.characters.IsoPlayer;

import jp.viewpointsplit.core.Players;
import jp.viewpointsplit.core.Split;

// "Selecting First Person puts you into Third Person, and you cannot switch to First Person" (Yashiro, Workshop,
// 2026-11-21, on 1.3.2). A bug in Viewpoint 0.1.7's own view cycle (FP.toggle, the Back-wheel "First person / Third
// person / Isometric" slice: Viewpoint's for player 1 through ViewLua.cycle, ours for player 2 through Hud.cycle2; both
// end in FP.cycleView, then FP.toggle on the next game frame):
//   first -> third   ThirdPerson.flip(): the SETTING CameraSettings.ON_FOOT (SEATED in a vehicle) is switched on
//   third -> iso     the view goes off; the setting stays on
//   iso -> first     FP.toggle sets View.thirdPerson = false and switches the view on, but ThirdPerson.poll sets
//                    View.thirdPerson from that setting every frame: third person again
// So after one cycle into third person the wheel alternates isometric / third person and first person is unreachable.
// Single-player has it too; it is Viewpoint's to fix there (rule: no single-player changes).
//
// Here, in split-screen, before FP.cycleView: player 1's wheel through Patch_CycleWheel (ViewLua.cycle), player 2's
// through Hud.cycle2 -> cyclingHer (not a patch on FP.cycleView: see Patch_CycleWheel for the regression that caused).
// In either copy: if that copy's view is off, the
// cycle is going isometric -> first person, so that player's third-person setting (seated when in a vehicle, as
// ThirdPerson.poll picks it) is switched off first, and the view comes on in first person. The first-person key is not
// touched (it returns to the last mode on purpose). Player 1's change is marked for saving (SettingsWindow.edited), as
// ThirdPerson.poll does when it flips the setting; player 2's copy never saves settings.
public final class ViewCycle {
    private ViewCycle() {}

    private static boolean failed;

    /** Before player 2's FP.cycleView (Hud.cycle2). Main thread. */
    public static void cyclingHer() {
        if (failed || Split.second() == null) return;
        try {
            cycling(Class.forName("viewpoint.Hooks", false, Split.second()));
        } catch (Throwable t) {
            failed = true;
            Split.log("view cycle: player 2's copy not found: " + t);
        }
    }

    /** Before FP.cycleView, in the copy whose viewpoint.Hooks class is hooks. Main thread. */
    public static void cycling(Class<?> hooks) {
        if (failed || !Split.active()) return;
        try {
            boolean hers = Split.herClass(hooks);
            IsoPlayer p = hers ? Players.p2() : IsoPlayer.players[0];
            if (p == null) return;
            intoFirstPerson(hooks.getClassLoader(), p.getVehicle() != null, !hers);
        } catch (Throwable t) {
            failed = true; // the wheel keeps Viewpoint's own behaviour
            Split.log("view cycle: could not switch third person off for first person: " + t);
        }
    }

    /**
     * The fix itself, on one copy of Viewpoint (its class loader): if that copy's view is off, the cycle is going
     * isometric -> first person, so switch its third-person setting off (SEATED or ON_FOOT). Returns whether it did.
     * Separate from cycling() so tools/tests can run it on the real Viewpoint jar without a game.
     */
    public static boolean intoFirstPerson(ClassLoader copy, boolean seated, boolean save) throws ReflectiveOperationException {
        Class<?> view = Class.forName("viewpoint.core.View", false, copy);
        if (view.getField("enabled").getBoolean(null)) return false; // first -> third or third -> iso: Viewpoint's own
        Class<?> settings = Class.forName("viewpoint.camera.CameraSettings", false, copy);
        Field f = settings.getDeclaredField(seated ? "SEATED" : "ON_FOOT");
        f.setAccessible(true);
        Object toggle = f.get(null);
        toggle.getClass().getMethod("set", boolean.class).invoke(toggle, false);
        if (save) Class.forName("viewpoint.platform.SettingsWindow", false, copy).getMethod("edited").invoke(null);
        return true;
    }
}
