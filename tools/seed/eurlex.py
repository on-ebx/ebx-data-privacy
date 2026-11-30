#!/usr/bin/env python3
"""Reads the articles of an EU act, in one language, from the Publications Office's XHTML into rows for /root/RegulationArticle.

  eurlex.py <regulation code> <CELEX number> <language: fra, eng…> <cache file> > articles.json

EUR-Lex's own pages answer an empty body to a script (bot check); the Publications Office serves the same official text:
GET http://publications.europa.eu/resource/celex/<CELEX> with Accept: application/xhtml+xml and Accept-Language: <lang>.
Same row shape and codes as legislation_gov_uk.py: article "Art.6", paragraph "Art.6(1)", point "Art.6(1)(a)"; a point
directly under an article (the definitions of Art. 4) is "Art.4(1)". Sub-points (i), (ii) stay in their point's text.
The file is downloaded once with curl into the cache file (data, never executed).
"""
import json, os, re, subprocess, sys
import xml.etree.ElementTree as ET

regulation, celex, language, cache = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4]
url = f'http://publications.europa.eu/resource/celex/{celex}'
if not os.path.exists(cache):
    subprocess.run(['curl', '-sfL', '-m', '120', '-H', 'Accept: application/xhtml+xml', '-H', f'Accept-Language: {language}',
                    '-o', cache, url], check=True)
X = '{http://www.w3.org/1999/xhtml}'
source = re.sub(r'<!DOCTYPE[^>]*>', '', open(cache, encoding='utf-8').read())
root = ET.fromstring(source)
eurlex = f'https://eur-lex.europa.eu/legal-content/{ {"fra": "FR", "eng": "EN"}.get(language, "EN") }/TXT/?uri=CELEX:{celex}'


def text(element):
    return re.sub(r'\s+', ' ', ''.join(element.itertext()).replace(' ', ' ')).strip()


def classes(element):
    return (element.get('class') or '').split()


def point(table):
    """A lettered or numbered point: (number, text), or None."""
    cells = table.findall(f'.//{X}tr')[0].findall(f'{X}td') if table.findall(f'.//{X}tr') else []
    if len(cells) < 2:
        return None
    m = re.fullmatch(r'\(?([0-9]+|[a-z]{1,2})\)', text(cells[0]))
    return (m.group(1), text(cells[1])) if m else None


rows, order = [], 0
for article in root.iter(f'{X}div'):
    m = re.fullmatch(r'art_(\d+)', article.get('id') or '')
    if not m:
        continue
    n = m.group(1)
    code = f'Art.{n}'
    title_p = next((p for p in article.iter(f'{X}p') if 'oj-sti-art' in classes(p)), None)
    title = text(title_p) if title_p is not None else ''
    lines, children = [], []
    for child in article:
        cid = child.get('id') or ''
        if child.tag == f'{X}div' and re.fullmatch(r'\d{3}\.\d{3}', cid):   # a numbered paragraph
            own, points = [], []
            for part in child:
                if part.tag == f'{X}p':
                    own.append(text(part))
                elif part.tag == f'{X}table' and point(part):
                    points.append(point(part))
            first = own[0] if own else ''
            pm = re.match(r'(\d+)\.\s*(.*)', first)
            pn, own[0:1] = (pm.group(1), [pm.group(2)]) if pm else (str(int(cid[-3:])), own[0:1])
            ptext = ' '.join(t for t in own if t)
            full = ptext + ''.join(f'\n({q}) {t}' for q, t in points)
            lines.append(f'{pn}. {full}')
            children.append((f'{code}({pn})', full, points))
        elif child.tag == f'{X}p' and 'oj-normal' in classes(child):    # text directly under the article
            lines.append(text(child))
        elif child.tag == f'{X}table' and point(child):                   # a point directly under the article
            qn, qtext = point(child)
            lines.append(f'({qn}) {qtext}')
            children.append((f'{code}({qn})', qtext, []))
    order += 1
    rows.append({'regulation': regulation, 'code': code, 'label': f'Article {n} — {title}' if title else f'Article {n}',
                 'text': '\n'.join(lines), 'parentCode': None, 'sortOrder': order, 'sourceUrl': eurlex})
    for pcode, ptext, points in children:
        order += 1
        rows.append({'regulation': regulation, 'code': pcode, 'label': pcode, 'text': ptext, 'parentCode': code,
                     'sortOrder': order, 'sourceUrl': eurlex})
        for qn, qtext in points:
            order += 1
            rows.append({'regulation': regulation, 'code': f'{pcode}({qn})', 'label': f'{pcode}({qn})', 'text': qtext,
                         'parentCode': pcode, 'sortOrder': order, 'sourceUrl': eurlex})

json.dump(rows, sys.stdout, ensure_ascii=False)
print(f'\n{regulation} [{language}]: {sum(1 for r in rows if r["parentCode"] is None)} articles, {len(rows)} rows', file=sys.stderr)
