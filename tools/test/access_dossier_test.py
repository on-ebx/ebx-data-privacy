#!/usr/bin/env python3
"""Live test of the access dossier (POST /ebx-privacy/rest/v1/requests/{id}/access-dossier).

  EBX_AUTHORIZATION='Basic …' access_dossier_test.py [--keep]

Registers person 1 of BtoCCustomers as a DataSubject (id TEST-ACCESS-1, residence FR), adds a consent and a system
reference, opens an ACCESS request, builds the dossier, checks what it must contain, saves it into the request and
reads it back. Deletes everything it created unless --keep (then prints the request id).
"""
import json, os, sys, urllib.error, urllib.parse, urllib.request

HOST = os.environ.get('EBX_URL', 'http://localhost:8080')
ROOT = HOST + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/'
AUTH = os.environ['EBX_AUTHORIZATION']
PID = 'TEST-ACCESS-1'


def call(method, url, body=None, raw=False):
    request = urllib.request.Request(url, data=json.dumps(body).encode() if body is not None else (b'' if method == 'POST' else None), method=method)
    request.add_header('Authorization', AUTH)
    request.add_header('Accept', 'application/json')
    if body is not None:
        request.add_header('Content-Type', 'application/json')
    try:
        with urllib.request.urlopen(request, timeout=120) as response:
            text = response.read().decode()
            return json.loads(text) if text.strip() else None
    except urllib.error.HTTPError as e:
        raise SystemExit(f'{method} {url} -> {e.code} {e.read().decode()[:1500]}')


def rows(table, predicate):
    return call('GET', ROOT + table + '?pageSize=50&filter=' + urllib.parse.quote(predicate))['rows']


failures = 0


def check(name, ok, detail=''):
    global failures
    failures += not ok
    print(('OK  ' if ok else 'FAIL') + ' ' + name + ('' if ok else '   ' + detail))


purpose = rows('Purpose', "./activity='10'")[0]['content']['id']['content']
call('POST', ROOT + 'DataSubject', {'rows': [{'content': {
    'id': {'content': PID}, 'domain': {'content': 'BTOC_CUSTOMERS'}, 'goldenKey': {'content': '1'},
    'residenceCountry': {'content': 'FR'}, 'category': {'content': 'CUSTOMER'}}}]})
call('POST', ROOT + 'Consent', {'rows': [{'content': {
    'subject': {'content': PID}, 'purpose': {'content': str(purpose)}, 'status': {'content': 'GRANTED'},
    'givenAt': {'content': '2026-03-02T10:15:00.000'}, 'channel': {'content': 'web'}}}]})
call('POST', ROOT + 'SystemReference', {'rows': [{'content': {
    'subject': {'content': PID}, 'system': {'content': 'Salesforce'}, 'objectName': {'content': 'Contact'},
    'externalKey': {'content': '003TEST000001'}, 'status': {'content': 'AVAILABLE'}}}]})
call('POST', ROOT + 'DataSubjectRequest', {'rows': [{'content': {
    'requestType': {'content': 'ACCESS'}, 'channel': {'content': 'TEST-ACCESS'}, 'subject': {'content': PID},
    'receivedAt': {'content': '2026-10-20T09:00:00.000'}, 'identityVerifiedAt': {'content': '2026-10-20T09:00:00.000'}}}]})
request = rows('DataSubjectRequest', "./channel='TEST-ACCESS'")[0]['content']
rid = request['id']['content']

dossier = call('POST', f'{HOST}/ebx-privacy/rest/v1/requests/{rid}/access-dossier')
text = dossier['text']
print(text)
titles = [s['title'] for s in dossier['sections']]
check('seven sections', len(titles) == 7, str(titles))
check('regulation taken from the person', 'Règlement' in text or 'GDPR' in text or 'RGPD' in text)
check('identity from BtoCCustomers', 'Liddell' in text and 'Bette' in text)
check('bank details (IBAN) listed', 'DO21233291485485781609360883' in text)
check('purposes with legal basis', 'base légale' in text)
check('retention given', 'conservation' in text)
check('consent listed', 'donné le 02/03/2026' in text)
check('system reference listed', '003TEST000001' in text)
check('authority of the country of residence (CNIL)', "Commission nationale de l'informatique et des libertés · https://www.cnil.fr" in text)

call('POST', f'{HOST}/ebx-privacy/rest/v1/requests/{rid}/access-dossier?save=true')
saved = call('GET', ROOT + f'DataSubjectRequest/{rid}')['content']
check('answer saved into the request', (saved.get('responseToSubject') or {}).get('content') == text)
check('decision FULL', (saved.get('decision') or {}).get('content') == 'FULL')

if '--keep' in sys.argv:
    print('kept: request', rid)
else:
    call('DELETE', ROOT + f'DataSubjectRequest/{rid}')
    for t in ('Consent', 'SystemReference'):
        for r in rows(t, f"./subject='{PID}'"):
            call('DELETE', ROOT + f"{t}/{r['content']['id']['content']}")
    call('DELETE', ROOT + 'DataSubject/' + PID)
    print('test records deleted')
sys.exit(1 if failures else 0)
