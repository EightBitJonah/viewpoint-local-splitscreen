package jp.viewpointsplit;

import jp.viewpointsplit.sound.Sound;

import me.zed_0xff.zombie_buddy.Patch;

// Panic muffles the whole mix. With two players it only goes as far as the calmer of the two is panicking, so one
// player's panic does not muffle the other's game (Sound.mixPanic).
@Patch(className = "zombie.audio.parameters.ParameterMoodlePanic", methodName = "calculateCurrentValue")
public class Patch_MixPanic {
    @Patch.OnExit
    public static void exit(@Patch.This Object self, @Patch.Return(readOnly = false) float ret) {
        ret = Sound.mixPanic(self, ret);
    }
}
