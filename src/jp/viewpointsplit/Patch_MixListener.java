package jp.viewpointsplit;

import jp.viewpointsplit.sound.Sound;

import me.zed_0xff.zombie_buddy.Patch;

// The game has one sound mix for the shared speakers, and every mix-wide effect (inside/outside muffling, room
// reverb, wall distances, panic) reads FMODParameterUtils.getFirstListener(): always player 1. Sound.mixListener
// picks who the mix follows instead (see there).
@Patch(className = "zombie.audio.FMODParameterUtils", methodName = "getFirstListener")
public class Patch_MixListener {
    @Patch.OnExit
    public static void exit(@Patch.Return(readOnly = false) zombie.characters.IsoGameCharacter ret) {
        ret = Sound.mixListener(ret);
    }
}
