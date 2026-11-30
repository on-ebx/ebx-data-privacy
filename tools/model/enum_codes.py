#!/usr/bin/env python3
"""Labels of the enumeration values (from Localized.java), for tools/model/enum_labels_dma.js.

  enum_codes.py            prints the JSON {code or field.code: [fr, en]} to store in the page
  enum_codes.py --paths    prints the enumeration fields of the model
  EBX_AUTHORIZATION='Basic …' enum_codes.py --check   reads the records in fr-FR and en-US and compares each value's label

Exception kept in the DMA only: ProcessingActivity/status ACTIVE reads « Active » in French (an activity is feminine).
"""
import json, os, re, sys, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import model

SOURCE = os.path.join(HERE, '..', '..', 'ebx-privacy', 'src', 'main', 'java', 'com', 'on', 'ebx', 'privacy', 'Localized.java')
CODES = {m.group(1): [m.group(2), m.group(3)] for m in
         re.finditer(r'put\("([^"]+)", "((?:[^"\\]|\\.)*)", "((?:[^"\\]|\\.)*)"\);', open(SOURCE, encoding='utf-8').read())}
EXCEPTIONS = {('ProcessingActivity', 'status', 'ACTIVE'): ['Active', 'Active']}


def label(table, field, code):
    return EXCEPTIONS.get((table, field, code)) or CODES.get(field + '.' + code) or CODES[code]


if '--paths' in sys.argv:
    print('\n'.join(f'/root/{t}/{f[0]}' for t, _, _, fs in model.TABLES for f in fs if f[1][0] == 'enum'))
elif '--check' in sys.argv:
    base = os.environ.get('EBX_URL', 'http://localhost:8080') + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/'
    ok = bad = 0
    for table, _, _, fields in model.TABLES:
        enums = [f[0] for f in fields if f[1][0] == 'enum']
        for lang, i in (('fr-FR', 0), ('en-US', 1)) if enums else ():
            request = urllib.request.Request(base + table + '?pageSize=1000', headers={
                'Authorization': os.environ['EBX_AUTHORIZATION'], 'Accept': 'application/json', 'Accept-Language': lang})
            for row in json.load(urllib.request.urlopen(request, timeout=120)).get('rows', []):
                for field in enums:
                    node = row['content'].get(field)
                    if isinstance(node, dict) and node.get('content'):
                        want = label(table, field, node['content'])[i]
                        if node.get('label') == want:
                            ok += 1
                        else:
                            bad += 1
                            print(f'  {table}.{field} {node["content"]} [{lang}]: {node.get("label")!r}, expected {want!r}')
    print(f'labels right: {ok}, wrong: {bad}')
    sys.exit(1 if bad else 0)
else:
    print(json.dumps(CODES, ensure_ascii=False))
