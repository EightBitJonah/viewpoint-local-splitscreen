package jp.viewpointsplit;

import java.lang.reflect.Method;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;

import zombie.UpdateSchedulerSimulationLevel;
import zombie.characters.IsoPlayer;
import zombie.core.skinnedmodel.ModelManager;
import zombie.core.skinnedmodel.animation.AnimationPlayer;
import zombie.iso.IsoCamera;

// Shared coordinator between the stock Viewpoint (player 1) and a second, isolated copy (player 2).
// Lives in the game's class loader, so both copies and every inlined patch see the same instance.
public final class Router {
    private static volatile ClassLoader second;
    private static volatile boolean ready;
    private static volatile boolean broken;
    // class -> "name/argc" -> method in the second copy. Lookups reuse the patches' constant strings, so the hot path
    // (hooks fired per character per frame) neither builds a key nor takes a lock.
    private static final Map<String, Map<String, Method>> methods = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Object[] NO_ARGS = {};
    private static final Object FAILED = new Object(); // tryCall's answer when the call threw
    // >0 while this thread is running code inside the second copy; stops patches re-routing into it
    private static final ThreadLocal<int[]> depth = ThreadLocal.withInitial(() -> new int[1]);
    private static final Map<String, Boolean> failedOnce = new HashMap<>();
    private static long routed, forwarded, lastReport;

    private Router() {}

    // ---- who is player 2 ----

    static IsoPlayer p2() {
        IsoPlayer[] ps = IsoPlayer.players;
        return ps.length > 1 ? ps[1] : null;
    }

    static boolean inside() { return depth.get()[0] > 0; }

    /** True once the second copy is running and player 2 exists. */
    public static boolean active() {
        if (!ready || broken) return false;
        if (p2() == null) {
            ready = false;
            releasePending = true; // releaseParked, on the next UI frame
            log("player 2 left; second view parked");
            return false;
        }
        return true;
    }

    /** Player 2's copy's class loader while it runs and this thread is not inside it, else null (for add-on mods). */
    public static ClassLoader secondCopy() { return !inside() && active() ? second : null; }

    // Context tests used by the generated patches. All are false inside the second copy.
    public static boolean render2() {
        if (inside() || broken || IsoCamera.frameState.playerIndex != 1 || p2() == null) return false;
        if (!ready) start(); // first player-2 render pass happens on the game thread, like stock Viewpoint
        return ready;
    }
    public static boolean update2() { return !inside() && active() && IsoPlayer.getInstance() == p2(); }
    public static boolean player2(Object who) { return !inside() && who != null && active() && who == p2(); }
    public static boolean pad2(int joypad) { return !inside() && active() && joypad >= 0 && joypad == p2().getJoypadBind(); }

    /**
     * Menu presses (Viewpoint.Pads.menuPress) from player 2's controller go to her copy only while she is alive in the
     * world. Dead, or on the new-character screen, her copy's interaction menu is frozen as it was and would swallow
     * the D-pad and bumpers the game's own menus need.
     */
    public static boolean menu2(int joypad) {
        if (!pad2(joypad)) return false;
        IsoPlayer p = p2();
        return p != null && !p.isDead() && p.getCurrentSquare() != null;
    }
    public static boolean index2(int playerIndex) { return !inside() && active() && playerIndex == 1; }

    // The aim input hooks (precisionAimDown, aimAxisApplied) run in each player's IsoPlayer.updateInternal2, but
    // IsoPlayer.getInstance() is player 2 for the whole world update (see update2's users), so routed by update2,
    // player 1's precision aim was answered by her copy: no, and the game kept player 1's reticle in CURSOR mode, where
    // CombatManager.updateReticle never makes the hit list Viewpoint's ring lives on (it showed only on firing).
    private static boolean reticleUpdateFailed;

    /** After CombatManager.update (game thread): player 2's reticle refresh, as the game does player 1's (Patch_ReticleUpdate2). */
    public static void reticleUpdate2() {
        if (reticleUpdateFailed || inside() || !active()) return;
        IsoPlayer p = p2();
        if (p == null || !p.isWeaponReady()) return;
        try {
            zombie.CombatManager.getInstance().updateReticle(p);
        } catch (Throwable t) {
            reticleUpdateFailed = true;
            log("could not refresh player 2's reticle: " + t);
        }
    }

    /** The player whose input component this is. */
    public static boolean input2(zombie.characters.component.CharacterInputComponent input) {
        return input != null && player2(input.getECSOwnerEntity());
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
        if (inside() || !active() || reticle == null) return false;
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
    public static void reticleDone() { if (!inside()) reticleDrawing = -1; }

    /** CombatHooks.reticleArm and isoReticleDone: whose reticle is being drawn, or render2 outside the reticles. */
    public static boolean reticleNow2() {
        int drawing = reticleDrawing;
        return drawing < 0 ? render2() : !inside() && active() && drawing == 1;
    }

    /** Player 2's sound listener: the second copy places it at her first-person head (Hearing.listen). */
    public static boolean listener2(Object l) {
        boolean mine = !inside() && active() && l instanceof fmod.fmod.SoundListener && ((fmod.fmod.SoundListener) l).index == 1;
        if (mine) listenerTicks++;
        return mine;
    }

    /**
     * Sounds nearer player 2 than player 1. Viewpoint's SoundLift raises each sound by the terrain height measured from
     * its copy's own scene, which is centred on that copy's player. From the stock copy, a sound by player 2 moved by
     * the ground's height difference between the two players and no longer met her ears (muffled, or lost). Her copy
     * lifts these, so they line up with her listener.
     */
    public static boolean emitter2(Object e) {
        if (inside() || !active() || !(e instanceof fmod.fmod.FMODSoundEmitter)) return false;
        fmod.fmod.FMODSoundEmitter em = (fmod.fmod.FMODSoundEmitter) e;
        IsoPlayer b = p2(), a = IsoPlayer.players[0];
        if (a == null) return true;
        float da = (em.x - a.getX()) * (em.x - a.getX()) + (em.y - a.getY()) * (em.y - a.getY());
        float db = (em.x - b.getX()) * (em.x - b.getX()) + (em.y - b.getY()) * (em.y - b.getY());
        return db < da;
    }

    // for the 30 s report: whether player 2's listener is being placed, and where
    private static long listenerTicks, listenerSets;
    private static int lastSlot = -1;
    private static float lastX, lastY, lastZ;

    /**
     * FMOD_Studio_Listener3D as the second copy calls it: Viewpoint always writes listener slot 0 (player 1's). Write
     * player 2's slot instead, numbered the way the game's SoundListener does: active players before her.
     */
    public static void listener3D(int slot, float x, float y, float z, float vx, float vy, float vz,
                                  float fx, float fy, float fz, float ux, float uy, float uz) {
        int mine = 0;
        IsoPlayer[] ps = IsoPlayer.players;
        for (int i = 0; i < IsoPlayer.numPlayers && i < 1 && i < ps.length; i++) if (ps[i] != null) mine++;
        listenerSets++; lastSlot = mine; lastX = x; lastY = y; lastZ = z;
        fmod.javafmod.FMOD_Studio_Listener3D(mine, x, y, z, vx, vy, vz, fx, fy, fz, ux, uy, uz);
    }

    // ---- the loot/interaction panel, drawn by the second copy into player 2's part of the screen ----
    // SecondLoader points LootPanel's full-screen size and its two draw calls here (second copy only).

    public static int screenW2() { return IsoCamera.getScreenWidth(1); }
    public static int screenH2() { return IsoCamera.getScreenHeight(1); }

    public static void renderi2(zombie.core.SpriteRenderer r, zombie.core.textures.Texture t, int x, int y, int w, int h,
                                float cr, float cg, float cb, float ca, java.util.function.Consumer<zombie.core.textures.TextureDraw> f) {
        r.renderi(t, x + IsoCamera.getScreenLeft(1), y + IsoCamera.getScreenTop(1), w, h, cr, cg, cb, ca, f);
    }

    public static void drawString2(zombie.ui.TextManager tm, zombie.ui.UIFont font, double x, double y, String text,
                                   double cr, double cg, double cb, double ca) {
        tm.DrawString(font, x + IsoCamera.getScreenLeft(1), y + IsoCamera.getScreenTop(1), text, cr, cg, cb, ca);
    }

    // ---- the action progress bar (Patch_ProgressBarSplit) ----

    /**
     * After Viewpoint's ProgressBar.placed (ActionProgressBar.updateScreenPos, each player's frame). In first person it
     * centres the bar on the whole window, but the game draws each player's bar in that player's text pass, whose
     * origin is the corner of their part of the screen: player 1's sat on the divider. Player 2's never reached her
     * copy, so in first person it kept the game's isometric spot over her head. Hers goes to her copy (as its player
     * 0), then a bar Viewpoint centred is moved to the middle of that player's part, at the same height in it.
     */
    public static void progressBarPlaced(zombie.ui.ActionProgressBar bar, int playerIndex) {
        if (inside() || bar == null || playerIndex > 1 || !active()) return;
        if (playerIndex == 1) call("viewpoint.game.ProgressBar", "placed", new Object[] { bar, 0 });
        zombie.core.Core core = zombie.core.Core.getInstance();
        double whole = core.getScreenWidth(), tall = core.getScreenHeight(), width = bar.getWidth();
        if (Math.abs(bar.getX() - (whole / 2 - width / 2)) > 0.5) return; // isometric: the game's spot over the head
        bar.setX(IsoCamera.getScreenWidth(playerIndex) / 2.0 - width / 2);
        bar.setY(bar.getY() * IsoCamera.getScreenHeight(playerIndex) / tall);
    }

    // ---- the shared sound mix (Patch_MixListener, Patch_MixPanic) ----

    private static final ThreadLocal<IsoPlayer[]> mixForced = ThreadLocal.withInitial(() -> new IsoPlayer[1]);

    private static boolean indoors(IsoPlayer p) {
        zombie.iso.IsoGridSquare sq = p.getCurrentSquare();
        return sq != null && sq.isInARoom();
    }

    private static boolean hears(IsoPlayer p) {
        return p != null && !p.isDead() && p.getCurrentSquare() != null && !p.hasTrait(zombie.scripting.objects.CharacterTrait.DEAF);
    }

    /**
     * Who the mix-wide effects follow. The game says player 1 (the first living, hearing player). With two players:
     * whoever is outdoors when the other is indoors, so being inside only muffles outdoor sound when both are inside,
     * and the reverb/room/wall effects follow that same player. Otherwise player 1, as the game does.
     */
    public static zombie.characters.IsoGameCharacter mixListener(zombie.characters.IsoGameCharacter game) {
        IsoPlayer forced = mixForced.get()[0];
        if (forced != null) return forced;
        IsoPlayer[] ps = IsoPlayer.players;
        if (ps.length < 2) return game;
        IsoPlayer a = ps[0], b = ps[1];
        if (!hears(a) || !hears(b)) return game;
        return indoors(a) && !indoors(b) ? b : game;
    }

    /** Panic muffling: as much as the calmer of the two players is panicking. */
    public static float mixPanic(Object param, float value) {
        IsoPlayer[] slot = mixForced.get();
        if (slot[0] != null || !(param instanceof zombie.audio.parameters.ParameterMoodlePanic)) return value;
        IsoPlayer[] ps = IsoPlayer.players;
        if (ps.length < 2 || !hears(ps[0]) || !hears(ps[1])) return value;
        float min = value;
        for (int i = 0; i < 2; i++) {
            slot[0] = ps[i];
            try {
                min = Math.min(min, ((zombie.audio.parameters.ParameterMoodlePanic) param).calculateCurrentValue());
            } finally {
                slot[0] = null;
            }
        }
        return min;
    }

    /** Player index as the second copy sees it: player 2 is its player 0 (see players2). */
    public static int swapIndex(int playerIndex) { return playerIndex == 1 ? 0 : playerIndex == 0 ? 1 : playerIndex; }

    // ---- hooks where both copies have a say (Patch_SimLevel, Patch_ModelRate) ----

    /**
     * Zombie simulation level: Viewpoint thins out zombies far from "player 0", so the stock copy alone starves the
     * ones around player 2. Ask the second copy too and keep whichever level simulates more.
     */
    public static UpdateSchedulerSimulationLevel simLevel(UpdateSchedulerSimulationLevel stock, Object who, UpdateSchedulerSimulationLevel in) {
        if (inside() || !active()) return stock;
        Object r = call("viewpoint.Hooks", "simulationLevel", new Object[] { who, in });
        if (!(r instanceof UpdateSchedulerSimulationLevel)) return stock;
        UpdateSchedulerSimulationLevel second = (UpdateSchedulerSimulationLevel) r;
        return stock == null || second.ordinal() > stock.ordinal() ? second : stock; // FULL is the last constant
    }

    private static final ThreadLocal<boolean[]> capturing2 = ThreadLocal.withInitial(() -> new boolean[1]);

    /**
     * SpriteRenderer.drawGeneric for 3D object and item models (doors, furniture, floor items). Viewpoint captures
     * them into its scene while it has the game draw nearby objects. The game only reaches the stock copy's hook, so:
     * outside the second copy, offer the drawer to the second copy as well (either may capture it); inside it (the
     * second copy is the one asking the game to draw), it belongs to the second copy, not the stock one.
     */
    public static boolean drawGeneric(boolean stock, Object drawer) {
        if (broken || second == null || !ready) return stock;
        boolean[] busy = capturing2.get();
        if (busy[0]) return stock; // the second copy's own run of this patch
        if (!inside() && !active()) return stock;
        busy[0] = true;
        try {
            return stock || Boolean.TRUE.equals(call("viewpoint.Hooks", "skipDrawGeneric", new Object[] { drawer }));
        } finally {
            busy[0] = false;
        }
    }

    private static boolean bonesBefore;

    /** Before the stock copy's modelSlotUpdating: remember whether the game meant to update this slot's bones. */
    public static void bonesStarting(ModelManager.ModelSlot slot) {
        if (inside()) return; // the second copy's own run of this patch, from bonesUpdating
        AnimationPlayer ap = slot != null && slot.character != null ? slot.character.getAnimationPlayer() : null;
        bonesBefore = ap != null && ap.updateBones;
    }

    /**
     * After it: each copy's CharacterRate may switch off bone updates for characters it is pacing. Run the second
     * copy too, then skip the update only if every copy that paces this character wanted it skipped; otherwise a
     * zombie both players can see would animate at the slower of the two rates.
     */
    public static void bonesUpdating(ModelManager.ModelSlot slot) {
        if (inside() || !active()) return;
        AnimationPlayer ap = slot != null && slot.character != null ? slot.character.getAnimationPlayer() : null;
        if (ap == null || !bonesBefore) { call("viewpoint.Hooks", "modelSlotUpdating", new Object[] { slot }); return; }
        boolean stockSkip = !ap.updateBones;
        ap.updateBones = true;
        call("viewpoint.Hooks", "modelSlotUpdating", new Object[] { slot });
        boolean secondSkip = !ap.updateBones;
        boolean stockPaces = paces(false, slot.character);
        boolean secondPaces = paces(true, slot.character);
        boolean wanted = (stockPaces && !stockSkip) || (secondPaces && !secondSkip) || (!stockPaces && !secondPaces);
        ap.updateBones = wanted || !(stockSkip || secondSkip);
    }

    // Each copy's CharacterRate.entries, looked up once: this runs for every animated character.
    private static volatile java.lang.reflect.Field stockRate, secondRate;

    /** Whether that copy's CharacterRate keeps a pacing entry for this character. */
    private static boolean paces(boolean secondCopy, Object character) {
        try {
            java.lang.reflect.Field f = secondCopy ? secondRate : stockRate;
            if (f == null) {
                ClassLoader loader = secondCopy ? second : Router.class.getClassLoader();
                f = Class.forName("viewpoint.models.CharacterRate", true, loader).getDeclaredField("entries");
                f.setAccessible(true);
                if (secondCopy) secondRate = f; else stockRate = f;
            }
            return ((Map<?, ?>) f.get(null)).containsKey(character);
        } catch (Throwable t) {
            return true; // unknown: let its skip count
        }
    }

    // ---- player 1's interaction panel (Patch_PanelArea, Patch_ScreenWidth/Height) ----

    private static volatile Thread panelThread; // the thread drawing player 1's panel, while it does

    public static void panelBegin() {
        if (!inside() && active()) panelThread = Thread.currentThread();
    }

    public static void panelEnd() { panelThread = null; }

    /** Core.getScreenWidth while player 1's panel renders in split-screen: player 1's part of the screen. */
    public static int panelWidth(int whole) {
        Thread t = Thread.currentThread();
        if (panelThread != t) return whole;
        // IsoCamera.getScreenWidth(0) is Core.getScreenWidth() halved, and that inner call comes back through this
        // patch: switch it off for the lookup so the inner call gets the plain window size (no recursion).
        panelThread = null;
        try {
            return IsoCamera.getScreenWidth(0);
        } finally {
            panelThread = t;
        }
    }

    /** Core.getScreenHeight while player 1's panel renders in split-screen. Same guard as panelWidth. */
    public static int panelHeight(int whole) {
        Thread t = Thread.currentThread();
        if (panelThread != t) return whole;
        panelThread = null;
        try {
            return IsoCamera.getScreenHeight(0);
        } finally {
            panelThread = t;
        }
    }

    // ---- settings follow player 1's (Patch_SettingsSync) ----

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
    private static void forceOff() throws Exception {
        Class<?> setting = Class.forName("viewpoint.platform.LiveSettings$Setting", true, second);
        java.lang.reflect.Field key = setting.getDeclaredField("key");
        key.setAccessible(true);
        Method text = setting.getDeclaredMethod("text");
        text.setAccessible(true);
        Method put = method("viewpoint.platform.LiveSettings", "put", 2);
        for (Object s : new java.util.ArrayList<>((java.util.List<?>) method("viewpoint.platform.LiveSettings", "all", 0).invoke(null))) {
            String k = (String) key.get(s);
            String off = k == null ? null : forced(k, (String) text.invoke(s));
            if (off != null) put.invoke(null, k, off);
        }
    }

    // VulkanDevice.onLoader in player 1's copy: her copy's reads and writes of its own come here (SecondLoader), so both copies
    // count their Vulkan devices on one counter and VK is created by the first and destroyed by the last.
    private static java.lang.reflect.Field vkLoaders;

    private static java.lang.reflect.Field vkLoaders() throws ReflectiveOperationException {
        if (vkLoaders == null) {
            java.lang.reflect.Field f = Class.forName("viewpoint.upscale.VulkanDevice", false, Router.class.getClassLoader())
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

    private static final int LOGGED_KEYS = 12; // a long sync (e.g. a new shader pack's options) logs the first few

    // Player 1's value of each setting as of the last sync. Only settings player 1 changed since then are pushed, so a
    // setting player 2's copy writes itself while playing is left alone until player 1 changes it. Cleared when her
    // copy starts, so it first takes everything that differs.
    private static final Map<String, String> pushed = new java.util.concurrent.ConcurrentHashMap<>();
    private static boolean settingsSyncFailed;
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
    public static void syncSettings2() {
        if (inside() || !active()) return;
        if (secondFailed()) return;
        long now = System.nanoTime();
        if (now - lastSettingsSync < 1_000_000_000L) return;
        lastSettingsSync = now;
        try {
            if (stockAll == null) {
                ClassLoader app = Router.class.getClassLoader();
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
                Object theirs = tryCall("viewpoint.platform.LiveSettings", "value", new Object[] { key });
                if (theirs == FAILED) continue; // try again next sync
                if (!mine.equals(theirs)) {
                    // Only a put that went through counts as pushed; a failed one is retried next sync.
                    if (tryCall("viewpoint.platform.LiveSettings", "put", new Object[] { key, mine }) == FAILED) continue;
                    pad |= key.startsWith("pad.");
                    if (count++ < LOGGED_KEYS) changed.append(' ').append(key).append('=').append(mine);
                }
                pushed.put(key, mine);
            }
            scan.clear();
            if (pad) {
                call("viewpoint.platform.PadGlyphs", "update", NO_ARGS);
                call("viewpoint.platform.PadBinds", "refresh", NO_ARGS);
            }
            // Apply them, as SettingsWindow.update does for the stock copy when a setting changed (shader pack, presets,
            // options). Only here: every frame it rebuilt the pack's whole define string to find nothing new.
            if (count > 0) call("viewpoint.platform.Graphics", "changed", NO_ARGS);
            if (count > 0) log("player 2's view took player 1's settings:" + changed + (count > LOGGED_KEYS ? " (+" + (count - LOGGED_KEYS) + " more)" : ""));
        } catch (Throwable t) {
            if (!settingsSyncFailed) {
                settingsSyncFailed = true;
                log("could not sync player 2's settings: " + t);
            }
        }
    }

    // ---- player 2's Viewpoint switched itself off ----

    private static java.lang.reflect.Field drawerFailed;
    private static boolean drawerUnknown;

    /**
     * Viewpoint switches a copy off for good after an error while drawing (SceneDrawer.fail). Player 2's copy then
     * draws nothing and places nothing, but routing went on: her hooks still went to it, so her view stayed blank and
     * the sounds near her (listener, emitters) were left to a copy that no longer placed them. Once a UI frame: stop
     * routing to it, so she falls back to the game's own view and sound until the game restarts.
     */
    private static boolean secondFailed() {
        if (drawerUnknown) return false;
        try {
            java.lang.reflect.Field f = drawerFailed;
            if (f == null) {
                f = Class.forName("viewpoint.SceneDrawer", false, second).getDeclaredField("failed");
                f.setAccessible(true);
                drawerFailed = f;
            }
            if (!f.getBoolean(null)) return false;
        } catch (Throwable t) {
            drawerUnknown = true;
            log("cannot watch player 2's view for errors: " + t);
            return false;
        }
        broken = true;
        log("player 2's Viewpoint stopped after an error (the [Viewpoint] lines above): her view and sound go back to the game's own until restart");
        return true;
    }

    // ---- model packs (Patch_PackRegister) ----

    private static final java.util.List<String[]> packs = new java.util.ArrayList<>();

    /** Player 2's copy uses player 1's model packs (SecondLoader.SHARED), so there is nothing to hand over. */
    static boolean packsShared() { return second instanceof SecondLoader s && s.sharesPacks(); }

    /** A pack the stock copy accepted: keep it for the second copy, and hand it over now if that copy is running. */
    public static void packRegistered(String a, String b) {
        if (inside()) return; // the second copy's own register, from the replay below
        synchronized (packs) { packs.add(new String[] { a, b }); }
        if (ready && !broken && !packsShared()) call("viewpoint.packs.ModelPacks", "register", new Object[] { a, b });
    }

    private static void replayPacks() throws Exception {
        if (packsShared()) {
            log("model packs shared with player 2's view (loaded once)");
            return;
        }
        String[][] all;
        synchronized (packs) { all = packs.toArray(new String[0][]); }
        for (String[] p : all) method("viewpoint.packs.ModelPacks", "register", 2).invoke(null, (Object) p[0], (Object) p[1]);
        if (all.length > 0) log("model packs handed to player 2's view: " + all.length);
    }

    // ---- settled model packs, handed to both copies (Patch_PackSettled, SecondLoader's rewrite of ModelWaits) ----

    private static final java.util.concurrent.ConcurrentLinkedQueue<Object> settledFor2 = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static final long SETTLED_IDLE_NANOS = 500_000_000L;
    private static volatile long settled1At;
    private static final ThreadLocal<boolean[]> pumping = ThreadLocal.withInitial(() -> new boolean[1]);
    private static volatile Method realSettled;

    /** Each return of the shared PackModels.settled: player 2's copy gets its own copy of the model. */
    public static void settled1(Object model) {
        if (!packsShared()) return; // not shared: each copy has its own PackModels and this runs in both
        if (!pumping.get()[0]) settled1At = System.nanoTime(); // player 1's ModelWaits is polling
        if (model != null && ready && !broken) settledFor2.add(model);
    }

    /**
     * PackModels.settled as player 2's ModelWaits sees it. While player 1's copy polls the queue (it does each frame
     * it draws in 3D), its models arrive through settled1. When it does not (player 1 in isometric view), take them
     * from the queue here; settled1 still hands each over. Player 1's copy starts its caches over when it is back in 3D.
     */
    public static Object settled2() {
        Object m = settledFor2.poll();
        if (m != null || System.nanoTime() - settled1At < SETTLED_IDLE_NANOS) return m;
        boolean[] p = pumping.get();
        p[0] = true;
        try {
            Method real = realSettled;
            if (real == null) realSettled = real = Class.forName("viewpoint.render.PackModels", true, Router.class.getClassLoader()).getMethod("settled");
            real.invoke(null);
        } catch (Throwable t) {
            synchronized (failedOnce) {
                if (failedOnce.put("PackModels.settled", true) == null) log("player 2's view cannot take settled models: " + t);
            }
        } finally {
            p[0] = false;
        }
        return settledFor2.poll();
    }

    // ---- player 2's view switch (the back-button wheel, see SplitLua) ----

    /** Asks the second copy to cycle first/third/iso; its own renderWorld applies it on player 2's next frame. */
    public static void cycle2() {
        if (inside() || !active()) return;
        call("viewpoint.FP", "cycleView", new Object[0]);
    }

    /** The view player 2's wheel would switch to next, or null while the second copy isn't running. */
    public static String next2() {
        if (inside() || !active()) return null;
        Object r = call("viewpoint.FP", "nextView", new Object[0]);
        return r instanceof String ? (String) r : null;
    }

    // ---- calls into the second copy ----

    /** Fire-and-forget: run the same hook in the second copy. */
    public static void fwd(String cls, String name, Object... args) {
        if (inside() || !active()) return;
        forwarded++;
        call(cls, name, args);
    }

    /** fwd for hooks without arguments (modelSlotUpdated, frameSwapped, ...): no varargs array a call. */
    public static void fwd(String cls, String name) {
        if (inside() || !active()) return;
        forwarded++;
        call(cls, name, NO_ARGS);
    }

    /**
     * Run the hook in the second copy and return its result, or {@code fallback} if it threw. A null result is passed
     * on as it is: Viewpoint's picks answer null on purpose ("aimed at nothing", MouseTargets.picked), and the stock
     * copy hands that null straight to the game, so treating it as a failure let player 2 open the vanilla pick.
     */
    public static Object route(Object fallback, String cls, String name, Object... args) {
        routed++;
        Object r = tryCall(cls, name, args);
        report();
        return r == FAILED ? fallback : r;
    }

    public static boolean routeZ(boolean fallback, String cls, String name, Object... a) { return (Boolean) route(fallback, cls, name, a); }
    public static int routeI(int fallback, String cls, String name, Object... a) { return (Integer) route(fallback, cls, name, a); }
    public static float routeF(float fallback, String cls, String name, Object... a) { return (Float) route(fallback, cls, name, a); }
    public static boolean orZ(boolean primary, String cls, String name, Object... a) {
        if (inside() || !active()) return primary;
        Object r = call(cls, name, a);
        return primary || Boolean.TRUE.equals(r);
    }

    private static Object call(String cls, String name, Object[] args) {
        Object r = tryCall(cls, name, args);
        return r == FAILED ? null : r;
    }

    /** As call, but a call that threw answers FAILED, so callers can tell it from a void method or a null result. */
    private static Object tryCall(String cls, String name, Object[] args) {
        int[] d = depth.get();
        d[0]++;
        try {
            return method(cls, name, args.length).invoke(null, args);
        } catch (Throwable t) {
            Throwable c = t instanceof java.lang.reflect.InvocationTargetException ? t.getCause() : t;
            synchronized (failedOnce) {
                if (failedOnce.put(cls + "." + name, true) == null) {
                    log("second view error in " + cls + "." + name + ": " + c);
                    c.printStackTrace(System.out);
                }
            }
            return FAILED;
        } finally {
            d[0]--;
        }
    }

    // Matches on argument count too: some names are overloaded (LiveSettings.load() and load(Properties)). The name
    // key is only built on a miss; hits look up the patches' own constant strings.
    private static Method method(String cls, String name, int argc) throws Exception {
        Map<String, Method> byName = methods.get(cls);
        if (byName == null) byName = methods.computeIfAbsent(cls, k -> new java.util.concurrent.ConcurrentHashMap<>());
        Method m = byName.get(name);
        if (m != null && m.getParameterCount() == argc) return m;
        String key = name + "/" + argc;
        m = byName.get(key);
        if (m != null) return m;
        for (Method c : Class.forName(cls, true, second).getDeclaredMethods())
            if (c.getName().equals(name) && c.getParameterCount() == argc && java.lang.reflect.Modifier.isStatic(c.getModifiers())) { m = c; break; }
        if (m == null) throw new NoSuchMethodException(cls + "#" + key);
        m.setAccessible(true);
        byName.putIfAbsent(key, m);
        byName.putIfAbsent(name, m); // the first arity seen gets the allocation-free slot
        return m;
    }

    // ---- lifecycle ----

    private static synchronized void start() {
        if (ready || broken) return;
        try {
            if (second == null) {
                URL jar = Class.forName("viewpoint.FP").getProtectionDomain().getCodeSource().getLocation();
                second = new SecondLoader(jar, Router.class.getClassLoader());
                log("second Viewpoint loaded from " + jar);
            }
            int[] d = depth.get();
            d[0]++;
            try {
                // Settings first, as SettingsWindow.update does for the stock copy each UI frame (all three run once).
                // Without them the second copy never reads viewpoint-live.properties, so its setup screen counts as
                // unfinished and first person never switches on.
                method("viewpoint.platform.Graphics", "start", 0).invoke(null);
                method("viewpoint.platform.Keys", "start", 0).invoke(null);
                method("viewpoint.platform.LiveSettings", "load", 0).invoke(null);
                // Game sounds load through the stock copy, so a second pre-decoded sound cache is ~128 MiB never used.
                // put() changes the in-memory value only; nothing in the second copy saves settings.
                method("viewpoint.platform.LiveSettings", "put", 2).invoke(null, "assets.soundFiles", "false");
                // As SettingsWindow.update does next for the stock copy: list the shader packs and re-apply the saved
                // pick. Without it the saved pack (e.g. trueweathers) is not a known choice yet and the second copy
                // draws the plain default pack: no pack passes, no eye adaptation, black at night.
                method("viewpoint.platform.Graphics", "update", 0).invoke(null);
                forceOff(); // after update, so every listed pack's upscaling is there to switch off
                // ...then, as SettingsWindow.update goes on to do: controller binds and glyphs, and Graphics.changed,
                // which is what actually switches to the chosen pack with its presets and options.
                // (Not LiveSettings.save: the second copy never writes the settings file.)
                method("viewpoint.platform.PadGlyphs", "update", 0).invoke(null);
                method("viewpoint.platform.PadBinds", "refresh", 0).invoke(null);
                method("viewpoint.platform.Graphics", "changed", 0).invoke(null);
                replayPacks();
                // Same start-up the stock copy gets from its own hooks; gameLoaded also clears stale caches on re-join.
                method("viewpoint.Hooks", "gameLoaded", 0).invoke(null);
                method("viewpoint.assets.Warmup", "playStarted", 0).invoke(null);
                method("viewpoint.game.AnimalSets", "load", 0).invoke(null);
            } finally {
                d[0]--;
            }
            pushed.clear(); // a fresh copy: let the next sync bring it in line with player 1 again
            settledFor2.clear(); // from before she left: her caches started over
            releasePending = false; // back before her caches were let go: keep them
            drainFrames = 0;
            ready = true;
            log("second view ready for player 2");
        } catch (Throwable t) {
            broken = true; // never retry a failed start every frame
            log("second view failed to start, player 2 stays vanilla: " + t);
            t.printStackTrace(System.out);
        }
    }

    // ---- letting go of a parked copy's caches (Patch_SettingsSync, Patch_ParkRelease) ----

    // Viewpoint has no teardown for a whole copy (its GL objects would leak if the loader were simply dropped, and a
    // fresh copy on re-join would leak another set), so a parked copy keeps its classes but lets go of its caches the
    // way Viewpoint itself starts over when the cell changes or the view switches (FP.resetCaches, FarWorld.clear).
    // Those retire their GPU memory to Retirement, which frees it after a GPU fence passes; the copy's own frames
    // drive that, and a parked copy has none, so the render thread drives it here for a few frames.
    private static volatile boolean releasePending;
    private static volatile int drainFrames;
    private static String releasedFrom;

    /** UI frame end, main thread (where Viewpoint resets its own caches): a parked copy lets go of its caches. */
    public static void releaseParked() {
        if (!releasePending || ready || broken || second == null || inside()) return;
        releasePending = false;
        releasedFrom = poolReport();
        call("viewpoint.FP", "resetCaches", NO_ARGS);
        call("viewpoint.far.FarWorld", "clear", NO_ARGS);
        int[] d = depth.get();
        d[0]++;
        try {
            // CPU caches (Caches.balance's): all of them, oldest first, as far as they go.
            java.lang.reflect.Field f = Class.forName("viewpoint.platform.Caches", true, second).getDeclaredField("caches");
            f.setAccessible(true);
            Method evict = Class.forName("viewpoint.platform.Caches$Cache", true, second).getMethod("evictBefore", long.class);
            for (Object cache : new java.util.ArrayList<>((java.util.List<?>) f.get(null))) evict.invoke(cache, Long.MAX_VALUE);
        } catch (Throwable t) {
            log("could not empty player 2's CPU caches: " + t);
        } finally {
            d[0]--;
        }
        drainFrames = 8;
    }

    /** After each frame is presented, render thread: free what the parked copy retired once the GPU is done with it. */
    public static void frameSwapped() {
        if (!inside()) reticleDrawing = -1; // the reticles are done for this frame (reticleNow2)
        if (drainFrames <= 0 || inside()) return;
        if (ready) { drainFrames = 0; return; } // she is back: her own frames drive it again
        call("viewpoint.render.Retirement", "drawn", new Object[] { Long.MAX_VALUE });
        call("viewpoint.render.Retirement", "collect", NO_ARGS);
        if (--drainFrames == 0) log("player 2's view let go of its caches; memory MiB used/cap before:" + releasedFrom + " after:" + poolReport());
    }

    /** For MemLog: whether player 2's copy is loaded, running or parked. */
    static String state() {
        if (broken) return "failed";
        if (second == null) return "not loaded";
        if (ready) return "in";
        return drainFrames > 0 ? "parked, releasing" : "parked";
    }

    /** For MemLog: player 2's copy's pools, or nothing before it is loaded. */
    static String secondPools() {
        return second == null || broken || inside() ? "" : " | player 2:" + poolReport();
    }

    private static String poolReport() {
        Object r = call("viewpoint.platform.Pool", "report", NO_ARGS);
        if (!(r instanceof String)) return " ?";
        String s = (String) r;
        int at = s.indexOf(':');
        return at < 0 ? s : s.substring(at + 1);
    }

    static void log(String s) { System.out.println("[ViewpointSplit] " + s); }

    private static void report() {
        long now = System.nanoTime();
        if (now - lastReport < 30_000_000_000L) return;
        lastReport = now;
        log("routed " + routed + " / forwarded " + forwarded + " calls to player 2's view in the last 30s");
        IsoPlayer p = p2();
        log("player 2's sound listener: ticks " + listenerTicks + ", placed " + listenerSets
                + (lastSlot < 0 ? "" : " (slot " + lastSlot + " at " + lastX + "," + lastY + "," + lastZ + ")")
                + (p == null ? "" : ", player 2 at " + p.getX() + "," + p.getY() + "," + p.getZ()));
        routed = forwarded = listenerTicks = listenerSets = 0;
    }

    // ---- replacements used by SecondLoader's rewrites (the second copy only) ----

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
        IsoPlayer p = p2();
        return p != null ? p : IsoPlayer.getInstance();
    }

    /** SplitScreen.count for the second copy: it always plays "alone". */
    public static int one(Object[] players) {
        for (Object p : players) if (p != null) return 1;
        return 0;
    }

    public static boolean[] noButtons() { return noButtons; }
}
