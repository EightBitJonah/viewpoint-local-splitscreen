package jp.viewpointsplit;

import jp.viewpointsplit.view.MixedViews;

import me.zed_0xff.zombie_buddy.Patch;

// Zombies' bodies stay visible in the isometric player's view while the other player is in first/third person
// (view/MixedViews has the bug and the reasons). Patched in both copies: either one may be the first-person one.
@Patch(className = "viewpoint.models.CharacterLooks", methodName = "mark")
public class Patch_LooksMark {
    @Patch.OnEnter(skipOn = true)
    public static boolean enter(@Patch.Argument(0) zombie.characters.IsoGameCharacter character, @Patch.Argument(1) boolean due) {
        return MixedViews.marking(character, due);
    }
}
