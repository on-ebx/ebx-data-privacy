#!/usr/bin/env python3
"""Writes the French and English texts of a regulation's articles into /root/RegulationArticle, joined by article code.

  EBX_AUTHORIZATION='Basic …' articles_bilingual.py <regulation> <french.json | -> <english.json> [--check]

The convention of the register: French in the field (label, text, sourceUrl), English in its twin (labelEn, textEn,
sourceUrlEn). The two files are row lists as eurlex.py / fedlex.py / legislation_gov_uk.py print them (code, label, text,
sourceUrl). '-' for French keeps the stored French: the UK GDPR exists in English only, so give its English file as the
English AND leave the field as it is (it already holds the English). Sources used on 2026-10-24:
  GDPR    French  eurlex.py GDPR 32016R0679 fra <cache>       English  legislation_gov_uk.py GDPR …/eur/2016/679/adopted
  CH_FADP French  fedlex.py CH_FADP …/eli/cc/2022/491/fr      English  fedlex.py CH_FADP …/eli/cc/2022/491/en
  UK_GDPR  -                                                  English  legislation_gov_uk.py UK_GDPR …/eur/2016/679
Writes in bulk (POST ?updateOrInsert=true, 200 rows a call, only the fields sent change). A code present in one file
and not in the register is reported, never created. --check writes nothing and counts what would change.
"""
import json, os, sys, urllib.error, urllib.parse, urllib.request

BASE = os.environ.get('EBX_URL', 'http://localhost:8080') + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/RegulationArticle'
regulation, french_file, english_file = sys.argv[1], sys.argv[2], sys.argv[3]
check = '--check' in sys.argv


def call(method, url, body=None):
    request = urllib.request.Request(url, data=json.dumps(body).encode() if body is not None else None, method=method)
    request.add_header('Authorization', os.environ['EBX_AUTHORIZATION'])
    request.add_header('Accept', 'application/json')
    if body is not None:
        request.add_header('Content-Type', 'application/json')
    try:
        with urllib.request.urlopen(request, timeout=600) as response:
            text = response.read().decode()
            return response.status, (json.loads(text) if text.strip() else None)
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()[:400]


def load(path):
    return {r['code']: r for r in json.load(open(path, encoding='utf-8'))} if path != '-' else {}


french, english = load(french_file), load(english_file)
_, page = call('GET', BASE + '?pageSize=10000&includeSelector=false&filter=' + urllib.parse.quote(f"./regulation='{regulation}'"))
stored = {r['content']['code']['content']: r['content'] for r in page['rows']}

updates, missing = [], sorted((set(french) | set(english)) - set(stored))
for code, row in stored.items():
    want = {}
    if code in french:
        want.update(label=french[code]['label'], text=french[code]['text'], sourceUrl=french[code].get('sourceUrl'))
    if code in english:
        want.update(labelEn=english[code]['label'], textEn=english[code]['text'], sourceUrlEn=english[code].get('sourceUrl'))
    changes = {k: v for k, v in want.items() if (row.get(k) or {}).get('content') != v}
    if changes:
        updates.append({'content': {'id': {'content': row['id']['content']}, **{k: {'content': v} for k, v in changes.items()}}})

if not check:
    for i in range(0, len(updates), 200):
        code, answer = call('POST', BASE + '?updateOrInsert=true', {'rows': updates[i:i + 200]})
        if code not in (200, 201):
            sys.exit(f'HTTP {code}: {answer}')
print(f'{regulation}: {len(stored)} articles stored, {"to update" if check else "updated"}: {len(updates)}, '
      f'codes absent from the register: {len(missing)} {missing[:10]}')
sys.exit(1 if missing else 0)
