package jp.viewpointsplit;

import jp.viewpointsplit.core.Split;

import java.lang.reflect.Field;

import me.zed_0xff.zombie_buddy.Exposer;
import zombie.input.Mouse;

// A mouse pointer driven by a controller, for windows that only take the mouse (media/lua/client/
// ViewpointSplit_PadPointer.lua decides when it is on and moves it). While it is on, Patch_PadPointer overrides what
// the game read from the mouse this frame (Mouse.update): the position, the left button and the wheel. The UI then
// gets ordinary mouse input at the pointer, through the game's own path, so any window works.
// The real cursor is never moved: Viewpoint watches the window system's cursor (MouseUse) and would take a moved
// cursor for mouse use. Mouse.lastActivity is not touched either, so the game keeps treating the player as on the pad.
@Exposer.LuaClass(name = "ViewpointSplit.Pointer")
public class PadPointer {
    public static volatile boolean on;
    public static volatile int x, y;
    public static volatile boolean left, right;
    private static int wheel;
    private static Field mouseX, mouseY;
    private static boolean broken;
    // Viewpoint's free cursor (FP.cursorMode, what its cursor key toggles), held on while the pointer is up: with it
    // off, Viewpoint captures the mouse for looking and MouseButtons.pin puts the mouse at the centre of the screen
    // after every Mouse.update, and reads the left button as an attack. Only the stock copy captures (its mouse hooks
    // are not routed to player 2's copy), so the stock FP is the one to hold.
    private static Field cursorMode;
    private static Boolean cursorBefore;
    private static boolean cursorBroken;
    // Lua sets the pointer every frame while it is up. Quitting to the menu (or a Lua reset or error) stops that without
    // Lua's off(): apply() then lets go after STALE_NANOS, so the mouse and Viewpoint's cursor are not left pinned.
    private static final long STALE_NANOS = 500_000_000L;
    private static volatile long setAt;
    private static volatile boolean staleReleased;

    public static void set(double px, double py, boolean leftDown, boolean rightDown) {
        x = (int) px;
        y = (int) py;
        left = leftDown;
        right = rightDown;
        setAt = System.nanoTime();
        if (staleReleased) { // Lua came back to a pointer that went stale (a long pause): hold the free cursor again
            staleReleased = false;
            holdFreeCursor(true);
        }
        on = true;
    }

    public static synchronized void scroll(int notches) { wheel += notches; }

    public static void off() {
        on = false;
        staleReleased = false;
        left = false;
        right = false;
        synchronized (PadPointer.class) { wheel = 0; }
    }

    public static void holdFreeCursor(boolean hold) {
        if (cursorBroken) return;
        try {
            if (cursorMode == null) {
                cursorMode = Class.forName("viewpoint.FP", false, Split.class.getClassLoader()).getDeclaredField("cursorMode");
                cursorMode.setAccessible(true);
            }
            if (hold) {
                if (cursorBefore == null) cursorBefore = cursorMode.getBoolean(null);
                cursorMode.setBoolean(null, true);
            } else if (cursorBefore != null) {
                cursorMode.setBoolean(null, cursorBefore);
                cursorBefore = null;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            cursorBroken = true;
            System.out.println("[ViewpointSplit] controller pointer cannot free Viewpoint's cursor: " + e);
        }
    }

    public static boolean active() { return on; }

    // Called as UIManager.update starts, after everything that runs on the mouse this frame (Viewpoint's hooks on
    // Mouse.update among them): the UI reads the pointer whatever ran in between. No wheel here, Mouse.update has it.
    // Once a second, one line of what the UI is about to see, against what the pointer asks for.
    private static long tracedAt;
    private static Field lookCaptured;

    public static void beforeUi() {
        if (!on || broken) return;
        try {
            if (mouseX == null) {
                mouseX = Mouse.class.getDeclaredField("x");
                mouseY = Mouse.class.getDeclaredField("y");
                mouseX.setAccessible(true);
                mouseY.setAccessible(true);
            }
            int seenX = mouseX.getInt(null), seenY = mouseY.getInt(null);
            boolean[] down = Mouse.buttonDownStates;
            boolean seenLeft = down != null && down.length > 0 && down[0];
            mouseX.setInt(null, x);
            mouseY.setInt(null, y);
            if (down != null && down.length > 0) down[0] = left;
            if (down != null && down.length > 1) down[1] = right;
            long now = System.currentTimeMillis();
            if (now - tracedAt >= 1000) {
                tracedAt = now;
                trace(seenX, seenY, seenLeft);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            on = false;
            System.out.println("[ViewpointSplit] controller pointer off: " + e);
        }
    }

    private static void trace(int seenX, int seenY, boolean seenLeft) {
        String captured = "?", cursor = "?", top = "none";
        try {
            if (lookCaptured == null) {
                lookCaptured = Class.forName("viewpoint.input.Look", false, Split.class.getClassLoader()).getDeclaredField("captured");
                lookCaptured.setAccessible(true);
            }
            captured = String.valueOf(lookCaptured.getBoolean(null));
            if (cursorMode != null) cursor = String.valueOf(cursorMode.getBoolean(null));
            java.util.ArrayList<zombie.ui.UIElementInterface> ui = zombie.ui.UIManager.getUI();
            for (int i = ui.size() - 1; i >= 0; --i) {
                zombie.ui.UIElementInterface e = ui.get(i);
                if (Boolean.TRUE.equals(e.isVisible()) && Boolean.TRUE.equals(e.isPointOver(x, y))) {
                    top = e.getClass().getSimpleName();
                    if (e instanceof zombie.ui.UIElement u && u.getTable() != null) top = String.valueOf(u.getTable().rawget("Type"));
                    break;
                }
            }
        } catch (Throwable t) {
            top = "trace failed: " + t;
        }
        System.out.println("[ViewpointSplit] pointer at " + x + "," + y + " left=" + left + " right=" + right
            + " | before reapply the UI had " + seenX + "," + seenY + " left=" + seenLeft
            + " | Viewpoint mouse captured=" + captured + " free cursor=" + cursor + " | under pointer: " + top);
    }

    // Called at the end of Mouse.update.
    public static void apply() {
        if (!on || broken) return;
        if (System.nanoTime() - setAt > STALE_NANOS) {
            off();
            holdFreeCursor(false);
            staleReleased = true;
            System.out.println("[ViewpointSplit] controller pointer let go: nothing moved it for half a second");
            return;
        }
        try {
            if (mouseX == null) {
                mouseX = Mouse.class.getDeclaredField("x");
                mouseY = Mouse.class.getDeclaredField("y");
                mouseX.setAccessible(true);
                mouseY.setAccessible(true);
            }
            mouseX.setInt(null, x);
            mouseY.setInt(null, y);
            boolean[] down = Mouse.buttonDownStates;
            if (down != null && down.length > 0) down[0] = left;
            if (down != null && down.length > 1) down[1] = right;
            synchronized (PadPointer.class) {
                Mouse.wheelDelta += wheel;
                wheel = 0;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            on = false;
            System.out.println("[ViewpointSplit] controller pointer off: " + e);
        }
    }
}
