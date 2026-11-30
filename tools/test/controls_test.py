#!/usr/bin/env python3
"""Live test of the lot 2 controls (validation rules and script constraints) of PrivacyGovernance.

  EBX_AUTHORIZATION='Basic …' controls_test.py

Creates records marked TEST-CONTROLS, reads the dataset's validation report, checks each case raises exactly the
expected messages (or none), then deletes the records.
"""
import json, re, os, sys, urllib.error, urllib.parse, urllib.request

ROOT = os.environ.get('EBX_URL', 'http://localhost:8080') + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy'
AUTH = os.environ['EBX_AUTHORIZATION']
MARK = 'TEST-CONTROLS'


def call(method, url, body=None):
    request = urllib.request.Request(url, data=json.dumps(body).encode() if body is not None else None, method=method)
    request.add_header('Authorization', AUTH)
    request.add_header('Accept', 'application/json')
    request.add_header('Accept-Language', 'fr-FR')
    if body is not None:
        request.add_header('Content-Type', 'application/json')
    try:
        with urllib.request.urlopen(request, timeout=300) as response:
            text = response.read().decode()
            return json.loads(text) if text.strip() else None
    except urllib.error.HTTPError as e:
        raise SystemExit(f'{method} {url} -> {e.code} {e.read().decode()[:1200]}')


def c(**fields):
    return {'content': {k: {'content': v} for k, v in fields.items()}}


def rows(table, predicate):
    return call('GET', f'{ROOT}/root/{table}?pageSize=100&filter=' + urllib.parse.quote(predicate))['rows']


def key(table, predicate):
    return rows(table, predicate)[0]['content']['id']['content']


# activities: (name, fields, expected message fragments)
ACTIVITIES = [
    (MARK + ' high risk without DPIA', dict(highRisk=True, dpiaRequired=False), ['risque élevé']),
    (MARK + ' DPIA required not done', dict(highRisk=True, dpiaRequired=True, dpiaDone=False), ["requise mais pas faite"]),
    (MARK + ' compliant', dict(highRisk=True, dpiaRequired=True, dpiaDone=True, dpiaDate='2026-10-01'), []),
    (MARK + ' high risk, the rest empty', dict(highRisk=True), ['risque élevé']),
    (MARK + ' everything empty', dict(), []),
]
call('POST', f'{ROOT}/root/ProcessingActivity', {'rows': [c(name=n, **f) for n, f, _ in ACTIVITIES]})
activity = key('ProcessingActivity', f"./name='{MARK} compliant'")
consent = key('LegalBasis', "./regulation='GDPR' and ./code='CONSENT'")
contract = key('LegalBasis', "./regulation='GDPR' and ./code='CONTRACT'")
PURPOSES = [
    (MARK + ' retention without start', dict(retentionMonths=12, legalBasis=str(contract)), ['point de départ']),
    (MARK + ' consent without text', dict(legalBasis=str(consent)), ['sans texte de consentement']),
    (MARK + ' contract, complete', dict(legalBasis=str(contract), retentionMonths=60, retentionStart='END_OF_RELATION'), []),
]
call('POST', f'{ROOT}/root/Purpose', {'rows': [c(label=n, activity=str(activity), **f) for n, f, _ in PURPOSES]})
TRANSFERS = [
    (MARK + ' China, no safeguard', dict(country='CN'), ['hors EEE']),
    (MARK + ' China with SCC', dict(country='CN', safeguard=str(key('TransferSafeguard', "./regulation='GDPR' and ./code='SCC'"))), []),
    (MARK + ' Japan (adequacy)', dict(country='JP'), []),
    (MARK + ' Germany (EEA)', dict(country='DE'), []),
]
call('POST', f'{ROOT}/root/Transfer', {'rows': [c(recipient=n, activity=str(activity), **f) for n, f, _ in TRANSFERS]})

report = call('GET', ROOT + '?includeValidation=true')
items = report.get('validation') or []
by_record = {}
for item in items:
    details = item.get('details') or ''
    message = item.get('message') or ''
    if message.startswith('Texte anglais manquant'):   # translation warnings (rules.py), not the controls tested here
        continue
    by_record.setdefault(urllib.parse.unquote(details), []).append(message)


def messages_for(table, pk):
    # a record-level rule links to '/root/T?filter=./id=N&…', a field constraint to '/root/T/N/<field>?…'
    # the order of the query parameters varies (filter first, or includeValidation first): match the filter as a whole
    rule = re.compile(rf'/root/{table}\?(?:[^#]*&)?filter=\./id={pk}(?:&|$)')
    return [m for details, msgs in by_record.items() for m in msgs
            if rule.search(details) or f'/root/{table}/{pk}/' in details]


failures = 0
for table, field, cases in (('ProcessingActivity', 'name', ACTIVITIES), ('Purpose', 'label', PURPOSES), ('Transfer', 'recipient', TRANSFERS)):
    for name, _, expected in cases:
        pk = key(table, f"./{field}='{name}'")
        got = messages_for(table, pk)
        ok = all(any(e.lower() in m.lower() for m in got) for e in expected) and (bool(got) == bool(expected))
        failures += not ok
        print(('OK  ' if ok else 'FAIL') + f' {table} "{name[len(MARK) + 1:]}": {got or "no message"}')
for table, field, cases in (('Transfer', 'recipient', TRANSFERS), ('Purpose', 'label', PURPOSES), ('ProcessingActivity', 'name', ACTIVITIES)):
    for name, _, _ in cases:
        call('DELETE', f'{ROOT}/root/{table}/{key(table, f"./{field}=\'{name}\'")}')
print('test records deleted')
if failures and '--debug' in sys.argv:
    print(json.dumps(items, ensure_ascii=False, indent=1)[:4000])
sys.exit(1 if failures else 0)
