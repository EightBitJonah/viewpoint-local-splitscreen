package jp.viewpointsplit.settings;

import java.lang.reflect.Method;
import java.util.Map;

import jp.viewpointsplit.core.Part;
import jp.viewpointsplit.core.Players;
import jp.viewpointsplit.core.Split;
import jp.viewpointsplit.route.Calls;

// Player 2 has no settings window: her copy of Viewpoint follows player 1's settings (Part.SETTINGS), except the
// few it must keep its own value for (OWN) and the ones that cannot run twice in one process (forced).
// Lesson L9: a per-frame settings push built garbage (shader define strings, bind maps), so the sync runs about once
// a second and only pushes what player 1 changed since the last one.
public final class Settings {
    private Settings() {}

    /** Her copy started (again): the next sync brings every setting in line with player 1's. */
    public static void restarted() { pushed.clear(); }

    private static long lastSettingsSync;

    // Settings player 2's copy keeps its own value for: the sound cache (set in start), and the ones Viewpoint writes
    // while playing rather than from its settings window: first or third person on foot and seated (ThirdPerson.poll),
    // the shoulder (swapped in third person) and the seated eye height (SeatedEye). Every other setting follows player
    // 1's: player 2 has no settings window, so anything kept "per player" was only ever frozen at what it was when she
    // joined (loot menu, controller binds, camera, ...). That included onboarding.finished/edition, which FP.toggle
    // checks before switching to first person (Onboarding.blocks): set up after she joined, her copy never let her in.
    private static final String[] OWN = { "assets.soundFiles", "camera.thirdPersonOnFoot", "camera.thirdPersonSeated",
            "camera.shoulder", "debug.seatedEye" };


    private static boolean shared(String key) {
        for (String own : OWN) if (key.equals(own)) return false;
        return true;
    }

    // Upscaling player 2's copy can't follow player 1 into. The upscalers run on a Vulkan device of Viewpoint's own,
    // opened with LWJGL's VK.create, which both copies share (org.lwjgl.vulkan is not copied): VulkanDevice counts its
    // devices to create and destroy VK once, and her copy now counts on player 1's copy's counter (vkLoaders), so FSR 3 and
    // XeSS open a second device without VK.create throwing "Vulkan has already been created". DLSS stays off for her:
    // NVIDIA Streamline initialises once per process, and so does frame generation's swapchain hook.
    private static String forced(String key, String value) {
        if (key.equals("graphics.frameGeneration")) return "false";
        if (key.startsWith("pack.") && key.endsWith(".upscaling") && "dlss".equals(value)) return "off";
        return null;
    }

    /** start: switch off what forced names in player 2's copy before her first frame can open it. */
    public static void forceOff() throws Exception {
        Class<?> setting = Class.forName("viewpoint.platform.LiveSettings$Setting", true, Split.second());
        java.lang.reflect.Field key = setting.getDeclaredField("key");
        key.setAccessible(true);
        Method text = setting.getDeclaredMethod("text");
        text.setAccessible(true);
        Method put = Calls.method("viewpoint.platform.LiveSettings", "put", 2);
        for (Object s : new java.util.ArrayList<>((java.util.List<?>) Calls.method("viewpoint.platform.LiveSettings", "all", 0).invoke(null))) {
            String k = (String) key.get(s);
            String off = k == null ? null : forced(k, (String) text.invoke(s));
            if (off != null) put.invoke(null, k, off);
        }
    }

    private static final int LOGGED_KEYS = 12; // a long sync (e.g. a new shader pack's options) logs the first few

    // Player 1's value of each setting as of the last sync. Only settings player 1 changed since then are pushed, so a
    // setting player 2's copy writes itself while playing is left alone until player 1 changes it. Cleared when her
    // copy starts, so it first takes everything that differs.
    private static final Map<String, String> pushed = new java.util.concurrent.ConcurrentHashMap<>();
    private static Method stockAll, stockText;
    private static java.lang.reflect.Field stockKey;
    private static final java.util.ArrayList<Object> scan = new java.util.ArrayList<>(); // reused each sync

    /**
     * Player 2's copy reads Viewpoint's settings once, when it starts. Anything that changes afterwards (a shader pack
     * picked in the settings window, or switched by an add-on such as TrueWeathers a few seconds into play) never
     * reached it, so the two views drifted apart. About once a second, copy every setting (all but OWN) that player 1
     * changed since the last sync and that differs from player 2's copy, in memory only; then her copy's Graphics.changed
     * applies rendering changes, and controller bind changes are re-read, as SettingsWindow.update does for player 1.
     */
    public static void sync() {
        if (Split.inside() || !Split.active()) return;
        if (Split.secondFailed()) return; // checked here because this is the one place that runs once per UI frame
        if (!Part.SETTINGS.on()) return;
        long now = System.nanoTime();
        if (now - lastSettingsSync < 1_000_000_000L) return;
        lastSettingsSync = now;
        try {
            if (stockAll == null) {
                ClassLoader app = Split.class.getClassLoader();
                Class<?> ls = Class.forName("viewpoint.platform.LiveSettings", true, app);
                Class<?> setting = Class.forName("viewpoint.platform.LiveSettings$Setting", true, app);
                Method all = ls.getDeclaredMethod("all");
                // Setting.text, not LiveSettings.value(key): value looks the key up through the whole list again,
                // which made every sync quadratic in the number of settings.
                Method text = setting.getDeclaredMethod("text");
                java.lang.reflect.Field key = setting.getDeclaredField("key");
                all.setAccessible(true);
                text.setAccessible(true);
                key.setAccessible(true);
                stockAll = all;
                stockText = text;
                stockKey = key;
            }
            StringBuilder changed = new StringBuilder();
            int count = 0;
            boolean pad = false;
            scan.clear();
            scan.addAll((java.util.List<?>) stockAll.invoke(null));
            for (Object setting : scan) {
                String key = (String) stockKey.get(setting);
                if (key == null || !shared(key)) continue;
                String mine = (String) stockText.invoke(setting);
                String off = mine == null ? null : forced(key, mine);
                if (off != null) mine = off;
                if (mine == null || mine.equals(pushed.get(key))) continue; // unchanged on player 1's side
                Object theirs = Calls.tryCall("viewpoint.platform.LiveSettings", "value", new Object[] { key });
                if (theirs == Calls.FAILED) continue; // try again next sync
                if (!mine.equals(theirs)) {
                    // Only a put that went through counts as pushed; a failed one is retried next sync.
                    if (Calls.tryCall("viewpoint.platform.LiveSettings", "put", new Object[] { key, mine }) == Calls.FAILED) continue;
                    pad |= key.startsWith("pad.");
                    if (count++ < LOGGED_KEYS) changed.append(' ').append(key).append('=').append(mine);
                }
                pushed.put(key, mine);
            }
            scan.clear();
            if (pad) {
                Calls.call("viewpoint.platform.PadGlyphs", "update", Calls.NO_ARGS);
                Calls.call("viewpoint.platform.PadBinds", "refresh", Calls.NO_ARGS);
            }
            // Apply them, as SettingsWindow.update does for the stock copy when a setting changed (shader pack, presets,
            // options). Only here: every frame it rebuilt the pack's whole define string to find nothing new.
            if (count > 0) Calls.call("viewpoint.platform.Graphics", "changed", Calls.NO_ARGS);
            if (count > 0) Split.log("player 2's view took player 1's settings:" + changed + (count > LOGGED_KEYS ? " (+" + (count - LOGGED_KEYS) + " more)" : ""));
        } catch (Throwable t) {
            Part.SETTINGS.off("could not sync player 2's settings: " + t);
        }
    }
}
