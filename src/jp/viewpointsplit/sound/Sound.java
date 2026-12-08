package jp.viewpointsplit.sound;

import zombie.characters.IsoPlayer;

import jp.viewpointsplit.core.Split;

// Sound for two players on one set of speakers.
//   - Each player has a listener. Player 2's is placed by her copy of Viewpoint at her first-person head
//     (Players.listener2 routes it; listener3D below writes her slot).
//   - The mix-wide effects (inside/outside muffling, reverb, panic) exist once: mixListener and mixPanic pick whom
//     they follow.
public final class Sound {
    private Sound() {}

    // for the 30 s report: whether player 2's listener is being placed, and where
    private static long listenerTicks, listenerSets;
    private static int lastSlot = -1;
    private static float lastX, lastY, lastZ;

    public static void listenerTicked() { listenerTicks++; }

    /**
     * FMOD_Studio_Listener3D as the second copy calls it (copy.Rewrite sends her copy's calls here): Viewpoint always
     * writes listener slot 0 (player 1's). Write player 2's slot instead, numbered the way the game's SoundListener
     * does: active players before her.
     */
    public static void listener3D(int slot, float x, float y, float z, float vx, float vy, float vz,
                                  float fx, float fy, float fz, float ux, float uy, float uz) {
        int mine = 0;
        IsoPlayer[] ps = IsoPlayer.players;
        for (int i = 0; i < IsoPlayer.numPlayers && i < 1 && i < ps.length; i++) if (ps[i] != null) mine++;
        listenerSets++; lastSlot = mine; lastX = x; lastY = y; lastZ = z;
        fmod.javafmod.FMOD_Studio_Listener3D(mine, x, y, z, vx, vy, vz, fx, fy, fz, ux, uy, uz);
    }

    /** The 30 s log line (route.Calls.report). */
    public static void report(IsoPlayer p) {
        Split.log("player 2's sound listener: ticks " + listenerTicks + ", placed " + listenerSets
                + (lastSlot < 0 ? "" : " (slot " + lastSlot + " at " + lastX + "," + lastY + "," + lastZ + ")")
                + (p == null ? "" : ", player 2 at " + p.getX() + "," + p.getY() + "," + p.getZ()));
        listenerTicks = listenerSets = 0;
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
}
