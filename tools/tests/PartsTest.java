// Offline test of the per-part failure handling (core.Part, route.Calls, route.HookParts). No game needed.
//   run by tools/check.sh; or: javac -cp <mod classes> tools/tests/PartsTest.java && java PartsTest
// What it proves: a call site that keeps failing is switched off after Calls.SITE_LIMIT failures; a site of a part
// other than VIEW takes its part down with it; a VIEW site never takes the view down; an off site answers FAILED
// without being called again.
import jp.viewpointsplit.core.Part;
import jp.viewpointsplit.route.Calls;
import jp.viewpointsplit.route.HookParts;

public class PartsTest {
    static int bad;
    static void check(boolean ok, String what) { if (!ok) { bad++; System.out.println("BAD   " + what); } else System.out.println("ok    " + what); }

    public static void main(String[] a) {
        check(HookParts.of("viewpoint.CombatHooks", "cameraTarget") == Part.AIM, "cameraTarget belongs to aim");
        check(HookParts.of("viewpoint.Hooks", "soundListener") == Part.SOUND, "soundListener belongs to sound");
        check(HookParts.of("viewpoint.interact.LootPanel", "draw") == Part.PANEL, "LootPanel.draw belongs to panel");
        check(HookParts.of("viewpoint.Hooks", "levelInvalidated") == Part.VIEW, "anything else belongs to view");
        Throwable boom = new IllegalStateException("test");
        java.io.PrintStream out = System.out;
        System.setOut(new java.io.PrintStream(java.io.OutputStream.nullOutputStream())); // the first failure prints a stack
        for (int i = 0; i < 29; i++) Calls.failedAt("viewpoint.CombatHooks", "cameraTarget", boom);
        System.setOut(out);
        check(Part.AIM.on(), "aim still on after 29 failures of one site");
        Calls.failedAt("viewpoint.CombatHooks", "cameraTarget", boom);
        check(!Part.AIM.on() && Part.AIM.why() != null, "aim off after the 30th");
        check(Part.SOUND.on() && Part.PANEL.on() && Part.VIEW.on(), "the other parts stay on");
        check(Calls.tryCall("viewpoint.CombatHooks", "cameraTarget", Calls.NO_ARGS) == Calls.FAILED, "the off site answers FAILED without a call");
        System.setOut(new java.io.PrintStream(java.io.OutputStream.nullOutputStream()));
        for (int i = 0; i < 40; i++) Calls.failedAt("viewpoint.Hooks", "levelInvalidated", boom);
        System.setOut(out);
        check(Part.VIEW.on(), "a failing view site never switches the view off");
        check(Calls.tryCall("viewpoint.Hooks", "levelInvalidated", Calls.NO_ARGS) == Calls.FAILED, "but that site is no longer called");
        check(Part.offList().equals("aim"), "the memory line lists what is off: " + Part.offList());
        System.out.println("parts: " + (bad == 0 ? "all ok" : bad + " BAD"));
        System.exit(bad == 0 ? 0 : 1);
    }
}
