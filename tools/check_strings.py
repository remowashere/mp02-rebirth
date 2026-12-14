#!/usr/bin/env python3
"""Prueft die Uebersetzungen aller Apps (ohne Android-SDK lauffaehig).

- res/values/strings.xml (Englisch, Standard) und jede res/values-xx/strings.xml haben dieselben Schluessel
  (string, plurals, string-array), gleich viele Listeneintraege und dieselben Platzhalter (%1$s, %2$d …).
- Jedes R.string.X / R.plurals.X / R.array.X im Java-Code und jedes @string/X in Manifest und res/xml gibt es in values/.
- Jeder Schluessel, den die gemeinsamen Klassen (common/) mit Punkt.text(c, "x", …) nachschlagen, steht in jeder App.
- Apostrophe sind maskiert (\\'), Prozentzeichen in Texten mit Platzhaltern verdoppelt (%%).
- Java-Dateien, die R benutzen, liegen im Paket der App (sonst findet javac R nicht).

Aufruf: python3 tools/check_strings.py   (Rueckgabe 0 = alles gut)
"""
import glob, os, re, sys
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
R_PACKAGE = {'kalender': 'ch.punkt.mp02.calendar'}  # build.sh: --custom-package
errors = []

def err(msg): errors.append(msg)

def apps():
    out = []
    for line in open(os.path.join(ROOT, 'apps.txt'), encoding='utf-8'):
        t = line.split()
        if t and not t[0].startswith('#') and len(t) >= 5: out.append(t[0])
    return out

PH = re.compile(r'%(?:(\d+)\$)?[-#+0,(]*\d*(?:\.\d+)?([a-zA-Z%])')

def placeholders(text, where):
    ph = set()
    for m in PH.finditer(text):
        if m.group(2) == '%': continue
        if m.group(1) is None:
            err(f'{where}: Platzhalter ohne Position (%1$s statt %s): {text!r}')
        ph.add((m.group(1), m.group(2).lower()))
    if ph:
        rest = PH.sub('', text)
        if '%' in rest: err(f'{where}: einzelnes % neben Platzhaltern, bitte %% schreiben: {text!r}')
    return ph

def raw_check(path):
    raw = open(path, encoding='utf-8').read()
    for m in re.finditer(r'<(string|item)(?=[\s>])[^>]*>(.*?)</\1>', raw, re.S):
        body = m.group(2)
        if body.startswith('"') and body.endswith('"'): continue
        if re.search(r"(?<!\\)'", body): err(f'{path}: Apostroph nicht maskiert (\\\'): {body!r}')
        if re.search(r'(?<!\\)"', body): err(f'{path}: Anfuehrungszeichen nicht maskiert (\\"): {body!r}')
        if re.search(r'&(?!amp;|lt;|gt;|quot;|apos;|#)', body): err(f'{path}: & nicht als &amp; geschrieben: {body!r}')
        if body != body.strip() and not body.startswith('\n'): err(f'{path}: fuehrende/folgende Leerzeichen gehen verloren (\\u0020 schreiben): {body!r}')
        if re.match(r'[@?]', body): err(f'{path}: Text beginnt mit @ oder ? (\\@ schreiben): {body!r}')

def load(path):
    res = {}
    if not os.path.exists(path): return None
    raw_check(path)
    try: root = ET.parse(path).getroot()
    except ET.ParseError as e:
        err(f'{path}: XML-Fehler {e}'); return {}
    for el in root:
        name = el.get('name')
        if el.tag == 'string': res[('string', name)] = [el.text or '']
        elif el.tag == 'plurals': res[('plurals', name)] = {i.get('quantity'): i.text or '' for i in el}
        elif el.tag == 'string-array': res[('array', name)] = [i.text or '' for i in el]
        else: continue
    return res

def texts(v):
    return list(v.values()) if isinstance(v, dict) else v

def compare(app, base, other, lang):
    where = f'{app}/res/{lang}'
    for k in base:
        if k not in other: err(f'{where}: fehlt {k[0]} {k[1]}')
    for k in other:
        if k not in base: err(f'{where}: {k[0]} {k[1]} gibt es nicht in values/')
    for k in base:
        if k not in other: continue
        b, o = base[k], other[k]
        if k[0] == 'array' and len(b) != len(o):
            err(f'{where}: Liste {k[1]} hat {len(o)} statt {len(b)} Eintraege')
        if k[0] == 'plurals' and 'other' not in o: err(f'{where}: plurals {k[1]} ohne other')
        bp = set().union(*[placeholders(t, f'{app}/res/values {k[1]}') for t in texts(b)]) if texts(b) else set()
        op = set().union(*[placeholders(t, f'{where} {k[1]}') for t in texts(o)]) if texts(o) else set()
        if k[0] == 'plurals':
            continue  # die Form "one" darf die Zahl weglassen
        if bp != op: err(f'{where}: {k[1]} Platzhalter {sorted(op)} statt {sorted(bp)}')

def start_menu():
    """Start.APPS und R.array.app_names muessen gleich lang sein: menue() nimmt namen[j] zum Eintrag APPS[j],
    ein Eintrag zu viel oder zu wenig verschiebt alle folgenden Namen."""
    src = open(os.path.join(ROOT, 'start', 'src', 'de', 'schlenstedt', 'mp02', 'start', 'Start.java'), encoding='utf-8').read()
    m = re.search(r'String\[\]\[\]\s+APPS\s*=\s*\{(.*?)\n\s*\};', src, re.S)
    if not m: err('start: Start.APPS nicht gefunden'); return
    n = len(re.findall(r'^\s*\{', m.group(1), re.M))
    names = load(os.path.join(ROOT, 'start', 'res', 'values', 'strings.xml')) or {}
    k = len(names.get(('array', 'app_names'), []))
    if k != n: err(f'start: R.array.app_names hat {k} Eintraege, Start.APPS aber {n} (Menuenamen verrutschen)')

def main():
    common_keys = set()
    for f in glob.glob(os.path.join(ROOT, 'common', '**', '*.java'), recursive=True):
        src = open(f, encoding='utf-8').read()
        common_keys |= set(re.findall(r'Punkt\.text\(\s*\w+\s*,\s*"([^"]+)"', src))
        common_keys |= set(re.findall(r'\btext\(\s*\w+\s*,\s*"(common_[^"]+)"', src))
        if re.search(r'\bR\.(string|plurals|array)\.', src): err(f'{f}: common darf R nicht benutzen (Punkt.text nehmen)')
    for app in apps():
        d = os.path.join(ROOT, app)
        base = load(os.path.join(d, 'res', 'values', 'strings.xml'))
        if base is None: err(f'{app}: res/values/strings.xml fehlt'); continue
        if ('string', 'app_name') not in base: err(f'{app}: app_name fehlt')
        for k in base:
            for t in texts(base[k]): placeholders(t, f'{app}/res/values {k[1]}')
        langs = [os.path.basename(p) for p in glob.glob(os.path.join(d, 'res', 'values-*')) if os.path.exists(os.path.join(p, 'strings.xml'))]
        if 'values-de' not in langs: err(f'{app}: res/values-de/strings.xml fehlt')
        for lang in langs:
            compare(app, base, load(os.path.join(d, 'res', lang, 'strings.xml')) or {}, lang)
        for k in common_keys:
            if ('string', k) not in base: err(f'{app}: gemeinsamer Schluessel {k} fehlt (Punkt.text in common/)')
        manifest = open(os.path.join(d, 'AndroidManifest.xml'), encoding='utf-8').read()
        pkg = R_PACKAGE.get(app) or re.search(r'package="([^"]+)"', manifest).group(1)
        xmls = [os.path.join(d, 'AndroidManifest.xml')] + [p for p in glob.glob(os.path.join(d, 'res', '**', '*.xml'), recursive=True) if '/values' not in p]
        for f in xmls:
            for name in re.findall(r'@string/(\w+)', open(f, encoding='utf-8').read()):
                if ('string', name) not in base: err(f'{os.path.relpath(f, ROOT)}: @string/{name} fehlt in values/')
        for f in glob.glob(os.path.join(d, 'src', '**', '*.java'), recursive=True):
            src = open(f, encoding='utf-8').read()
            rel = os.path.relpath(f, ROOT)
            used = re.findall(r'\bR\.(string|plurals|array)\.(\w+)', src)
            for kind, name in used:
                if (kind, name) not in base: err(f'{rel}: R.{kind}.{name} fehlt in {app}/res/values/strings.xml')
            if re.search(r'(?<![\w.])R\.\w+\.\w+', src):
                p = re.search(r'^package ([\w.]+);', src, re.M).group(1)
                if p != pkg and not re.search(r'^import %s\.R;' % re.escape(pkg), src, re.M):
                    err(f'{rel}: benutzt R, liegt aber nicht im Paket {pkg} (import {pkg}.R; ergaenzen)')
    start_menu()
    for e in errors: print(e)
    print('OK' if not errors else f'{len(errors)} Fehler')
    return 1 if errors else 0

if __name__ == '__main__':
    sys.exit(main())
