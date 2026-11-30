#!/usr/bin/env python3
"""Live test of the applicable-regulation triggers (dataset Privacy).

  EBX_AUTHORIZATION='Basic …' subjects_test.py

Creates persons marked goldenKey=TEST-SUBJECTS-*, checks DataSubject.applicableRegulations computed from the country of
residence (region + parent country), a change of residence, a list given by hand kept as is, then a request without
regulations that takes the person's ones before its due date is computed. Deletes everything it created.
"""
import json, os, sys, urllib.error, urllib.parse, urllib.request

ROOT = os.environ.get('EBX_URL', 'http://localhost:8080') + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/'
AUTH = os.environ['EBX_AUTHORIZATION']
MARK = 'TEST-SUBJECTS'


def call(method, url, body=None):
    request = urllib.request.Request(url, data=json.dumps(body).encode() if body is not None else None, method=method)
    request.add_header('Authorization', AUTH)
    request.add_header('Accept', 'application/json')
    if body is not None:
        request.add_header('Content-Type', 'application/json')
    try:
        with urllib.request.urlopen(request, timeout=120) as response:
            text = response.read().decode()
            return json.loads(text) if text.strip() else None
    except urllib.error.HTTPError as e:
        raise SystemExit(f'{method} {url} -> {e.code} {e.read().decode()[:1200]}')


def codes(row, field):
    return sorted(v['content'] for v in (row['content'].get(field) or {}).get('content') or [])


def person(pid):
    return call('GET', ROOT + 'DataSubject/' + urllib.parse.quote(pid))


def new_person(pid, country, regs=None):
    content = {'id': {'content': pid}, 'domain': {'content': 'BTOC_CUSTOMERS'}, 'goldenKey': {'content': pid},
               'residenceCountry': {'content': country}}
    if regs:
        content['applicableRegulations'] = {'content': [{'content': r} for r in regs]}
    call('POST', ROOT + 'DataSubject', {'rows': [{'content': content}]})


failures = 0


def check(name, got, want):
    global failures
    ok = got == want
    failures += not ok
    print(('OK  ' if ok else 'FAIL') + f' {name}: {got}' + ('' if ok else f'   expected {want}'))


ids = {c: f'{MARK}-{c}' for c in ('FR', 'US-CA', 'CA-QC', 'HAND')}
new_person(ids['FR'], 'FR')
new_person(ids['US-CA'], 'US-CA')
new_person(ids['CA-QC'], 'CA-QC')
new_person(ids['HAND'], 'FR', ['GDPR', 'CH_FADP'])
check('France', codes(person(ids['FR']), 'applicableRegulations'), ['GDPR'])
check('California', codes(person(ids['US-CA']), 'applicableRegulations'), ['CCPA'])
check('Quebec (region + Canada)', codes(person(ids['CA-QC']), 'applicableRegulations'), ['PIPEDA', 'QC_LAW25'])
check('List given by hand kept', codes(person(ids['HAND']), 'applicableRegulations'), ['CH_FADP', 'GDPR'])
call('PUT', ROOT + 'DataSubject/' + urllib.parse.quote(ids['FR']), {'content': {'residenceCountry': {'content': 'GB'}}})
check('Moved to the UK', codes(person(ids['FR']), 'applicableRegulations'), ['UK_GDPR'])
call('PUT', ROOT + 'DataSubject/' + urllib.parse.quote(ids['FR']), {'content': {'lastContact': {'content': '2026-10-20'}}})
check('Other change keeps the list', codes(person(ids['FR']), 'applicableRegulations'), ['UK_GDPR'])

call('POST', ROOT + 'DataSubjectRequest', {'rows': [{'content': {
    'requestType': {'content': 'ACCESS'}, 'channel': {'content': MARK}, 'subject': {'content': ids['FR']},
    'receivedAt': {'content': '2026-10-20T09:00:00.000'}}}]})
rows = call('GET', ROOT + 'DataSubjectRequest?pageSize=10&filter=' + urllib.parse.quote(f"./channel='{MARK}'"))['rows']
check('Request takes the person\'s regulations', codes(rows[0], 'regulations'), ['UK_GDPR'])
check('Request due date (UK GDPR, one month)', rows[0]['content']['dueDate']['content'], '2026-11-20')

for row in rows:
    call('DELETE', ROOT + 'DataSubjectRequest/' + str(row['content']['id']['content']))
for pid in ids.values():
    call('DELETE', ROOT + 'DataSubject/' + urllib.parse.quote(pid))
print(f'{len(rows)} request and {len(ids)} persons deleted')
sys.exit(1 if failures else 0)
