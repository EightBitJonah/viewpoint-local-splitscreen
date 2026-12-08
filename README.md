# Viewpoint Local Splitscreen Add-on

Local splitscreen for [Viewpoint](https://steamcommunity.com/sharedfiles/filedetails/?id=3809306528) in Project
Zomboid. Player 2 gets their own first-person view on their half of the screen.

[Steam Workshop page](https://steamcommunity.com/sharedfiles/filedetails/?id=3818586767)

## Requirements

- Project Zomboid Build 42.22
- [ZombieBuddy](https://steamcommunity.com/sharedfiles/filedetails/?id=3619862853)
- [Viewpoint](https://steamcommunity.com/sharedfiles/filedetails/?id=3809306528) 0.1.7
- A controller for player 2 (player 1 can use keyboard and mouse)

## Install

Subscribe on the Workshop, or copy this folder into `~/Zomboid/Workshop/`. Enable ZombieBuddy, Viewpoint and this
mod, with this mod last in the list. In game, player 2 presses A and picks Add new player, then each player picks
the eye from the Back wheel.

## How it works

Viewpoint assumes one local player. The add-on loads a second copy of Viewpoint's classes for player 2
(`copy/SecondLoader`) and uses ZombieBuddy patches on Viewpoint's hooks (`H_*.java` generated, `Patch_*.java` by hand)
to send each call to the right copy (`core/Players`, `route/Calls`). Model packs are shared between the two copies
instead of loaded twice (`copy/`).

## Building

Needs JDK 25+ and the game, ZombieBuddy and Viewpoint installed through Steam.

```sh
tools/build.sh       # rebuild the main jar
tools/selfcheck.sh   # check the patches still fit the installed Viewpoint
tools/test.sh        # offline tests
```

After a Viewpoint update, refresh `tools/hook_sigs.txt` and run all three.

## Credits

Viewpoint by its author, ZombieBuddy by zed_0xff. Neither is included here.

## License

MIT, see [LICENSE](LICENSE). Covers this add-on only, not Viewpoint or ZombieBuddy.
