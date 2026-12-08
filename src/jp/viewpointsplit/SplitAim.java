package jp.viewpointsplit;

import jp.viewpointsplit.core.Split;
import jp.viewpointsplit.view.Panel;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import zombie.characters.IsoPlayer;
import zombie.iso.IsoCamera;

// Each player's aim in split-screen. Viewpoint takes "the view" to be the whole window in the spots that place the
// mouse and the aim: MouseButtons.pin holds the game's mouse at the middle of the view while the cursor is captured,
// CrosshairAim.snapshot picks the aim point there, MouseTargets.frame picks what the mouse is over, and
// Look.onUpdateMouseCursor lets go of the cursor there (player 1's mouse only). In split-screen that middle is on the
// divider: the game turned player 1 toward it every frame, so the aim drifted and the camera would not follow the
// mouse.
//
// Core.getScreenWidth/Height answer the player's part of the screen only when the method asking is one of those three
// (checked on the stack), never for anything they call: changing the answer for everything that ran inside them leaked
// GPU memory. Player 1's copy gets player 1's part, player 2's copy (SecondLoader) player 2's: SecondLoader sends only
// the loot panel's Core reads to Panel.screenW2/H2, so these three still ask Core in her copy too.
public final class SplitAim {
    // The methods whose own Core.getScreenWidth/Height calls mean "the view". {class, method}
    // 2026-11-17: the view cones too. View.halfDiagonal (chunk walk, character culling), ModelCull.view (which models are
    // drawn) and Headlights.view size their horizontal cone from Core's WHOLE window, while the projection itself uses
    // the player's part (FrameFill: IsoCamera.getScreenWidth(n) / getScreenHeight(n)). In split-screen (16:9 window,
    // two 8:9 views) each view culled with a cone about 104 degrees wide for a picture about 64 wide: no visible
    // difference, a lot of wasted work. Alone, window and part are the same, so nothing changes. Patch_ViewCones.
    private static final String[][] VIEW_READERS = { { "viewpoint.input.MouseButtons", "pin" },
            { "viewpoint.input.CrosshairAim", "snapshot" }, { "viewpoint.interact.MouseTargets", "frame" },
            { "viewpoint.core.View", "halfDiagonal" }, { "viewpoint.models.ModelCull", "view" },
            { "viewpoint.light.Headlights", "view" } };

    // >0 while one of VIEW_READERS runs on this thread: only then is the stack worth looking at. Per thread, so the
    // game's other threads never pay for a stack walk while a reader runs on the render thread.
    private static final ThreadLocal<int[]> running = ThreadLocal.withInitial(() -> new int[1]);
    private static final StackWalker STACK = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static final boolean[] logged = new boolean[2];

    private SplitAim() {}

    public static void readerEnter() { running.get()[0]++; }

    public static void readerExit() { int[] r = running.get(); if (--r[0] < 0) r[0] = 0; }

    /** Core.getScreenWidth: the player's part of the screen when one of VIEW_READERS asked directly in split-screen. */
    public static int width(int whole) {
        int player = viewReaderPlayer();
        return player < 0 ? whole : IsoCamera.getScreenWidth(player);
    }

    /** Core.getScreenHeight, as width. */
    public static int height(int whole) {
        int player = viewReaderPlayer();
        return player < 0 ? whole : IsoCamera.getScreenHeight(player);
    }

    // The player whose view reader asked (0: the stock copy, 1: player 2's copy), or -1 for anyone else.
    private static int viewReaderPlayer() {
        if (running.get()[0] <= 0 || IsoPlayer.numPlayers < 2) return -1;
        // The first frame past this mod and Core itself (however ZombieBuddy places the advice) is who asked.
        StackWalker.StackFrame caller = STACK.walk(s -> s.limit(8).filter(f -> !f.getClassName().startsWith("jp.viewpointsplit.")
                && !f.getClassName().equals("zombie.core.Core")).findFirst().orElse(null));
        if (caller == null) return -1;
        String cls = caller.getClassName(), method = caller.getMethodName();
        for (String[] r : VIEW_READERS) {
            if (!r[0].equals(cls) || !r[1].equals(method)) continue;
            int player = caller.getDeclaringClass().getClassLoader() instanceof jp.viewpointsplit.copy.SecondLoader ? 1 : 0;
            if (!logged[player]) {
                logged[player] = true;
                System.out.println("[ViewpointSplit] player " + (player + 1) + "'s view measured on their part of the screen ("
                        + IsoCamera.getScreenWidth(player) + "x" + IsoCamera.getScreenHeight(player) + ", first asked by " + cls + "." + method + ")");
            }
            return player;
        }
        return -1;
    }

    // ---- the released cursor (Look.onUpdateMouseCursor lets go of it at the middle of the whole window) ----

    private static Field captured;
    private static Method cursorPos, window, displayWidth, displayHeight;
    private static boolean capturedBefore, cursorFailed;

    public static void cursorBefore() { if (!Split.inside()) capturedBefore = captured(); }

    public static void cursorAfter() {
        if (Split.inside() || !capturedBefore || captured() || cursorFailed || IsoPlayer.numPlayers < 2) return;
        try {
            if (cursorPos == null) {
                Class<?> display = Class.forName("org.lwjglx.opengl.Display");
                window = display.getMethod("getWindow");
                displayWidth = display.getMethod("getWidth");
                displayHeight = display.getMethod("getHeight");
                cursorPos = Class.forName("org.lwjgl.glfw.GLFW").getMethod("glfwSetCursorPos", long.class, double.class, double.class);
            }
            // Game pixels to window pixels, in case they differ (scaling). Core is asked from here, not a view reader.
            double sx = (Integer) displayWidth.invoke(null) / (double) Math.max(1, zombie.core.Core.getInstance().getScreenWidth());
            double sy = (Integer) displayHeight.invoke(null) / (double) Math.max(1, zombie.core.Core.getInstance().getScreenHeight());
            double x = (IsoCamera.getScreenLeft(0) + IsoCamera.getScreenWidth(0) / 2.0) * sx;
            double y = (IsoCamera.getScreenTop(0) + IsoCamera.getScreenHeight(0) / 2.0) * sy;
            cursorPos.invoke(null, window.invoke(null), x, y);
        } catch (Throwable t) {
            cursorFailed = true;
            System.out.println("[ViewpointSplit] could not put the released cursor in player 1's view: " + t);
        }
    }

    private static boolean captured() {
        try {
            if (captured == null) {
                Field f = Class.forName("viewpoint.input.Look", true, SplitAim.class.getClassLoader()).getDeclaredField("captured");
                f.setAccessible(true);
                captured = f;
            }
            return captured.getBoolean(null);
        } catch (Throwable t) {
            return false;
        }
    }
}
