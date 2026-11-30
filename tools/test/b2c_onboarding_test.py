#!/usr/bin/env python3
"""End-to-end test (and demo) of lot 5: the B2C domain goes through the contract, the marketing audience goes through
ebx-privacy.

  EBX_AUTHORIZATION='Basic …' b2c_onboarding_test.py [--keep | --clean]

What the B2C channel (portal, CRM) does at onboarding: create the customer in BtoCCustomers (Data Services), then
subject.register, consent.record for the newsletter (text version 1) and legalHold.put for the LCB-FT file. Four customers:
  A consents; B refuses; C consents then unsubscribes; D consents, then the privacy office restricts the processing.
The newsletter audience (consent.audience) must hold A only, and consent.publishAudience must send A only to the topic
marketing.newsletter (Connectors flow "B2C: newsletter audience -> Kafka", read back with the Kafka connector's peek).
Then A closes the account: legalHold.end gives the KYC hold its end date (5 years). --keep leaves the data for a demo,
--clean removes it.
"""
import json, os, sys, time, urllib.error, urllib.parse, urllib.request

HOST = os.environ.get('EBX_URL', 'http://localhost:8080')
CONTRACT = HOST + '/ebx-privacy/rest/v1/contract'
B2C = HOST + '/ebx-dataservices/rest/data/v1/BBtoCCustomers/BtoCCustomers/root/'
PRIV = HOST + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/'
CONNECTORS_MCP = HOST + '/ebx-connectors/rest/mcp'
AUTH = os.environ['EBX_AUTHORIZATION']
DOMAIN, NEWSLETTER = 'BTOC_CUSTOMERS', '9'
FLOW = 'B2C: newsletter audience -> Kafka'


def http(method, url, body=None):
    data = json.dumps(body).encode() if body is not None else None
    request = urllib.request.Request(url, data=data, method=method)
    request.add_header('Authorization', AUTH)
    request.add_header('Accept', 'application/json, text/event-stream')
    if data is not None:
        request.add_header('Content-Type', 'application/json')
    try:
        with urllib.request.urlopen(request, timeout=300) as response:
            text = response.read().decode()
            return response.status, (json.loads(text) if text.strip().startswith(('{', '[')) else text)
    except urllib.error.HTTPError as e:
        raise SystemExit(f'{method} {url} -> {e.code} {e.read().decode()[:800]}')


def rpc(method, params):
    _, answer = http('POST', CONTRACT, {'jsonrpc': '2.0', 'id': 1, 'method': method, 'params': params})
    if 'result' not in answer:
        raise SystemExit(f'{method}: {answer}')
    return answer['result']


def kafka_keys(topic):
    """Keys of the messages on a topic, read through the Kafka connector's peek (Connectors MCP endpoint)."""
    _, answer = http('POST', CONNECTORS_MCP, {'jsonrpc': '2.0', 'id': 1, 'method': 'tools/call', 'params': {
        'name': 'connectors_call', 'arguments': {'connector': 'Kafka', 'operation': 'peek', 'inputs': json.dumps({'topic': topic, 'max': '1000'})}}})
    text = ''.join(p.get('text', '') for p in answer['result']['content'])
    return [m['key'] for m in ((json.loads(text).get('document') or {}).get('messages') or [])]


failures = 0


def check(name, cond, detail=''):
    global failures
    failures += not cond
    print(('OK  ' if cond else 'FAIL') + ' ' + name + ('' if cond else '   ' + str(detail)[:600]))


def onboard(first, last, email, newsletter):
    """What the B2C channel does: create the customer, then tell ebx-privacy."""
    _, created = http('POST', B2C + 'Person?includeDetails=true', {'rows': [{'content': {'identification': {'content': {
        'household': {'content': '1'}, 'firstName': {'content': first}, 'lastName': {'content': last},
        'email': {'content': [{'content': email}]}}}}}]})
    key = created.get('rows', [created])[0]['details'].rstrip('/').split('/')[-1]
    person = {'domain': DOMAIN, 'recordKey': key}
    subject = rpc('subject.register', {**person, 'residenceCountry': 'FR', 'lastContact': time.strftime('%Y-%m-%d')})['subject']
    rpc('consent.record', {**person, 'purpose': NEWSLETTER, 'status': newsletter, 'textVersion': '1', 'channel': 'onboarding-web',
                           'proof': f'onboarding form {key}'})
    rpc('legalHold.put', {**person, 'reason': 'AML_KYC', 'legalReference': 'Code monétaire et financier, art. L561-12', 'country': 'FR',
                          'durationMonths': 60, 'categories': ['IDENTITY']})
    return key, subject


def v(row, field):
    x = row['content'].get(field)
    return x.get('content') if isinstance(x, dict) else x


def cleanup():
    """Every customer named Lot5Demo, with its person and rows in the register (also what an interrupted run left)."""
    _, rows = http('GET', B2C + 'Person?pageSize=200&filter=' + urllib.parse.quote("./identification/lastName='Lot5Demo'"))
    for row in rows['rows']:
        key = str(row['content']['identification']['content']['id']['content'])
        _, presences = http('GET', PRIV + 'SubjectPresence?pageSize=10&filter=' + urllib.parse.quote(f"./domain='{DOMAIN}' and ./recordKey='{key}'"))
        for subject in {v(p, 'subject') for p in presences['rows']}:
            for table in ('Consent', 'LegalHold', 'SubjectPresence'):
                _, found = http('GET', PRIV + f'{table}?pageSize=100&filter=' + urllib.parse.quote(f"./subject='{subject}'"))
                for r in found['rows']:
                    http('DELETE', PRIV + f"{table}/{v(r, 'id')}")
            http('DELETE', PRIV + f'DataSubject/{subject}')
        http('DELETE', B2C + f'Person/{key}')
    print(f"{len(rows['rows'])} Lot5Demo customers deleted with their persons, consents and holds (Kafka messages stay on their topics)")


if '--clean' in sys.argv:
    cleanup()
    sys.exit(0)
keys, subjects = {}, {}
for name, first, newsletter in (('A', 'Alice', 'GRANTED'), ('B', 'Bruno', 'REFUSED'), ('C', 'Chloé', 'GRANTED'), ('D', 'David', 'GRANTED')):
    keys[name], subjects[name] = onboard(first, 'Lot5Demo', f'{first.lower()}.lot5demo@example.org', newsletter)
print('   customers:', keys)
check('onboarding: four persons registered, each with its KYC hold',
      all(len(rpc('subject.status', {'subject': s})['legalHolds']) == 1 for s in subjects.values()))

# C unsubscribes (link in a message); the office restricts D's processing (a RESTRICTION request it granted)
w = rpc('consent.record', {'domain': DOMAIN, 'recordKey': keys['C'], 'purpose': NEWSLETTER, 'status': 'WITHDRAWN', 'channel': 'unsubscribe-link'})
check('C unsubscribes: the withdrawal is published to privacy.consent', w['publication'].get('published') is True, w['publication'])
http('PUT', PRIV + f"DataSubject/{subjects['D']}", {'content': {'status': {'content': 'RESTRICTED'}}})

audience = rpc('consent.audience', {'domain': DOMAIN, 'purpose': NEWSLETTER})
reason = {e['recordKey']: e['reason'] for e in audience['excluded']}
check('audience: A only among the four', [k for k in keys.values() if k in audience['allowed']] == [keys['A']], audience['allowed'])
check('audience: B excluded for its refusal', reason.get(keys['B']) == 'CONSENT_REFUSED', reason.get(keys['B']))
check('audience: C excluded for its withdrawal', reason.get(keys['C']) == 'CONSENT_WITHDRAWN', reason.get(keys['C']))
check('audience: D excluded as restricted', reason.get(keys['D']) == 'PERSON_RESTRICTED', reason.get(keys['D']))

before = kafka_keys('marketing.newsletter')
sent = rpc('consent.publishAudience', {'domain': DOMAIN, 'purpose': NEWSLETTER, 'flow': FLOW})
check('campaign: sent through Connectors, as many as allowed', sent.get('sent') is True and sent.get('ok') == audience['allowedCount'], sent)
after = kafka_keys('marketing.newsletter')
new = after[len(before):]
check('Kafka marketing.newsletter: A received', keys['A'] in new, new)
check('Kafka marketing.newsletter: neither B, C nor D', not any(keys[n] in new for n in 'BCD'), new)

# A closes the account: the KYC file is kept five years after the end of the relation
end = rpc('legalHold.end', {'domain': DOMAIN, 'recordKey': keys['A'], 'relationEnd': '2026-10-22'})
check('A closes the account: KYC hold until 2031-10-22', [h['endDate'] for h in end['legalHolds']] == ['2031-10-22'], end)

if '--keep' not in sys.argv:
    cleanup()
sys.exit(1 if failures else 0)
