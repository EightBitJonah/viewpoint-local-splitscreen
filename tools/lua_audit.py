#!/usr/bin/env python3
"""Check the globals our Lua reads against what the game really has. Run via tools/check.sh.

A global is known when the game's Java gives it (tools/LuaJavaGlobals.java), or a Lua file of the game, of Viewpoint
or of this mod assigns it. Each global our files read that none of those define is printed:
  OTHERMOD  only another installed mod defines it (compat code: must be guarded, e.g. "if TalkMenu then")
  UNKNOWN   nothing defines it: a typo, or something Kahlua lacks (next() is the known one)
Also BAD for a triggerEvent call with more than 4 arguments after the event name (Kahlua drops the rest).
Exit 1 on UNKNOWN or BAD.

  python3 tools/lua_audit.py --java <globals.txt> --known <dir>... --mods <dir>... --check <dir>...
"""
import argparse, concurrent.futures, os, re, subprocess, sys

TABUP = re.compile(r'\[(\d+)\]\s+(GETTABUP|SETTABUP)\s.*; _ENV "([A-Za-z_][A-Za-z0-9_]*)"')

def lua_files(dirs):
    for d in dirs:
        for root, _, names in os.walk(d):
            for n in names:
                if n.endswith('.lua'):
                    yield os.path.join(root, n)

def listing(path):
    """(defined, [(line, name) read]) for one file, or None if luac cannot parse it."""
    r = subprocess.run(['luac5.4', '-l', '-p', path], capture_output=True, text=True)
    if r.returncode != 0:
        return None
    defined, read = set(), []
    for m in TABUP.finditer(r.stdout):
        if m.group(2) == 'SETTABUP':
            defined.add(m.group(3))
        else:
            read.append((int(m.group(1)), m.group(3)))
    return defined, read

def scan(paths):
    with concurrent.futures.ThreadPoolExecutor(max_workers=os.cpu_count() or 4) as ex:
        return dict(zip(paths, ex.map(listing, paths)))

def mod_name(path):
    parts = path.split(os.sep)
    return parts[parts.index('mods') + 1] if 'mods' in parts else path

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--java', required=True)
    ap.add_argument('--java-mods', help='globals the Java of other installed mods gives (LuaJavaGlobals on their jars)')
    ap.add_argument('--extra', help='tools/lua_globals_extra.txt: guarded globals of mods that are not installed')
    ap.add_argument('--known', nargs='+', default=[])
    ap.add_argument('--mods', nargs='*', default=[])
    ap.add_argument('--check', nargs='+', required=True)
    a = ap.parse_args()

    known = set(open(a.java).read().split())
    # Kahlua's compiler registers these in the same environment setup as BaseLib (J2SEPlatform.setupEnvironment ->
    # LuaCompiler.register, names from LuaCompiler's <clinit>); LuaJavaGlobals only reads BaseLib and TableLib.
    known |= {'loadstring', 'loadstream'}
    unparsed = 0
    for path, res in scan(sorted(set(lua_files(a.known)) | set(lua_files(a.check)))).items():
        if res is None:
            unparsed += 1
        else:
            known |= res[0]
    other = {}
    if a.extra:
        for line in open(a.extra):
            if line.strip() and not line.startswith('#'):
                other.setdefault(line.split()[0], set()).add('lua_globals_extra.txt')
    if a.java_mods:
        for g in open(a.java_mods).read().split():
            other.setdefault(g, set()).add('a mod\'s Java')
    for path, res in scan(sorted(lua_files(a.mods))).items():
        if res:
            for g in res[0]:
                other.setdefault(g, set()).add(mod_name(path))

    bad = 0
    for path in sorted(lua_files(a.check)):
        res = listing(path)
        rel = os.path.relpath(path)
        if res is None:
            print(f'BAD      {rel}: luac cannot parse it')
            bad += 1
            continue
        seen = set()
        for line, g in res[1]:
            if g in known or (g, line) in seen:
                continue
            seen.add((g, line))
            if g in other:
                print(f'OTHERMOD {rel}:{line} {g} (from {", ".join(sorted(other[g])[:3])})')
            else:
                hint = ' (Kahlua has no next(); use pairs and break)' if g == 'next' else ''
                print(f'UNKNOWN  {rel}:{line} {g}{hint}')
                bad += 1
        src = open(path, encoding='utf-8', errors='replace').read()
        for m in re.finditer(r'triggerEvent\s*\(([^()]*(?:\([^()]*\)[^()]*)*)\)', src):
            args = [x for x in re.split(r',(?![^(]*\))', m.group(1)) if x.strip()]
            if len(args) > 5:
                line = src.count('\n', 0, m.start()) + 1
                print(f'BAD      {rel}:{line} triggerEvent with {len(args) - 1} arguments after the name (at most 4)')
                bad += 1
    print(f'lua audit: {len(list(lua_files(a.check)))} files checked against {len(known)} known globals; '
          f'{unparsed} reference files luac could not parse; problems: {bad}')
    sys.exit(1 if bad else 0)

if __name__ == '__main__':
    main()
