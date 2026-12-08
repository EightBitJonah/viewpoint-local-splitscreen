#!/usr/bin/env python3
"""Generate the ZombieBuddy patches that connect Viewpoint's hooks to player 2's second copy.

hook_sigs.txt comes from tools/GenSigs.java (every public static method of every viewpoint.*Hooks class).
After a Viewpoint update: REGEN=1 VP_JAR=<jar> tools/check.sh, then python3 tools/gen_patches.py
"""
import os, re

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, '..', 'src', 'jp', 'viewpointsplit')

# How each hook treats player 2:
#   FWD           run in both copies (world/lifecycle events)
#   FWD:cls.meth  run only that internal method in the second copy (several joined with +)
#   OR            both copies run; "skip vanilla" if either says so
#   R:<ctx>       player-2 calls go only to the second copy, player-1 calls only to the stock one
#   RX:<ctx>      both copies run; for player-2 calls the second copy's result replaces the stock one's
#                 (for hooks whose stock result is already vanilla for player 2, so it is the safe fallback)
# For R:index<n> / RX:index<n> the player-index argument is swapped (1 <-> 0) on the way in: the second copy
# sees player 2 as player 0 (copy.Swaps.players2), and Viewpoint gates on "playerIndex == 0".
# modelSlotUpdating, simulationLevel and skipDrawGeneric are hand-written (Patch_ModelRate, Patch_SimLevel,
# Patch_DrawCapture): they merge both copies.
# Hooks not listed stay with the stock copy (game-wide settings, keyboard/mouse, UI, sound).
RULES = {
    'skipIsoCellRender': 'R:render', 'skipIsoCursor': 'R:render', 'skipWeatherFx': 'R:render',
    'skipAnimalCull': 'OR',
    'levelInvalidated': 'FWD', 'allLevelsInvalidated': 'FWD', 'windowToggled': 'FWD', 'windowSmashed': 'FWD',
    'windowGlassChanged': 'FWD', 'windowSynced': 'FWD', 'thunder': 'FWD', 'gameLoaded': 'FWD',
    'lightingUpdateStarted': 'FWD', 'lightingUpdateEnded': 'FWD',
    # 0.1.7: modelSlotUpdated also runs SkeletonPort.updated, a stub in her copy (SecondLoader.STUBS)
    'modelSlotUpdated': 'FWD',
    # rc4: zombieCull(boolean) replaced zombieCullStarted/zombieCullEnded; each copy keeps its own cull state (ModelCull)
    'zombieCull': 'FWD', 'skeletonPosed': 'FWD',
    'frameSwapped': 'FWD', 'gameRenderStarted': 'FWD', 'gameRenderEnded': 'FWD',
    # Not PadGlyphs.update/PadBinds.refresh/Graphics.changed: the stock copy runs those only while its settings window
    # is open or a setting changed (SettingsWindow.update), and every frame they built garbage (shader defines, bind
    # maps). Player 2's copy gets them from settings.Settings.sync when player 1's settings reach it.
    'uiFrameEnding': 'FWD:viewpoint.platform.Graphics.update+viewpoint.assets.Warmup.update+viewpoint.interact.LootPanel.draw', 'frameSwapping': 'FWD:viewpoint.render.Latency.presenting',
    'contextPick': 'R:ambient', 'pickDoor': 'R:ambient', 'pickWindow': 'R:ambient', 'pickWindowFrame': 'R:ambient',
    'pickThumpable': 'R:ambient', 'pickHoppable': 'R:ambient', 'pickCorpse': 'R:ambient', 'pickTree': 'R:ambient',
    'pickVehicle': 'R:ambient', 'zombieScreenX': 'R:index1', 'zombieScreenY': 'R:index0',
    'skipZoomScroll': 'R:index0', 'skipTargetZoom': 'R:index0',
    'couldSeeHeadSquare': 'R:player1',
    'inputMoveVector': 'R:player0', 'movementStarting': 'R:player0', 'movementDone': 'R:player0',
    'rootMotion': 'R:player0', 'lineOfSightStarting': 'R:player0', 'lookAngle': 'R:player0',
    'visionCone': 'R:player0', 'running': 'R:player0', 'sprinting': 'R:player0', 'strafing': 'R:player0',
    'padButtonDown': 'R:pad1',
    'soundListener': 'R:listener', 'soundEmitter': 'R:emitter',
    # CombatHooks
    'skipIsoReticle': 'R:reticle', 'isoReticleDone': 'R:reticleNow',
    'reticleX': 'R:index0', 'reticleY': 'R:index0',
    # shotEnded() carries nothing: it goes with the shooter its shotStarting named (same thread, same game method)
    'shotStarting': 'R:shooter0', 'shotEnded': 'R:shot',
    'missedShot': 'RX:fighter0', 'reticleArm': 'RX:reticleNow',
    # The four BallisticsController hooks go by the controller's own character. Until the rebuild they went by the
    # game's current player, which is player 2 for the whole world update: player 1's shots were answered by her copy
    # ("not my shot": the game's own targeting) and never by player 1's.
    'cameraTarget': 'R:controller0', 'barrelTarget': 'R:controller0', 'pelletCount': 'R:controller0', 'targetedPart': 'R:controller0',
    'aimAxisApplied': 'R:input0', 'precisionAimDown': 'R:input0',
    'aimedFromReticle': 'R:fighter0', 'shotGather': 'R:fighter0',
    'shotCandidates': 'R:fighter0', 'hitListMade': 'R:fighter0', 'animationTime': 'R:fighter0', 'zombieHit': 'R:fighter2',
    'muzzleFlash': 'FWD', 'explosion': 'FWD',
    # rc4: a bullet tracer's light (Tracers.made); each copy lights its own view, like muzzleFlash
    'tracerMade': 'FWD',
    # AssetHooks
    'modelShaderMade': 'FWD', 'loadedSound': 'FWD',
    # new in 0.1.7: CombatManager.calculateHitInfoList, per shooter like hitListMade
    'skipHitList': 'R:fighter0',
    # new in 0.1.7: FrameAhead is the loading screen (player 1's copy only); ViewSwitch.worldEnding finishes a
    # pending view switch, which her copy has its own of
    # new in 0.1.7: each copy records its own frame (FrameBetween.taken). cursorRendering (each copy's OverWorldDrawer)
    # is HAND since 2026-11-17: Patch_CursorRendering + view/CursorPass give each cursor pass to its own player's copy
    # inside that player's part of the screen (player 1's dot sat on the divider while it was FWD).
    # renderStateTaken is HAND since 2026-11-17 (Patch_RenderStateTaken): only a new state reaches her copy (tick/SplitTick).
    'worldFrameEnding': 'FWD:viewpoint.ViewSwitch.worldEnding',
    # FixHooks, new in 0.1.7: an object hidden or shown (the furniture tool) marks its square changed in each copy's
    # own chunk cache (ChunkCache.squareChanged)
    'objectShown': 'FWD',
}

# A condition under which a routed hook's exit does nothing, for hooks whose own body returns early in player 1's copy.
# 0.1.7 final: uiFrameEnding returns at once during a UI-only pass (UiBetween.passing: the game's windows redrawn
# between two game steps). Her copy's part of that hook (the FWD: list above) must skip those passes as well, or her
# interaction panel and warm-up would run on frames where player 1's do not.
UNLESS = {'uiFrameEnding': 'Panel.uiPass()'}

# Statements a routed hook runs after its exit's routing.
AFTER = {'isoReticleDone': 'Players.reticleDone();'}

# Hooks with a hand-written patch instead of a RULES entry.
# Their merges are in route.Merges (and view.Hud for the progress bar).
HAND = {'modelSlotUpdating', 'simulationLevel', 'skipDrawGeneric', 'progressBarPlaced', 'cursorRendering', 'renderStateTaken'}

# Hooks that stay with the stock copy on purpose (game-wide settings, keyboard/mouse, UI, sound loading, files).
# Every hook in hook_sigs.txt is in RULES, HAND or STAY: tools/GenSigs.java fails on one that is in none of them,
# so a hook that a new Viewpoint adds gets a decision instead of silently staying with player 1.
STAY = {
    'cameraZoom', 'deferLootRoll', 'framerateUncapped', 'keyDown', 'lockFps', 'mouseUpdated', 'optionsLoaded',
    'optionsLoading', 'optionsSaved', 'optionsSaving', 'padPan', 'playStarted', 'playStarting', 'relativeFile',
    'rightHeld', 'skipLightCheck', 'skipLoadSound', 'skipModelShader', 'skipMouseCursorUpdate', 'skipProgressBar',
    'skipRelativeFile', 'skipSwitchPower', 'switchPower', 'uiRenderDone', 'uiRenderStarting', 'uiUpdateDone',
    'uiUpdateStarting', 'viewDistMax', 'viewDistance',
    # new in 0.1.7: the loading screen (FrameAhead), which runs before player 2 joins
    'loadingFrame', 'loadingDone', 'loadingSentDone', 'holdLoading', 'loadingAction', 'loadingPrompt',
    # gone in 0.1.7-rc2, kept while 0.1.6.1 is still checked (skipStatsGet/statsGet moved to FixHooks, still stay)
    'offscreenRendered', 'skipStatsGet', 'statsGet',
    # FixHooks (new in 0.1.7): game-wide fixes and timing that change or measure shared game state, so they run once,
    # in player 1's copy. objectsAnimated is the batched skeleton step (SkeletonPort.animated), which only player 1's
    # copy feeds (her SkeletonPort.updating/updated are stubs, SecondLoader.STUBS). objectShown is routed (RULES): each copy keeps its own chunk cache.
    'objectsUpdating', 'objectsUpdated', 'objectsAnimating', 'objectsAnimated', 'separating', 'separated',
    'skipFishNoise', 'skipFreeSquare', 'freeSquare', 'skipHeadReach', 'skipBlockedTo', 'blockedTo',
    'renderEffectSetting', 'renderEffectRemoving', 'quietCallDone', 'phaseEntered', 'phaseLeft', 'frameStepped',
    'cellUpdating', 'cellChunksTaken', 'skipChunkPoll', 'chunkPolled', 'skipCullSort', 'luaEventTriggering',
    'luaEventTriggered', 'luaHandlerCalling', 'luaHandlerCalled', 'skipTableGet', 'tableGet', 'skipEcsClass',
    'ecsClass', 'skipBoneReparented', 'boneReparented', 'skipMinimumLevel', 'minimumLevel',
    # rc4: the zombie cull sort (replaces skipCullSort) runs once on shared game state; the game's FPS figure; look
    # textures (ReplacedComposites) hand textures back to the game's shared pool, and only player 1's copy sets its render thread
    'skipCullCompare', 'cullCompared', 'averageFps',
    'lookTexturesMaking', 'lookTexturesMade', 'compositeCalculating', 'compositeCalculated',
    # 0.1.7 final: GenSigs now reads every viewpoint.*Hooks class, so these have a written decision too. All of them
    # stayed with player 1's copy before (no patch of ours), and still do:
    # TickHooks: the fixed tick, the UI-only frames between the game's steps (UiBetween) and input polling run the one
    # game loop; the bone/model reads feed SkeletonPort, which only player 1's copy runs (SecondLoader.STUBS)
    'mainStep', 'uiFrameStarting', 'uiFrameEnded', 'skipStatePush', 'updating', 'updated', 'keysPolled', 'mousePolled',
    'padsPolled', 'boneRead', 'boneCopied', 'boneWalked', 'modelRead', 'skinRead', 'propRead', 'unmodelledUpdating',
    'unmodelledUpdated', 'deviceKey',
    # InventoryHooks: they carry no player. Player 2's inventory screen is the Lua copy (ViewpointSplit_Inventory.lua),
    # which handles its own keys. Known limit: hideClock and hideMoodles follow player 1's screen only, so player 1's
    # open inventory also hides player 2's moodles, and hers does not hide her own.
    'overInventory', 'hideClock', 'hideMoodles',
    # CursorHooks: the one mouse cursor. FishingHooks: fishing effects are fed once, to player 1's copy.
    'skipCursorTexture', 'waterSplash', 'fishUpdateStarted', 'fishUpdateEnded', 'chunkOnScreen',
    # AddonHooks: the managed add-on system runs once, in player 1's copy (her AddonHooks.startSystem is a stub)
    'modsLoading', 'uiBeforeElements', 'luaInit', 'frame', 'hookEnter', 'hookDispatch', 'hookArguments', 'hookChanged',
    'hookSkips', 'hookExit',
}

# Whose call it is: one predicate of core.Players per kind of argument (read that class's header first).
# RULE (lesson L2): take the player from the call's own argument. 'ambient' (the game's current player) is only for
# hooks that carry nothing, and is listed with its reasons at Players.ambient2.
CTX = {
    'render': 'Players.render2()', 'ambient': 'Players.ambient2()',
    'player0': 'Players.player2(a0)', 'player1': 'Players.player2(a1)',
    'fighter0': 'Players.fighter2(a0)', 'fighter2': 'Players.fighter2(a2)',
    'shooter0': 'Players.shooter2(a0)', 'shot': 'Players.shot2()', 'controller0': 'Players.controller2(a0)',
    'pad1': 'Players.pad2(a1)', 'index0': 'Players.index2(a0)', 'index1': 'Players.index2(a1)',
    'listener': 'Players.listener2(a0)', 'emitter': 'Players.emitter2(a0)',
    'reticle': 'Players.reticle2(a0)', 'reticleNow': 'Players.reticleNow2()',
    'input0': 'Players.input2(a0)',
}

# Lesson L15 (2026-11-17): predicates that name the player by an argument also take the patch's own hook class, so a
# call the game makes back out of her copy, for her player, still reaches her copy instead of player 1's (see the L15
# block in core/Players.java: player 1's backpedal broke this way). {cls} is the hook's class; as a class literal in
# inlined advice it resolves in whichever copy the advice sits in. shooter/shot/reticle/listener/emitter/render/ambient
# keep the plain predicates: their state is per thread or per render pass, not per argument.
CTX_AT = {
    'player0': 'Players.player2At(a0, {cls}.class)', 'player1': 'Players.player2At(a1, {cls}.class)',
    'fighter0': 'Players.fighter2At(a0, {cls}.class)', 'fighter2': 'Players.fighter2At(a2, {cls}.class)',
    'controller0': 'Players.controller2At(a0, {cls}.class)',
    'pad1': 'Players.pad2At(a1, {cls}.class)', 'index0': 'Players.index2At(a0, {cls}.class)',
    'index1': 'Players.index2At(a1, {cls}.class)', 'input0': 'Players.input2At(a0, {cls}.class)',
}

# The part (core.Part) a hook or a forwarded method belongs to when it is not VIEW. A part that is off stops its
# hooks from reaching player 2's copy (the predicates above check it, FWD rules get a guard), and a call site that
# keeps failing switches its part off (route.Calls). Generated into route/HookParts.java, keyed "class.method".
PARTS = {
    'SOUND': ['soundListener', 'soundEmitter'],
    'AIM': ['skipIsoReticle', 'isoReticleDone', 'reticleX', 'reticleY', 'shotEnded', 'missedShot', 'reticleArm',
            'cameraTarget', 'barrelTarget', 'pelletCount', 'targetedPart', 'aimAxisApplied', 'precisionAimDown',
            'aimedFromReticle', 'shotStarting', 'shotGather', 'shotCandidates', 'hitListMade', 'animationTime',
            'zombieHit', 'skipHitList'],
    'PANEL': ['contextPick', 'pickDoor', 'pickWindow', 'pickWindowFrame', 'pickThumpable', 'pickHoppable',
              'pickCorpse', 'pickTree', 'pickVehicle'],
    'BARS': ['progressBarPlaced'],
}
# Methods called in her copy by name (partial FWD targets and hand-written calls) that belong to a part.
PART_TARGETS = {
    'viewpoint.interact.LootPanel.draw': 'PANEL', 'viewpoint.interact.LootPad.press': 'PANEL',
    'viewpoint.PadsLua.menuPress': 'PANEL', 'viewpoint.game.ProgressBar.placed': 'BARS',
    'viewpoint.platform.LiveSettings.value': 'SETTINGS', 'viewpoint.platform.LiveSettings.put': 'SETTINGS',
}
PART_OF = {h: p for p, hs in PARTS.items() for h in hs}
# Classes the generated code names, and their packages under jp.viewpointsplit (the patches themselves stay in the
# root package, which is the package ZombieBuddy scans: mod.info javaPkgName).
CLASSES = {'Players': 'core', 'Part': 'core', 'Calls': 'route', 'Swaps': 'copy', 'Panel': 'view'}
PRIM = {'Z': 'boolean', 'I': 'int', 'J': 'long', 'F': 'float', 'D': 'double', 'V': 'void', 'B': 'byte', 'S': 'short', 'C': 'char'}
DEFAULT = {'boolean': 'false', 'int': '0', 'long': '0L', 'float': '0f', 'double': '0d'}


def parse(desc):
    def one(s, i):
        dims = 0
        while s[i] == '[': dims += 1; i += 1
        if s[i] == 'L':
            j = s.index(';', i); t = s[i + 1:j].replace('/', '.').replace('$', '.'); i = j + 1
        else:
            t = PRIM[s[i]]; i += 1
        return t + '[]' * dims, i
    args, i = [], 1
    while desc[i] != ')':
        t, i = one(desc, i); args.append(t)
    ret, _ = one(desc, i + 1)
    return args, ret


def gen(cls, name, desc, rule):
    args, ret = parse(desc)
    short = cls.split('.')[-1]
    cname = f'H_{short}_{name}'
    params = ', '.join(f'@Patch.Argument({i}) {t} a{i}' for i, t in enumerate(args))
    names = ''.join(f', a{i}' for i in range(len(args)))
    retp = f'@Patch.Return(readOnly = false) {ret} ret' if ret != 'void' else ''
    allp = ', '.join(p for p in (params, retp) if p)
    body_enter = None
    if rule.startswith('FWD'):
        targets = [t.rsplit('.', 1) for t in rule[4:].split('+')] if ':' in rule else [(cls, name)]
        call_args = names if ':' not in rule else ''
        def guard(tcls, tname):  # a forwarded method of another part runs only while that part is on
            part = PART_TARGETS.get(f'{tcls}.{tname}') or PART_OF.get(tname if tcls == cls else '')
            return f'if (Part.{part}.on()) ' if part else ''
        body_exit = '\n        '.join(f'{guard(tcls, tname)}Calls.fwd("{tcls}", "{tname}"{call_args});' for tcls, tname in targets)
    elif rule == 'OR':
        body_exit = f'ret = Calls.orZ(ret, "{cls}", "{name}"{names});'
    else:
        kind, key = rule.split(':')
        ctx = CTX_AT[key].format(cls=cls) if key in CTX_AT else CTX[key]
        if name in PART_OF: ctx = f'Part.{PART_OF[name]}.on() && {ctx}'  # also checked inside most predicates; cheap
        if key.startswith('index'):
            i = int(key[5:])
            names = ''.join(f', Swaps.swapIndex(a{j})' if j == i else f', a{j}' for j in range(len(args)))
        body_enter = f'return {ctx};' if kind == 'R' else None
        if ret == 'void':
            body_exit = f'if ({ctx}) Calls.route(null, "{cls}", "{name}"{names});'
        else:
            # player-2 calls skip the stock copy; the original value passes through if the second copy fails
            # (RX: the stock copy ran, so its own result is the fallback)
            fb = 'ret' if kind == 'RX' else next((f'a{i}' for i in reversed(range(len(args))) if args[i] == ret), DEFAULT.get(ret, 'null'))
            if ret == 'boolean': call = f'Calls.routeZ({fb}, "{cls}", "{name}"{names})'
            elif ret == 'int': call = f'Calls.routeI({fb}, "{cls}", "{name}"{names})'
            elif ret == 'float': call = f'Calls.routeF({fb}, "{cls}", "{name}"{names})'
            else: call = f'({ret}) Calls.route({fb}, "{cls}", "{name}"{names})'
            body_exit = f'if ({ctx}) ret = {call};'
    if name in UNLESS: body_exit = f'if ({UNLESS[name]}) return;\n        ' + body_exit
    if name in AFTER: body_exit += '\n        ' + AFTER[name]
    enter = ''
    if body_enter:
        enter = (f'    @Patch.OnEnter(skipOn = true)\n'
                 f'    public static boolean enter({params}) {{\n        {body_enter}\n    }}\n\n')
    code = enter + body_exit
    imports = ''.join(f'import jp.viewpointsplit.{pkg}.{c};\n' for c, pkg in sorted(CLASSES.items()) if re.search(rf'\b{c}\.', code))
    src = (f'// Generated by tools/gen_patches.py ({rule}). Do not edit by hand.\n'
           f'package jp.viewpointsplit;\n\n{imports}import me.zed_0xff.zombie_buddy.Patch;\n\n'
           f'@Patch(className = "{cls}", methodName = "{name}")\n'
           f'public class {cname} {{\n{enter}'
           f'    @Patch.OnExit\n    public static void exit({allp}) {{\n        {body_exit}\n    }}\n}}\n')
    with open(os.path.join(OUT, cname + '.java'), 'w') as f:
        f.write(src)
    return cname


def main():
    for f in os.listdir(OUT):
        if f.startswith('H_') and f.endswith('.java'): os.remove(os.path.join(OUT, f))
    made, seen = [], set()
    for line in open(os.path.join(HERE, 'hook_sigs.txt')):
        cls, name, desc = line.split()
        seen.add(name)
        # Lesson L2, enforced: a hook that carries who it is for must be routed by that, never by the game's current
        # player (see core/Players.java). The object picks carry only an object or coordinates, so they pass.
        rule = RULES.get(name, '')
        carries = [t for t in ('Lzombie/characters/', 'BallisticsController', 'IsoReticle', 'CharacterInputComponent') if t in desc.split(')')[0]]
        assert not (rule.endswith(':ambient') and carries), \
            f'{name}{desc} is routed by the current player (ambient) but carries {carries}: route it by that argument'
        if name in RULES: made.append(gen(cls, name, desc, RULES[name]))
    missing = sorted(set(RULES) - seen)
    assert not missing, f'rules for hooks Viewpoint no longer has: {missing}'
    unknown = sorted(set(PART_OF) - set(RULES) - HAND)
    assert not unknown, f'PARTS names hooks that are not routed: {unknown}'
    hook_cls = {}
    for line in open(os.path.join(HERE, 'hook_sigs.txt')):
        cls, name, _ = line.split()
        hook_cls[name] = cls
    entries = sorted([(f'{hook_cls[h]}.{h}', p) for h, p in PART_OF.items()] + list(PART_TARGETS.items()))
    rows = ''.join(f'        PARTS.put("{k}", Part.{v});\n' for k, v in entries)
    with open(os.path.join(OUT, 'route', 'HookParts.java'), 'w') as f:
        f.write('// Generated by tools/gen_patches.py (PARTS, PART_TARGETS). Do not edit by hand.\n'
                'package jp.viewpointsplit.route;\n\nimport jp.viewpointsplit.core.Part;\n\n'
                '// Which part (core.Part) a method of player 2\'s copy belongs to, by "class.method". Anything not listed is\n'
                '// VIEW. Read only after a failure (route.Calls.failed), never on the hot path.\n'
                'public final class HookParts {\n    private HookParts() {}\n\n'
                '    private static final java.util.Map<String, Part> PARTS = new java.util.HashMap<>();\n    static {\n'
                + rows + '    }\n\n'
                '    public static Part of(String cls, String name) { return PARTS.getOrDefault(cls + "." + name, Part.VIEW); }\n}\n')
    print(f'generated {len(made)} patches')


if __name__ == '__main__':
    main()
