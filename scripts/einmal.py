#!/usr/bin/env python3
"""Every thing exists once (owner 2026-12-27: „Es gilt immer: single source of truth“).

Fails on what was built a second time instead of using what is there:
  fenster  an AlertDialog: a question is a sheet from below (widget/Frage.kt);
  suche    a search field beside res/layout/such_feld.xml;
  wort     a text that stands in res/values under two names (worte_strings.xml
           holds the words several places share);
  code     the same MIN or more tokens of Kotlin in two places.

And on what leaves the page patterns (gestaltung ADR 0002; owner 2026-12-28:
„Baue solche Design Tests“), a thing one only sees by using the app:
  blatt    a sheet from below not made by ui/UntenBlatt.kt, or one that
           scrolls in a plain ScrollView: its way up closes it;
  reiter   a tab that opens a page or closes its own instead of changing what
           stands below it (ui/Reiter.kt where that is a screen of its own);
  kopf     a page without the shared head (ui/Kopf.kt);
  schrift  a text size beside 30/22/17/15/13;
  form     a corner beside the three shapes, 12, 16 and round.
ReiterTest tries the first two by hand.

A ratchet like scripts/deadcode.py: scripts/einmal-baseline.txt lists what
stood there before, each entry a debt or two things that only share a word
(„Kontakte“, a page and a permission). A new finding fails; an entry no longer
found fails until it is deleted. `--write-baseline` rewrites the file.
"""
import collections
import glob
import os
import re
import sys

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..'))
BASELINE = os.path.join(ROOT, 'scripts/einmal-baseline.txt')
JAVA, RES = 'app/src/main/java', 'app/src/main/res'
MIN = 60
SCHRIFT, FORM = {'30', '22', '17', '15', '13'}, {'2', '12', '16', '999'}  # 2: the short accent line, round
TOKEN = re.compile(r'"""[\s\S]*?"""|"(?:\\.|[^"\\\n])*"|//[^\n]*|/\*[\s\S]*?\*/|[A-Za-z_]\w*|\d[\w.]*|\S')


def lesen(muster):
    for f in sorted(glob.glob(os.path.join(ROOT, muster), recursive=True)):
        with open(f, encoding='utf-8') as d:
            yield os.path.relpath(f, ROOT), d.read()


def ohne_kommentar(text):
    return re.sub(r'/\*[\s\S]*?\*/|//[^\n]*', '', text)


def fenster():
    for f, t in lesen(JAVA + '/**/*.kt'):
        if 'AlertDialog' in ohne_kommentar(t):
            yield f'fenster {f}'


def suche():
    for f, t in lesen(RES + '/layout*/*.xml'):
        if 'Widget.Homes.Suche' in t and not f.endswith('/such_feld.xml'):
            yield f'suche {f}'


def worte():
    namen = collections.defaultdict(list)
    for _, t in lesen(RES + '/values/*.xml'):
        for name, text in re.findall(r'<string name="([^"]+)"[^>]*>([\s\S]*?)</string>', t):
            namen[text].append(name)
    for n in namen.values():
        if len(n) > 1:
            yield 'wort ' + ' '.join(sorted(n))


def code():
    """Pairs of files (or one twice) with a run of MIN equal tokens; the runs themselves shift with every edit."""
    alle = []
    for f, t in lesen(JAVA + '/**/*.kt'):
        t = re.sub(r'^(?:package|import) .*$', '', t, flags=re.M)
        alle.append((f[len(JAVA) + 1:], [x for x in TOKEN.findall(t) if not x.startswith(('//', '/*'))]))
    orte = collections.defaultdict(list)
    for i, (_, tk) in enumerate(alle):
        for k in range(len(tk) - MIN + 1):
            orte[hash(tuple(tk[k:k + MIN]))].append((i, k))
    paare = collections.Counter()
    for o in orte.values():
        for a in range(len(o)):
            for b in range(a + 1, min(len(o), a + 6)):
                (i, k), (j, m) = o[a], o[b]
                if i != j or m - k >= MIN:
                    paare[tuple(sorted((alle[i][0], alle[j][0])))] += 1
    for a, b in paare:
        yield f'code {a} {b}'


def blatt():
    for f, t in lesen(JAVA + '/**/*.kt'):
        t = ohne_kommentar(t)
        if not f.endswith('/UntenBlatt.kt') and re.search(r'[^:] BottomSheetDialog\(', t):
            yield f'blatt {f}'
        if 'UntenBlatt(' in t:
            if re.search(r'(?<![A-Za-z])ScrollView\(', t):
                yield f'blatt {f} ScrollView'
            for name in re.findall(r'R\.layout\.(\w+)', t):
                for g, x in lesen(f'{RES}/layout*/{name}.xml'):
                    if '<ScrollView' in x and not name.startswith('activity_'):
                        yield f'blatt {g} ScrollView'


def reiter():
    for f, t in lesen(JAVA + '/**/*.kt'):
        zeilen = ohne_kommentar(t).split('\n')
        for i, z in enumerate(zeilen):
            m = re.search(r'R\.id\.(\w*(?:_tab|reiter)_\w+)', z)
            if not m:
                continue
            block = z + ''.join(zeilen[i + 1:i + 5] if z.rstrip().endswith('{') else [])
            if 'setOnClickListener' in block and re.search(r'startActivity\(|\bfinish\(\)|\.oeffnen\(', block):
                yield f'reiter {f} {m.group(1)}'


def kopf():
    for f, t in lesen(RES + '/layout/activity_*.xml'):
        if 'cloud.dopp.homes.ui.Kopf' not in t:
            yield f'kopf {f}'


def masse():
    """Sizes and corners written by hand; a file's equal ones are one finding."""
    for f, t in lesen(RES + '/layout*/*.xml'):
        for g in re.findall(r'android:textSize="(\d+)sp"', t):
            if g not in SCHRIFT:
                yield f'schrift {f} {g}'
    for f, t in lesen(RES + '/values/*.xml'):
        for stil, inhalt in re.findall(r'<style name="([^"]+)"[^>]*>([\s\S]*?)</style>', t):
            for g in re.findall(r'"android:textSize">(\d+)sp', inhalt):
                if g not in SCHRIFT:
                    yield f'schrift {f} {stil} {g}'
    for f, t in lesen(RES + '/drawable*/[!i]*.xml'):  # not the icons
        for r in re.findall(r'android:radius="(\d+)dp"', t):
            if r not in FORM:
                yield f'form {f} {r}'


def main():
    da = set()
    for finden in (fenster, suche, worte, code, blatt, reiter, kopf, masse):
        da |= set(finden())
    if '--write-baseline' in sys.argv:
        with open(BASELINE, 'w', encoding='utf-8') as d:
            d.writelines(x + '\n' for x in sorted(da))
    with open(BASELINE, encoding='utf-8') as d:
        alt = {x.strip() for x in d if x.strip() and not x.startswith('#')}
    for x in sorted(da - alt):
        print('error: exists once, or strays from the page patterns:', x)
    for x in sorted(alt - da):
        print('error: gone, delete it from scripts/einmal-baseline.txt:', x)
    print(f'once and by the patterns: {len(da)} findings, baseline {len(alt)}, new {len(da - alt)}, gone {len(alt - da)}')
    sys.exit(1 if da != alt else 0)


if __name__ == '__main__':
    main()
