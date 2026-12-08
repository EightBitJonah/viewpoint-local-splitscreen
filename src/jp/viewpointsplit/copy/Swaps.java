package jp.viewpointsplit.copy;

import zombie.characters.IsoPlayer;

import jp.viewpointsplit.core.Players;
import jp.viewpointsplit.core.Split;

// What player 2's copy of Viewpoint gets where the original says "player 0". copy.Rewrite replaces the original
// field reads and calls with calls to these, in her copy only. The idea: her copy believes it is alone and that its
// player is player 0, so player 2 is swapped into slot 0 wherever a player index or the players array is read.
// tools/SelfCheck.java checks that every method the rewrite names here exists with that exact descriptor.
public final class Swaps {
    private Swaps() {}

    /** Player index as the second copy sees it: player 2 is its player 0 (see players2). */
    public static int swapIndex(int playerIndex) { return playerIndex == 1 ? 0 : playerIndex == 0 ? 1 : playerIndex; }

    private static final IsoPlayer[] swapped = new IsoPlayer[4];
    private static final boolean[] noButtons = new boolean[64];

    /** IsoPlayer.players as the second copy sees it: player 2 in slot 0, player 1 in slot 1. */
    public static IsoPlayer[] players2() {
        IsoPlayer[] ps = IsoPlayer.players;
        IsoPlayer[] out = ps.length == swapped.length ? swapped : new IsoPlayer[ps.length];
        System.arraycopy(ps, 0, out, 0, ps.length);
        if (ps.length > 1) { out[0] = ps[1]; out[1] = ps[0]; }
        return out;
    }

    public static IsoPlayer instance2() {
        IsoPlayer p = Players.p2();
        return p != null ? p : IsoPlayer.getInstance();
    }

    /** SplitScreen.count for the second copy: it always plays "alone". */
    public static int one(Object[] players) {
        for (Object p : players) if (p != null) return 1;
        return 0;
    }

    public static boolean[] noButtons() { return noButtons; }

    // VulkanDevice.onLoader in player 1's copy: her copy's reads and writes of its own come here (SecondLoader), so both copies
    // count their Vulkan devices on one counter and VK is created by the first and destroyed by the last.
    private static java.lang.reflect.Field vkLoaders;

    private static java.lang.reflect.Field vkLoaders() throws ReflectiveOperationException {
        if (vkLoaders == null) {
            java.lang.reflect.Field f = Class.forName("viewpoint.upscale.VulkanDevice", false, Split.class.getClassLoader())
                    .getDeclaredField("onLoader");
            f.setAccessible(true);
            vkLoaders = f;
        }
        return vkLoaders;
    }

    /** Her copy's GETSTATIC VulkanDevice.onLoader. */
    public static int vkLoadersGet() {
        try {
            return vkLoaders().getInt(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("[ViewpointSplit] player 2's view cannot share the Vulkan device count", e);
        }
    }

    /** Her copy's PUTSTATIC VulkanDevice.onLoader. */
    public static void vkLoadersSet(int count) {
        try {
            vkLoaders().setInt(null, count);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("[ViewpointSplit] player 2's view cannot share the Vulkan device count", e);
        }
    }
}
