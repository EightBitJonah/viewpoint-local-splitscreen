#!/usr/bin/env python3
"""Generate the ZombieBuddy patches that connect Viewpoint's hooks to player 2's second copy.

hook_sigs.txt comes from `javap -s` on viewpoint.Hooks / CombatHooks / AssetHooks.
Re-run after a Viewpoint update:  python3 tools/gen_patches.py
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
# sees player 2 as player 0 (Router.players2), and Viewpoint gates on "playerIndex == 0".
# modelSlotUpdating, simulationLevel and skipDrawGeneric are hand-written (Patch_ModelRate, Patch_SimLevel,
# Patch_DrawCapture): they merge both copies.
# Hooks not listed stay with the stock copy (game-wide settings, keyboard/mouse, UI, sound).
RULES = {
    'skipIsoCellRender': 'R:render', 'skipIsoCursor': 'R:render', 'skipWeatherFx': 'R:render',
    'skipAnimalCull': 'OR',
    'levelInvalidated': 'FWD', 'allLevelsInvalidated': 'FWD', 'windowToggled': 'FWD', 'windowSmashed': 'FWD',
    'windowGlassChanged': 'FWD', 'windowSynced': 'FWD', 'thunder': 'FWD', 'gameLoaded': 'FWD',
    'lightingUpdateStarted': 'FWD', 'lightingUpdateEnded': 'FWD', 'modelSlotUpdated': 'FWD',
    'zombieCullStarted': 'FWD', 'zombieCullEnded': 'FWD', 'skeletonPosed': 'FWD',
    'frameSwapped': 'FWD', 'gameRenderStarted': 'FWD', 'gameRenderEnded': 'FWD',
    # Not PadGlyphs.update/PadBinds.refresh/Graphics.changed: the stock copy runs those only while its settings window
    # is open or a setting changed (SettingsWindow.update), and every frame they built garbage (shader defines, bind
    # maps). Player 2's copy gets them from Router.syncSettings2 when player 1's settings reach it.
    'uiFrameEnding': 'FWD:viewpoint.platform.Graphics.update+viewpoint.assets.Warmup.update+viewpoint.interact.LootPanel.draw', 'frameSwapping': 'FWD:viewpoint.render.Latency.presenting',
    'contextPick': 'R:update', 'pickDoor': 'R:update', 'pickWindow': 'R:update', 'pickWindowFrame': 'R:update',
    'pickThumpable': 'R:update', 'pickHoppable': 'R:update', 'pickCorpse': 'R:update', 'pickTree': 'R:update',
    'pickVehicle': 'R:update', 'zombieScreenX': 'R:index1', 'zombieScreenY': 'R:index0',
    'skipZoomScroll': 'R:index0', 'skipTargetZoom': 'R:index0',
    'couldSeeHeadSquare': 'R:player1',
    'inputMoveVector': 'R:player0', 'movementStarting': 'R:player0', 'movementDone': 'R:player0',
    'rootMotion': 'R:player0', 'lineOfSightStarting': 'R:player0', 'lookAngle': 'R:player0',
    'visionCone': 'R:player0', 'running': 'R:player0', 'sprinting': 'R:player0', 'strafing': 'R:player0',
    'padButtonDown': 'R:pad1',
    'soundListener': 'R:listener', 'soundEmitter': 'R:emitter',
    # CombatHooks
    'skipIsoReticle': 'R:reticle', 'isoReticleDone': 'R:reticleNow',
    'reticleX': 'R:index0', 'reticleY': 'R:index0', 'shotEnded': 'R:update',
    'missedShot': 'RX:player0', 'reticleArm': 'RX:reticleNow',
    'cameraTarget': 'R:update', 'barrelTarget': 'R:update', 'pelletCount': 'R:update', 'targetedPart': 'R:update',
    'aimAxisApplied': 'R:input0', 'precisionAimDown': 'R:input0',
    'aimedFromReticle': 'R:player0', 'shotStarting': 'R:player0', 'shotGather': 'R:player0',
    'shotCandidates': 'R:player0', 'hitListMade': 'R:player0', 'animationTime': 'R:player0', 'zombieHit': 'R:player2',
    'muzzleFlash': 'FWD', 'explosion': 'FWD',
    # AssetHooks
    'modelShaderMade': 'FWD', 'loadedSound': 'FWD',
}

# Statements a routed hook runs after its exit's routing.
AFTER = {'isoReticleDone': 'Router.reticleDone();'}

CTX = {
    'render': 'Router.render2()', 'update': 'Router.update2()',
    'player0': 'Router.player2(a0)', 'player1': 'Router.player2(a1)', 'player2': 'Router.player2(a2)',
    'pad1': 'Router.pad2(a1)', 'index0': 'Router.index2(a0)', 'index1': 'Router.index2(a1)',
    'listener': 'Router.listener2(a0)', 'emitter': 'Router.emitter2(a0)',
    'reticle': 'Router.reticle2(a0)', 'reticleNow': 'Router.reticleNow2()',
    'input0': 'Router.input2(a0)',
}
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
        body_exit = '\n        '.join(f'Router.fwd("{tcls}", "{tname}"{call_args});' for tcls, tname in targets)
    elif rule == 'OR':
        body_exit = f'ret = Router.orZ(ret, "{cls}", "{name}"{names});'
    else:
        kind, key = rule.split(':')
        ctx = CTX[key]
        if key.startswith('index'):
            i = int(key[5:])
            names = ''.join(f', Router.swapIndex(a{j})' if j == i else f', a{j}' for j in range(len(args)))
        body_enter = f'return {ctx};' if kind == 'R' else None
        if ret == 'void':
            body_exit = f'if ({ctx}) Router.route(null, "{cls}", "{name}"{names});'
        else:
            # player-2 calls skip the stock copy; the original value passes through if the second copy fails
            # (RX: the stock copy ran, so its own result is the fallback)
            fb = 'ret' if kind == 'RX' else next((f'a{i}' for i in reversed(range(len(args))) if args[i] == ret), DEFAULT.get(ret, 'null'))
            if ret == 'boolean': call = f'Router.routeZ({fb}, "{cls}", "{name}"{names})'
            elif ret == 'int': call = f'Router.routeI({fb}, "{cls}", "{name}"{names})'
            elif ret == 'float': call = f'Router.routeF({fb}, "{cls}", "{name}"{names})'
            else: call = f'({ret}) Router.route({fb}, "{cls}", "{name}"{names})'
            body_exit = f'if ({ctx}) ret = {call};'
    if name in AFTER: body_exit += '\n        ' + AFTER[name]
    enter = ''
    if body_enter:
        enter = (f'    @Patch.OnEnter(skipOn = true)\n'
                 f'    public static boolean enter({params}) {{\n        {body_enter}\n    }}\n\n')
    src = (f'// Generated by tools/gen_patches.py ({rule}). Do not edit by hand.\n'
           f'package jp.viewpointsplit;\n\nimport me.zed_0xff.zombie_buddy.Patch;\n\n'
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
        if name in RULES: made.append(gen(cls, name, desc, RULES[name]))
    missing = sorted(set(RULES) - seen)
    assert not missing, f'rules for hooks Viewpoint no longer has: {missing}'
    print(f'generated {len(made)} patches')


if __name__ == '__main__':
    main()
