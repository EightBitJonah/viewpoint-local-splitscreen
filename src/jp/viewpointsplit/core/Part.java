package jp.viewpointsplit.core;

// The parts of split-screen that can fail on their own. Each has a fallback that leaves the game playable, so a
// failure switches off that part only, for the rest of the session, with one log line:
//     [ViewpointSplit] <part> off: <reason> (<what the player gets instead>)
//
// WHY (rebuild, 2026-11): before this there was one switch, "broken", for all of player 2's copy of Viewpoint. A
// routed call that threw was logged once and then went on throwing on every call, and anything worse cost her the
// whole first-person view. Now every routed call belongs to a part (route.HookParts, generated from
// tools/gen_patches.py), and:
//   - a call site that keeps failing is switched off by itself (route.Calls), so it stops throwing every frame;
//   - when that site belongs to a part other than VIEW, the part goes off and its fallback takes over;
//   - VIEW is the copy itself. It goes off only when the copy cannot start, or when Viewpoint switched its own copy
//     off after a drawing error (Split.secondFailed). A failing VIEW site never takes the view down by itself.
// The predicates in core.Players check their part first, which is how "off" reaches the generated patches: with AIM
// off, Players.shooter2 answers false, so the game's call stays with player 1's copy of Viewpoint, which treats
// player 2 as "not my player": the game's own behaviour.
public enum Part {
    VIEW("view", "player 2 gets the game's own view and sound until restart"),
    SOUND("sound", "player 2's listener and nearby sounds are placed by the game"),
    AIM("aim", "player 2 aims and shoots with the game's own reticle"),
    PANEL("panel", "player 2 uses the game's own interaction menus"),
    BARS("bars", "action progress bars stay where Viewpoint puts them"),
    SETTINGS("settings", "player 2's view keeps the settings it has now"),
    PACKS("packs", "player 2's view loads its own copy of the model packs"),
    ADDONS("addons", "add-ons made for Viewpoint's API show in player 1's view only"),
    TICK("fixed tick", "split-screen runs without Viewpoint's fixed tick: the game steps once a frame, as in 1.3.0");

    public final String label;
    private final String fallback;
    private volatile boolean on = true;
    private volatile String why;

    Part(String label, String fallback) {
        this.label = label;
        this.fallback = fallback;
    }

    public boolean on() { return on; }

    /** Why it is off, or null while it is on. */
    public String why() { return why; }

    /** Switch this part off for the session. Safe from any thread; only the first call logs. */
    public void off(String reason) {
        synchronized (this) {
            if (!on) return;
            why = reason;
            on = false;
        }
        Split.log(label + " off: " + reason + " (" + fallback + ")");
    }

    /** For the memory log line: the parts that are off, or "" when all are on. */
    public static String offList() {
        StringBuilder sb = new StringBuilder();
        for (Part p : values()) if (!p.on) sb.append(sb.length() == 0 ? "" : ",").append(p.label);
        return sb.toString();
    }
}
