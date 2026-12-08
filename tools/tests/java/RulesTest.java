import java.util.HashMap;
import se.krka.kahlua.j2se.KahluaTableImpl;

// Small rules of several fixes, run directly:
//   camera-spin guard (view.StaleLook): a stick reading older than 120 ms must not turn the camera;
//   popup owner (view.Popups, 1.3.1): a window naming another player is not a popup for this player;
//   heap headroom (core.HeapRoom): free ratios 10-30 while player 2 is in, the starting values back after.
public class RulesTest {
    static KahluaTableImpl table() { return new KahluaTableImpl(new HashMap<>()); }

    public static void main(String[] a) throws Exception {
        long ms = 1_000_000L;
        T.check("spin guard: never read -> not too old", !jp.viewpointsplit.view.StaleLook.tooOld(0, 5_000 * ms), null);
        T.check("spin guard: 100 ms old -> still turns", !jp.viewpointsplit.view.StaleLook.tooOld(1_000 * ms, 1_100 * ms), null);
        T.check("spin guard: 200 ms old (a hitch) -> no turn", jp.viewpointsplit.view.StaleLook.tooOld(1_000 * ms, 1_200 * ms), null);

        KahluaTableImpl hers = table(); hers.rawset("playerNum", 1.0);
        KahluaTableImpl his = table(); his.rawset("player", 0.0);
        KahluaTableImpl nobody = table();
        KahluaTableImpl cls = table(); cls.rawset("playerNum", 1.0);
        KahluaTableImpl inherits = table(); inherits.setMetatable(cls);
        T.check("popup owner: playerNum 1 -> player 2", jp.viewpointsplit.view.Popups.owner(hers) == 1, null);
        T.check("popup owner: player 0 -> player 1", jp.viewpointsplit.view.Popups.owner(his) == 0, null);
        T.check("popup owner: names nobody -> -1", jp.viewpointsplit.view.Popups.owner(nobody) == -1, null);
        T.check("popup owner: read through the metatable chain", jp.viewpointsplit.view.Popups.owner(inherits) == 1, null);
        T.check("player 2's menu does not free player 1's mouse", !jp.viewpointsplit.view.Popups.counts(1, 0), null);
        T.check("player 2's menu frees her own mouse", jp.viewpointsplit.view.Popups.counts(1, 1), null);
        T.check("a window naming nobody still counts for everyone", jp.viewpointsplit.view.Popups.counts(-1, 0) && jp.viewpointsplit.view.Popups.counts(-1, 1), null);

        var hs = java.lang.management.ManagementFactory.getPlatformMXBean(com.sun.management.HotSpotDiagnosticMXBean.class);
        String min0 = hs.getVMOption("MinHeapFreeRatio").getValue(), max0 = hs.getVMOption("MaxHeapFreeRatio").getValue();
        jp.viewpointsplit.core.HeapRoom.split(true);
        String min1 = hs.getVMOption("MinHeapFreeRatio").getValue(), max1 = hs.getVMOption("MaxHeapFreeRatio").getValue();
        jp.viewpointsplit.core.HeapRoom.split(false);
        String min2 = hs.getVMOption("MinHeapFreeRatio").getValue(), max2 = hs.getVMOption("MaxHeapFreeRatio").getValue();
        T.check("heap: player 2 in -> free ratios 10-30", "10".equals(min1) && "30".equals(max1), min1 + "-" + max1);
        T.check("heap: player 2 left -> starting ratios back", min0.equals(min2) && max0.equals(max2), min2 + "-" + max2 + " (were " + min0 + "-" + max0 + ")");
        T.done("rules");
    }
}
