#!/usr/bin/env python3
"""Live test of the domains' contract (POST /ebx-privacy/rest/v1/contract, JSON-RPC 2.0).

  EBX_AUTHORIZATION='Basic …' contract_test.py

Plays the life of a B2C customer as the domain would: onboarding (subject.register, newsletter consent on text version 1,
LCB-FT hold opened with no end date), checks before a campaign (consent.check), withdrawal and new grant, end of the
relation (legalHold.end gives the hold its end date), release of the hold. Each consent change is published at once
through the Connectors flow "Privacy: consent decisions -> Kafka" (topic privacy.consent, key = the customer number). B2C person 20 is used; deletes what it created.
"""
import json, os, sys, urllib.error, urllib.parse, urllib.request

HOST = os.environ.get('EBX_URL', 'http://localhost:8080')
CONTRACT = HOST + '/ebx-privacy/rest/v1/contract'
PRIV = HOST + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/'
AUTH = os.environ['EBX_AUTHORIZATION']
DOMAIN, KEY = 'BTOC_CUSTOMERS', '20'
NEWSLETTER, ANALOGOUS = '9', '10'      # purposes of the register: consent required / legitimate interest


def http(method, url, body=None, auth=AUTH):
    data = json.dumps(body).encode() if body is not None else None
    request = urllib.request.Request(url, data=data, method=method)
    if auth:
        request.add_header('Authorization', auth)
    request.add_header('Accept', 'application/json')
    if data is not None:
        request.add_header('Content-Type', 'application/json')
    try:
        with urllib.request.urlopen(request, timeout=120) as response:
            text = response.read().decode()
            return response.status, (json.loads(text) if text.strip() else None)
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()


calls = 0


def rpc(method, params=None, auth=AUTH):
    global calls
    calls += 1
    code, answer = http('POST', CONTRACT, {'jsonrpc': '2.0', 'id': calls, 'method': method, 'params': params or {}}, auth)
    if code != 200:
        return {'http': code, 'body': answer}
    return answer


def ok(answer):
    if 'result' not in answer:
        raise SystemExit(f'unexpected error: {answer}')
    return answer['result']


failures = 0


def check(name, cond, detail=''):
    global failures
    failures += not cond
    print(('OK  ' if cond else 'FAIL') + ' ' + name + ('' if cond else '   ' + str(detail)[:600]))


def v(row, field):
    x = row.get('content', row).get(field)
    return x.get('content') if isinstance(x, dict) else x


person = {'domain': DOMAIN, 'recordKey': KEY}
if ok(rpc('subject.resolve', person))['subject']:
    raise SystemExit(f'{DOMAIN} {KEY} is already registered: choose another record')

# guards
check('no credentials: 401', rpc('subject.resolve', person, auth=None).get('http') == 401)
e = rpc('nope.nope')
check('unknown operation: METHOD_NOT_FOUND', e.get('error', {}).get('data', {}).get('type') == 'METHOD_NOT_FOUND', e)
e = rpc('consent.check', {**person, 'purpose': NEWSLETTER})
check('a record not registered: NOT_FOUND', e.get('error', {}).get('data', {}).get('type') == 'NOT_FOUND', e)
check('describe lists twenty-nine operations', len(ok(rpc('contract.describe'))['operations']) == 29)

# onboarding
r = ok(rpc('subject.register', {**person, 'residenceCountry': 'FR', 'lastContact': '2026-10-22'}))
subject = r['subject']
check('register: a new person', r['created'] is True and subject, r)
r2 = ok(rpc('subject.register', person))
check('register again: the same person', r2 == {'subject': subject, 'created': False}, r2)
c = ok(rpc('consent.check', {**person, 'purposes': [NEWSLETTER, ANALOGOUS]}))
by = {x['purpose']: x for x in c['results']}
check('before any consent: newsletter refused (NO_CONSENT)', by[NEWSLETTER]['allowed'] is False and by[NEWSLETTER]['reason'] == 'NO_CONSENT', c)
check('before any consent: analogous offers allowed (NO_CONSENT_REQUIRED)', by[ANALOGOUS]['reason'] == 'NO_CONSENT_REQUIRED', c)
g = ok(rpc('consent.record', {**person, 'purpose': NEWSLETTER, 'status': 'GRANTED', 'textVersion': '1', 'channel': 'onboarding-web',
                              'proof': 'form submission 4711'}))
check('grant recorded', g['changed'] is True and g['status'] == 'GRANTED', g)
check('grant published', g.get('publication', {}).get('published') is True, g.get('publication'))
g2 = ok(rpc('consent.record', {**person, 'purpose': NEWSLETTER, 'status': 'GRANTED', 'textVersion': '1'}))
check('the same grant again: nothing recorded', g2['changed'] is False and g2['consent'] == g['consent'], g2)
check('after the grant: newsletter allowed', ok(rpc('consent.check', {**person, 'purpose': NEWSLETTER}))['allowed'] is True)
h = ok(rpc('legalHold.put', {**person, 'reason': 'AML_KYC', 'legalReference': 'Code monétaire et financier, art. L561-12',
                             'country': 'FR', 'durationMonths': 60, 'categories': ['IDENTITY']}))
check('KYC hold opened, no end date yet', h['created'] is True and h['status'] == 'ACTIVE' and h['endDate'] is None, h)
h2 = ok(rpc('legalHold.put', {**person, 'reason': 'AML_KYC', 'durationMonths': 60}))
check('the same hold again: not duplicated', h2['created'] is False and h2['hold'] == h['hold'], h2)

# withdrawal, then a new grant
w = ok(rpc('consent.record', {**person, 'purpose': NEWSLETTER, 'status': 'WITHDRAWN', 'channel': 'unsubscribe-link'}))
check('withdrawal: the grant becomes WITHDRAWN', w['changed'] is True and w['consent'] == g['consent'] and w['status'] == 'WITHDRAWN', w)
check('withdrawal: published at once through Connectors (flow to Kafka)', w.get('publication', {}).get('published') is True, w.get('publication'))
c = ok(rpc('consent.check', {**person, 'purpose': NEWSLETTER}))
check('after the withdrawal: newsletter refused (CONSENT_WITHDRAWN)', c['allowed'] is False and c['results'][0]['reason'] == 'CONSENT_WITHDRAWN', c)
w2 = ok(rpc('consent.record', {**person, 'purpose': NEWSLETTER, 'status': 'WITHDRAWN'}))
check('withdrawing again: nothing to withdraw', w2['changed'] is False, w2)
g3 = ok(rpc('consent.record', {**person, 'purpose': NEWSLETTER, 'status': 'GRANTED', 'textVersion': '1', 'channel': 'preference-center'}))
check('a new grant: a new consent row', g3['changed'] is True and g3['consent'] != g['consent'], g3)
check('after the new grant: allowed again', ok(rpc('consent.check', {**person, 'purpose': NEWSLETTER}))['allowed'] is True)
o = ok(rpc('consent.record', {**person, 'purpose': ANALOGOUS, 'status': 'REFUSED', 'channel': 'customer-service'}))
c = ok(rpc('consent.check', {**person, 'purpose': ANALOGOUS}))
check('objection to analogous offers: refused (CONSENT_REFUSED)', c['allowed'] is False and c['results'][0]['reason'] == 'CONSENT_REFUSED', c)
e = rpc('consent.record', {**person, 'purpose': NEWSLETTER, 'status': 'GRANTED', 'textVersion': '99'})
check('an unknown text version: NOT_FOUND', e.get('error', {}).get('data', {}).get('type') == 'NOT_FOUND', e)

# end of the relation
end = ok(rpc('legalHold.end', {**person, 'relationEnd': '2026-10-22'}))
check('end of relation: the hold runs 60 months after it', [x['endDate'] for x in end['legalHolds']] == ['2031-10-22'], end)
st = ok(rpc('subject.status', {'subject': subject}))
check('status: relation end, one hold, one presence', st['relationEnd'] == '2026-10-22' and len(st['legalHolds']) == 1
      and st['presences'] == [{'domain': DOMAIN, 'recordKey': KEY}], st)
check('status: current consents (granted newsletter, refused analogous)',
      sorted((x['purpose'], x['status']) for x in st['consents'] if x['status'] in ('GRANTED', 'REFUSED')) == sorted([(NEWSLETTER, 'GRANTED'), (ANALOGOUS, 'REFUSED')]), st)
rel = ok(rpc('legalHold.release', {'hold': h['hold']}))
check('release: RELEASED', rel['status'] == 'RELEASED', rel)

# cleanup
for table in ('Consent', 'LegalHold', 'SubjectPresence'):
    _, rows = http('GET', PRIV + f'{table}?pageSize=100&filter=' + urllib.parse.quote(f"./subject='{subject}'"))
    for row in rows['rows']:
        http('DELETE', PRIV + f"{table}/{v(row, 'id')}")
http('DELETE', PRIV + f'DataSubject/{subject}')
print(f'{calls} calls; person {subject} and its rows deleted')
sys.exit(1 if failures else 0)
