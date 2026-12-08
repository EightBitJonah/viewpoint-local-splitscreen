package jp.viewpointsplit;

import jp.viewpointsplit.core.Split;

import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import zombie.characters.IsoGameCharacter;
import zombie.characters.IsoPlayer;
import zombie.core.skinnedmodel.advancedanimation.AdvancedAnimator;
import zombie.core.skinnedmodel.animation.AnimationClip;
import zombie.core.skinnedmodel.animation.AnimationMultiTrack;
import zombie.core.skinnedmodel.animation.AnimationPlayer;
import zombie.core.skinnedmodel.animation.AnimationTrack;
import zombie.core.skinnedmodel.animation.LiveAnimationTrackEntries;
import zombie.core.skinnedmodel.animation.LiveAnimationTrackEntry;

// Patch_ClipLog: before Viewpoint's SkeletonGather.tracks reads a character's tracks, look for
// a track it would choke on: one with no clip. Viewpoint reads AnimationPlayer.liveAnimationTrackEntries, not the multi-track,
// so both lists are checked; the first version only checked the multi-track and stayed silent while the game still dropped to
// the menu (2026-11-04), which points at a stale live entry (a track released or reset after the entries were built).
// Each finding is logged once per copy, character kind and track name, at most LIMIT findings a session. A stale live
// entry is then repaired (repaired()): stock B42.21 leaves them stale when a character's last track finishes, and Viewpoint
// 0.1.7-rc2 throws on them, which ends the game's update and drops both players to the menu.
public final class ClipLog {
    private static final int LIMIT = 40;
    private static final Set<String> seen = new HashSet<>();
    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static Field liveField;
    private static boolean failed;
    private static boolean announced;

    private ClipLog() {}

    public static void check(AnimationPlayer player) {
        if (failed || player == null) return;
        try {
            if (!announced) {
                announced = true;
                Split.log("clip log: watching the tracks Viewpoint's skeleton code reads (live entries and multi-track)");
            }
            AnimationMultiTrack multi = player.getMultiTrack();
            List<AnimationTrack> tracks = multi == null ? null : multi.getTracks();
            LiveAnimationTrackEntries live = live(player);

            String problem = null;
            if (live != null) {
                for (int i = 0, n = live.count(); i < n && problem == null; i++) {
                    LiveAnimationTrackEntry e = live.get(i);
                    AnimationTrack t = e == null ? null : e.getTrack();
                    if (e == null) problem = "live entry " + (i + 1) + " of " + n + " is null";
                    else if (t == null) problem = "live entry " + (i + 1) + " of " + n + " has no track";
                    else if (t.getClip() == null) problem = "live entry " + (i + 1) + " of " + n + ", track '" + t.getName() + "', has no clip";
                    else if (t.isFree()) problem = "live entry " + (i + 1) + " of " + n + ", track '" + t.getName() + "', was already released to the pool";
                }
            }
            if (problem == null && tracks != null) {
                for (int i = 0, n = tracks.size(); i < n && problem == null; i++) {
                    AnimationTrack t = tracks.get(i);
                    if (t != null && t.getClip() == null) problem = "multi-track " + (i + 1) + " of " + n + ", track '" + t.getName() + "', has no clip";
                }
            }
            if (problem != null) {
                report(player, problem, live, tracks);
                // Repair: rebuild the live entries from the multi-track, the game's own updateLayerBlendWeightings. Stock
                // AnimationPlayer.updateInternal releases finished tracks and returns early when none are left, without
                // rebuilding the live entries (pzopt's AnimBatch deferred the rebuild too); Viewpoint reads them in that gap.
                if (problem.startsWith("live entry")) repaired(player, live);
            }
        } catch (Throwable e) {
            failed = true;
            Split.log("clip log: switched off after " + e);
        }
    }

    private static java.lang.reflect.Method rebuild;
    private static int repairs;

    private static void repaired(AnimationPlayer player, LiveAnimationTrackEntries live) throws ReflectiveOperationException {
        if (rebuild == null) {
            java.lang.reflect.Method m = AnimationPlayer.class.getDeclaredMethod("updateLayerBlendWeightings");
            m.setAccessible(true);
            rebuild = m;
        }
        rebuild.invoke(player);
        repairs++;
        if (repairs <= 5 || Integer.bitCount(repairs) == 1) {
            Split.log("clip log: stale live entries rebuilt from the multi-track (now " + (live == null ? "?" : live.count())
                    + " entries), repair " + repairs + " this session");
        }
    }

    private static LiveAnimationTrackEntries live(AnimationPlayer player) throws ReflectiveOperationException {
        if (liveField == null) {
            Field f = AnimationPlayer.class.getDeclaredField("liveAnimationTrackEntries");
            f.setAccessible(true);
            liveField = f;
        }
        return (LiveAnimationTrackEntries) liveField.get(player);
    }

    private static void report(AnimationPlayer player, String problem, LiveAnimationTrackEntries live, List<AnimationTrack> tracks) {
        if (seen.size() >= LIMIT) return;
        // The advice is inlined into SkeletonGather.tracks, so our caller is that class, in one copy or the other.
        Class<?> caller = WALKER.getCallerClass();
        String copy = caller.getClassLoader() instanceof jp.viewpointsplit.copy.SecondLoader ? "player 2's copy" : "player 1's copy";
        IsoGameCharacter c = player.getIsoGameCharacter();
        String who = c == null ? "no character"
                : c instanceof IsoPlayer p ? (p.isLocalPlayer() ? "local player " + p.getPlayerNum() : "IsoPlayer (not local, e.g. an NPC)")
                : c.getClass().getSimpleName();
        String key = copy + "|" + who + "|" + problem.replaceAll("entry \\d+ of \\d+", "entry");
        if (!seen.add(key)) return;

        StringBuilder sb = new StringBuilder("clip log: ").append(problem).append(" in ").append(copy).append(": ").append(who);
        if (c != null) {
            sb.append(" at ").append((int) c.getX()).append(',').append((int) c.getY()).append(',').append((int) c.getZ());
            sb.append(", state ").append(safe(c::getCurrentStateName));
            sb.append(", outfit ").append(safe(c::getOutfitName));
            sb.append(", ragdoll ").append(safe(() -> String.valueOf(c.isRagdoll())));
            AdvancedAnimator aa = c.getAdvancedAnimator();
            if (aa != null) {
                sb.append(", anim set ").append(aa.animSet == null ? "none" : aa.animSet.name);
                sb.append(", anim state ").append(safe(aa::getCurrentStateName));
            }
        }
        sb.append(", model ").append(player.getModel() == null ? "none" : player.getModel().name);
        sb.append(", frame thread ").append(Thread.currentThread().getName());
        Split.log(sb.toString());

        if (live != null) {
            StringBuilder l = new StringBuilder("clip log:   live entries (").append(live.count()).append("):");
            for (int i = 0, n = live.count(); i < n; i++) {
                LiveAnimationTrackEntry e = live.get(i);
                l.append(" [").append(i + 1).append(' ');
                if (e == null) { l.append("null]"); continue; }
                l.append("entryFree=").append(e.isFree()).append(" weight=").append(e.getBlendWeight()).append(" layer=").append(e.getLayer());
                l.append(' ').append(describe(e.getTrack(), tracks)).append(']');
            }
            Split.log(l.toString());
        }
        if (tracks != null) {
            StringBuilder m = new StringBuilder("clip log:   multi-track (").append(tracks.size()).append("):");
            for (int i = 0, n = tracks.size(); i < n; i++) m.append(" [").append(i + 1).append(' ').append(describe(tracks.get(i), null)).append(']');
            Split.log(m.toString());
        }
        if (c != null) {
            String dbg = safe(c::getAnimationDebug);
            Split.log("clip log:   game's animation debug: " + dbg.replace("\n", " | "));
        }
    }

    private static String describe(AnimationTrack t, List<AnimationTrack> tracks) {
        if (t == null) return "track=null";
        AnimationClip clip = t.getClip();
        StringBuilder s = new StringBuilder("track='").append(t.getName()).append("' clip=").append(clip == null ? "NULL" : clip.name)
                .append(" free=").append(t.isFree()).append(" playing=").append(t.isPlaying).append(" ragdoll=").append(t.isRagdoll())
                .append(" layerIdx=").append(t.getLayerIdx());
        if (tracks != null) s.append(" inMultiTrack=").append(tracks.contains(t));
        try {
            if (t.animLayer != null) s.append(" layerState=").append(t.animLayer.getCurrentStateName());
        } catch (Throwable ignored) {
        }
        return s.toString();
    }

    private interface Text { String get() throws Throwable; }

    private static String safe(Text t) {
        try {
            String s = t.get();
            return s == null ? "none" : s;
        } catch (Throwable e) {
            return "?(" + e.getClass().getSimpleName() + ")";
        }
    }
}
