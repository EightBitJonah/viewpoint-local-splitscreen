# Viewpoint Local Splitscreen Add-on

Local splitscreen for [Viewpoint](https://steamcommunity.com/sharedfiles/filedetails/?id=3809306528) in Project
Zomboid. Player 2 gets their own first-person view on their half of the screen.

[Steam Workshop page](https://steamcommunity.com/sharedfiles/filedetails/?id=3818586767)

## Requirements

- Project Zomboid Build 42.21
- [ZombieBuddy](https://steamcommunity.com/sharedfiles/filedetails/?id=3619862853) 2.3.0+
- [Viewpoint](https://steamcommunity.com/sharedfiles/filedetails/?id=3809306528)
- A controller for player 2 (player 1 can use keyboard and mouse)

## Install

Subscribe on the Workshop, or copy this folder into `~/Zomboid/Workshop/`. Enable ZombieBuddy, Viewpoint and this
mod, with this mod last in the list. In game, player 2 presses A and picks Add new player, then each player picks
the eye from the Back wheel.

Using [Blood FX for Viewpoint](https://steamcommunity.com/sharedfiles/filedetails/?id=3811472160)? Also enable
Blood FX Patch (Optional), in the same item, so player 2 sees the blood too.

## How it works

Viewpoint assumes one local player. The add-on loads a second copy of Viewpoint's classes for player 2
(`SecondLoader`) and uses ZombieBuddy patches on Viewpoint's hooks to send each call to the right copy (`Router`).

## Building

Needs JDK 25+ and the game, ZombieBuddy and Viewpoint installed through Steam.

```sh
tools/build.sh       # rebuild the main jar
tools/selfcheck.sh   # check the patches still fit the installed Viewpoint
```

The optional patches have their own `tools/build_*.sh`, run after `build.sh`. After a Viewpoint update, refresh
`tools/hook_sigs.txt` and run both scripts.

## Credits

Viewpoint by its author, ZombieBuddy by zed_0xff. Neither is included here.

## License

MIT, see [LICENSE](LICENSE). Covers this add-on only, not Viewpoint or ZombieBuddy.
