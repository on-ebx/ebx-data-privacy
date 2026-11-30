#!/usr/bin/env python3
"""Reads the articles of a Swiss federal act from its fedlex HTML into rows for /root/RegulationArticle.

  fedlex.py <regulation code> <html URL> <cache file> > articles.json

Same row shape as legislation_gov_uk.py: article "Art.25", paragraph "Art.25(2)", letter "Art.25(2)(a)".
The page is downloaded once with curl into the cache file (data, never executed).
"""
import html, json, os, re, subprocess, sys

regulation, url, cache = sys.argv[1], sys.argv[2], sys.argv[3]
if not os.path.exists(cache):
    subprocess.run(['curl', '-sfL', '-m', '60', '-A', 'ebx-privacy seed', '-o', cache, url], check=True)
page = open(cache, encoding='utf-8').read()


def clean(fragment):
    fragment = re.sub(r'<sup>\s*<a[^>]*>.*?</a>\s*</sup>', '', fragment, flags=re.S)   # footnote calls
    fragment = re.sub(r'<[^>]+>', ' ', fragment)
    return re.sub(r'\s+', ' ', html.unescape(fragment)).strip()


rows, order = [], 0
for m in re.finditer(r'<article id="art_([0-9a-z_]+)">(.*?)</article>', page, re.S):
    body = m.group(2)
    heading = re.search(r'<h6[^>]*>(.*?)</h6>', body, re.S)
    if not heading:
        continue
    # the number comes from the id: an inserted article (art_44_a) shows its letter outside the bold part
    number = m.group(1).replace('_', '')
    title = re.sub(r'^Art\.\s*\d+\s*[a-z]*\s*', '', clean(heading.group(1)))
    code = f'Art.{number}'
    content = body[heading.end():]
    # paragraphs: <p class="absatz"><sup>n</sup> text</p>, each followed by its letters <dl><dt>a.</dt><dd>…</dd></dl>
    parts = re.split(r'(<p class="absatz[^"]*">)', content)
    paragraphs = []
    for i in range(1, len(parts), 2):
        chunk = parts[i + 1]
        p_end = chunk.find('</p>')
        p_html, rest = chunk[:p_end], chunk[p_end + 4:]
        num = re.match(r'\s*<sup>(\d+[a-z]*)</sup>', p_html)
        pn = num.group(1) if num else str(len(paragraphs) + 1)
        ptext = clean(p_html[num.end():] if num else p_html)
        block = rest.split('<p class="absatz')[0]
        # a letter may hold its own numbered list: fold every inner <dl> into its letter's text first
        while block.count('<dl>') > 1:
            block = re.sub(r'(<dd>(?:(?!</?dd>).)*?)<dl>((?:(?!<dl>).)*?)</dl>',
                           lambda x: x.group(1) + ' ' + re.sub(r'</?d[dt]>', ' ', x.group(2)), block, count=1, flags=re.S)
            if block.count('<dl>') > 1 and not re.search(r'<dd>(?:(?!</?dd>).)*?<dl>', block, re.S):
                break
        letters = [(clean(dt).rstrip('.').strip(), clean(dd))
                   for dt, dd in re.findall(r'<dt>(.*?)</dt>\s*<dd>(.*?)</dd>', block, re.S)]
        paragraphs.append((pn, ptext, letters))
    if not paragraphs:   # an article without numbered paragraphs
        paragraphs = [('', clean(content), [])]
    lines = []
    for pn, ptext, letters in paragraphs:
        full = ptext + ''.join(f'\n{q}. {t}' for q, t in letters)
        lines.append(f'{pn}. {full}' if pn else full)
    order += 1
    rows.append({'regulation': regulation, 'code': code, 'label': f'Art. {number} — {title}', 'text': '\n'.join(lines),
                 'parentCode': None, 'sortOrder': order, 'sourceUrl': url + '#art_' + m.group(1)})
    for pn, ptext, letters in paragraphs:
        if not pn:
            continue
        order += 1
        pcode = f'{code}({pn})'
        rows.append({'regulation': regulation, 'code': pcode, 'label': pcode,
                     'text': ptext + ''.join(f'\n{q}. {t}' for q, t in letters), 'parentCode': code, 'sortOrder': order,
                     'sourceUrl': url + '#art_' + m.group(1)})
        for q, t in letters:
            order += 1
            rows.append({'regulation': regulation, 'code': f'{pcode}({q})', 'label': f'{pcode}({q})', 'text': t,
                         'parentCode': pcode, 'sortOrder': order, 'sourceUrl': url + '#art_' + m.group(1)})

json.dump(rows, sys.stdout, ensure_ascii=False)
print(f'\n{regulation}: {sum(1 for r in rows if r["parentCode"] is None)} articles, {len(rows)} rows', file=sys.stderr)
