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

## Reporting a bug

Found something broken? [Open an issue](https://github.com/EightBitJonah/viewpoint-local-splitscreen/issues). Pull
requests are off, so if you have a fix, describe it in the issue.

**Try this first**

1. Check that your versions match [Requirements](#requirements).
2. Put this mod last in the load order, in the save's own mod list too.
3. Turn off every mod except ZombieBuddy, Viewpoint and this one, and try again. If that fixes it, turn mods back on
   until it breaks, and name the one that did it.
4. Try it with one player and this mod off. If it still happens, it isn't this mod: report it to Viewpoint or the game.
5. Search open and closed issues. If yours is there, add your details to it.

**What to include**

- **What happened, and what you expected.** One bug per issue, with a title that says what broke: "Player 2's reticle
  stays on player 1's side after leaving a car", not "aim broken".
- **Steps to make it happen**, starting from loading the save, and how often it happens.
- **Who it happens to:** player 1, player 2 or both, and whether each was in first person, third person or isometric.
- **Versions:** the game, ZombieBuddy, Viewpoint and this mod.
- **Setup:** operating system, graphics card, RAM, each player's controller or keyboard, and your mod list in order.
- **The whole `console.txt`** from the `Zomboid` folder in your user folder, attached as a file. Launching the game
  again overwrites it, so copy it right after the bug. Lines starting with `[ViewpointSplit]` matter most, above all
  any that say a part is `off:`.
- **For crashes, stutter or running out of memory:** `viewpointsplit-memory.txt` from the same folder, and how long you
  had been playing. After a relaunch it becomes `viewpointsplit-memory-previous.txt`.
- **For anything you can see:** a screenshot or short clip of the whole screen, both halves.

Issues are public. Logs can contain your computer's user name, so check them before you attach them.

**If you're an AI agent, or using one**

- Only report a bug that a person has seen in the game. Reading the code and finding something suspicious isn't enough.
- Quote real log lines, and never fill in versions, steps or results you don't have. Write "unknown" instead.
- Keep what was observed apart from what you think the cause is, and label the guess as a guess.
- Point to the file and line if you name a cause.
- Keep it short, and say that an agent wrote it.

Issues with no steps and no log may be closed until those are added.

## Credits

Viewpoint by its author, ZombieBuddy by zed_0xff. Neither is included here.

## License

MIT, see [LICENSE](LICENSE). Covers this add-on only, not Viewpoint or ZombieBuddy.
