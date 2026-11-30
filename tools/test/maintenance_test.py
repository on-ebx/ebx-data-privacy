#!/usr/bin/env python3
"""Live test of lot 7b: what ebx-privacy does on its own (contract maintenance.run = the scheduled task's work).

  EBX_AUTHORIZATION='Basic …' maintenance_test.py

holds      a person partially anonymized, kept by a hold that ended yesterday: the hold becomes ENDED and a follow-up
           erasure request (channel HOLD_END) is opened and launched in the workflow; a second run opens no other one;
retention  a request answered seven years ago loses the requester's identity and its candidates, with a note; one
           answered last month keeps them;
breaches   a notification whose deadline passed while it waited becomes OVERDUE;
orders     sends what waits and reads the acknowledgements, without error.
Deletes what it created and terminates the workflow it launched.
"""
import datetime, json, os, sys, time, urllib.error, urllib.parse, urllib.request

HOST = os.environ.get('EBX_URL', 'http://localhost:8080')
CONTRACT = HOST + '/ebx-privacy/rest/v1/contract'
PRIV = HOST + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/'
B2C = HOST + '/ebx-dataservices/rest/data/v1/BBtoCCustomers/BtoCCustomers/root/'
WF = HOST + '/ebx-dataservices/rest/workflow/v1/'
AUTH = os.environ['EBX_AUTHORIZATION']
RUN = time.strftime('%H%M%S')


def call(method, url, body=None, ok_codes=()):
    data = json.dumps(body).encode() if body is not None else (b'{}' if method == 'POST' else None)
    request = urllib.request.Request(url, data=data, method=method)
    request.add_header('Authorization', AUTH)
    request.add_header('Accept', 'application/json')
    if data is not None:
        request.add_header('Content-Type', 'application/json')
    try:
        with urllib.request.urlopen(request, timeout=300) as response:
            text = response.read().decode()
            return json.loads(text) if text.strip() else None
    except urllib.error.HTTPError as e:
        if e.code in ok_codes:
            return None
        raise SystemExit(f'{method} {url} -> {e.code} {e.read().decode()[:1500]}')


def rpc(method, params):
    answer = call('POST', CONTRACT, {'jsonrpc': '2.0', 'id': 1, 'method': method, 'params': params})
    if 'result' not in answer:
        raise SystemExit(f'{method}: {answer}')
    return answer['result']


def c(value):
    return {'content': value}


def v(row, field):
    x = row.get('content', row).get(field)
    return x.get('content') if isinstance(x, dict) else x


def stamp(d):
    return d.replace(microsecond=0).isoformat() + '.000'


failures = 0


def check(name, cond, detail=''):
    global failures
    failures += not cond
    print(('OK  ' if cond else 'FAIL') + ' ' + name + ('' if cond else '   ' + str(detail)[:800]))


now = datetime.datetime.now()
created = {'requests': [], 'breach': None}

# ---------------------------------------------------------------- holds
customer = (lambda r: (r.get('rows', [r])[0])['details'].rstrip('/').split('/')[-1])(call('POST', B2C + 'Person?includeDetails=true', {'rows': [{'content': {
    'identification': c({'household': c('1'), 'lastName': c('Maintenance' + RUN), 'firstName': c('Test')})}}]}))
subject = rpc('subject.register', {'domain': 'BTOC_CUSTOMERS', 'recordKey': customer, 'residenceCountry': 'FR'})['subject']
call('PUT', PRIV + f'DataSubject/{subject}', {'content': {'status': c('PARTIALLY_ANONYMIZED')}})
hold = rpc('legalHold.put', {'subject': subject, 'reason': 'AML_KYC', 'legalReference': 'test'})['hold']
call('PUT', PRIV + f'LegalHold/{hold}', {'content': {'endDate': c((now - datetime.timedelta(days=1)).date().isoformat())}})
first = rpc('maintenance.run', {'steps': ['holds']})['holds']
follow = [f for f in first.get('followUps', []) if f['subject'] == subject]
check('holds: the ended hold is ENDED', v(call('GET', PRIV + f'LegalHold/{hold}')['content'], 'status') == 'ENDED')
check('holds: a follow-up erasure request is opened for the person', len(follow) == 1 and follow[0].get('request'), first)
if follow:
    created['requests'].append(follow[0]['request'])
    req = call('GET', PRIV + f"DataSubjectRequest/{follow[0]['request']}")['content']
    check('holds: the request is an ERASURE of channel HOLD_END, explained', v(req, 'requestType') == 'ERASURE' and v(req, 'channel') == 'HOLD_END'
          and 'Follow-up of the partial erasure: the legal hold "AML/CFT (KYC)" ended' in (v(req, 'internalNotes') or ''), req)
    check('holds: launched in the workflow (a person checks it)', bool(follow[0].get('workflow')), follow[0])
second = rpc('maintenance.run', {'steps': ['holds']})['holds']
check('holds: a second run opens no other request', not [f for f in second.get('followUps', []) if f['subject'] == subject], second)

# ---------------------------------------------------------------- retention
def answered_request(months_ago):
    received = now - datetime.timedelta(days=30 * months_ago + 20)
    call('POST', PRIV + 'DataSubjectRequest', {'rows': [{'content': {'requestType': c('ACCESS'), 'channel': c('TEST-MAINT-' + RUN),
        'receivedAt': c(stamp(received)), 'respondedAt': c(stamp(received + datetime.timedelta(days=20))), 'status': c('ANSWERED'),
        'decision': c('FULL'), 'requesterLastName': c('Ancien'), 'requesterFirstName': c('Demandeur'), 'requesterEmail': c('ancien@example.org')}}]})
    rows = call('GET', PRIV + 'DataSubjectRequest?pageSize=20&filter=' + urllib.parse.quote(f"./channel='TEST-MAINT-{RUN}'"))['rows']
    rid = str(max(v(r, 'id') for r in rows if str(v(r, 'id')) not in created['requests']))
    created['requests'].append(rid)
    call('POST', PRIV + 'MatchCandidate', {'rows': [{'content': {'request': c(rid), 'domain': c('BTOC_CUSTOMERS'), 'recordKey': c('1'), 'confidence': c('PROBABLE')}}]})
    return rid


old, recent = answered_request(84), answered_request(1)
ret = rpc('maintenance.run', {'steps': ['retention'], 'retentionMonths': 60})['retention']
o, r = call('GET', PRIV + f'DataSubjectRequest/{old}')['content'], call('GET', PRIV + f'DataSubjectRequest/{recent}')['content']
check('retention: the 7-year-old request loses the requester\'s identity', not v(o, 'requesterLastName') and not v(o, 'requesterEmail')
      and 'purgée' in (v(o, 'internalNotes') or ''), o)
check('retention: its candidates are deleted', not call('GET', PRIV + 'MatchCandidate?pageSize=5&filter=' + urllib.parse.quote(f"./request='{old}'"))['rows'])
check('retention: the request itself stays (dates, decision)', v(o, 'decision') == 'FULL' and v(o, 'receivedAt'))
check('retention: last month\'s request is untouched', v(r, 'requesterLastName') == 'Ancien' and
      call('GET', PRIV + 'MatchCandidate?pageSize=5&filter=' + urllib.parse.quote(f"./request='{recent}'"))['rows'], r)
check('retention: the run reports what it did', ret.get('requestsPurged', 0) >= 1, ret)

# ---------------------------------------------------------------- breaches
call('POST', PRIV + 'DataBreach', {'rows': [{'content': {'title': c('Test maintenance ' + RUN), 'discoveredAt': c(stamp(now - datetime.timedelta(hours=1))),
    'riskLevel': c('RISK'), 'breachType': c('AVAILABILITY')}}]})
created['breach'] = breach = str(v(call('GET', PRIV + 'DataBreach?pageSize=5&filter=' + urllib.parse.quote(f"./title='Test maintenance {RUN}'"))['rows'][0], 'id'))
call('POST', PRIV + 'BreachScope', {'rows': [{'content': {'breach': c(breach), 'country': c('GB'), 'persons': c(10)}}]})
uk = [l for l in rpc('breach.plan', {'breach': breach})['calendar'] if l['regulation'] == 'UK_GDPR'][0]
check('breaches: planned TO_NOTIFY (72 h)', uk['status'] == 'TO_NOTIFY', uk)
call('PUT', PRIV + f"BreachNotification/{uk['notification']}", {'content': {'dueAt': c(stamp(now - datetime.timedelta(minutes=5)))}})
swept = rpc('maintenance.run', {'steps': ['breaches']})['breaches']
check('breaches: past its deadline and not sent, it becomes OVERDUE', any(l['notification'] == uk['notification'] and l['status'] == 'OVERDUE' for l in swept['overdue']), swept)

# ---------------------------------------------------------------- orders
orders = rpc('maintenance.run', {'steps': ['orders']})['orders']
check('orders: the step runs (orders and acknowledgements)', 'error' not in orders and 'acknowledgements' in orders, orders)

# ---------------------------------------------------------------- cleanup
wfs = call('GET', WF + 'publications/PrivacyRequest/workflows?pageSize=500') or {}
for w in wfs.get('rows', []):
    if any(e.get('name') == 'requestId' and e.get('value') in created['requests'] for e in (w.get('dataContext') or {}).get('entries', [])):
        call('POST', WF + f"workflows/{urllib.parse.quote(w['key'], safe='')}/actions/terminate", ok_codes=(400, 404, 409))
for rid in created['requests']:
    for t in ('MatchCandidate', 'RequestExecution'):
        for row in call('GET', PRIV + f'{t}?pageSize=50&filter=' + urllib.parse.quote(f"./request='{rid}'"))['rows']:
            call('DELETE', PRIV + f"{t}/{v(row, 'id')}")
    call('DELETE', PRIV + f'DataSubjectRequest/{rid}')
for t in ('LegalHold', 'SubjectPresence', 'Consent'):
    for row in call('GET', PRIV + f'{t}?pageSize=50&filter=' + urllib.parse.quote(f"./subject='{subject}'"))['rows']:
        call('DELETE', PRIV + f"{t}/{v(row, 'id')}")
call('DELETE', PRIV + f'DataSubject/{subject}')
call('DELETE', B2C + f'Person/{customer}')
for t in ('BreachNotification', 'BreachScope'):
    for row in call('GET', PRIV + f'{t}?pageSize=50&filter=' + urllib.parse.quote(f"./breach='{breach}'"))['rows']:
        call('DELETE', PRIV + f"{t}/{v(row, 'id')}")
call('DELETE', PRIV + f'DataBreach/{breach}')
print('test data deleted, workflow terminated')
sys.exit(1 if failures else 0)
