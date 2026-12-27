#!/usr/bin/env python3
"""Every thing exists once (owner 2026-12-27: „Es gilt immer: single source of truth“).

Fails on what was built a second time instead of using what is there:
  fenster  an AlertDialog: a question is a sheet from below (widget/Frage.kt);
  suche    a search field beside res/layout/such_feld.xml;
  wort     a text that stands in res/values under two names (worte_strings.xml
           holds the words several places share);
  code     the same MIN or more tokens of Kotlin in two places.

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


def main():
    da = set(fenster()) | set(suche()) | set(worte()) | set(code())
    if '--write-baseline' in sys.argv:
        with open(BASELINE, 'w', encoding='utf-8') as d:
            d.writelines(x + '\n' for x in sorted(da))
    with open(BASELINE, encoding='utf-8') as d:
        alt = {x.strip() for x in d if x.strip() and not x.startswith('#')}
    for x in sorted(da - alt):
        print('error: built twice:', x)
    for x in sorted(alt - da):
        print('error: gone, delete it from scripts/einmal-baseline.txt:', x)
    print(f'twice: {len(da)} findings, baseline {len(alt)}, new {len(da - alt)}, gone {len(alt - da)}')
    sys.exit(1 if da != alt else 0)


if __name__ == '__main__':
    main()
