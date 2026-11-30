#!/usr/bin/env python3
"""Live test of the hardening: what each role reads, writes and may call (test accounts of tools/security/test_users.py).

  EBX_AUTHORIZATION='Basic …' roles_test.py

Data (the model's permissions extension, Data Services as each account):
  requests      read by the DPO, lawyer, agent and auditor; written by the DPO, lawyer and agent; the auditor cannot write
  breaches      hidden from the agent; read by the auditor; written by the DPO and the lawyer
  consents      written by the DPO only
  the channel's technical account reads nothing directly
Actions (PrivacyRoles, through the contract): breaches computed by the DPO and the lawyer, read by the auditor; reports for
the DPO, lawyer and auditor; maintenance for the DPO; the domains' operations for the DPO and the channel; a request opened
by the channel's account. Writes are no-ops (a field written back with its own value); the request it opens is removed.
"""
import time, base64, json, os, sys, urllib.error, urllib.parse, urllib.request

HOST = os.environ.get('EBX_URL', 'http://localhost:8080')
PRIV = HOST + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/'
WF = HOST + '/ebx-dataservices/rest/workflow/v1/'
ADMIN = os.environ['EBX_AUTHORIZATION']
CREDS = json.load(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'security', '.test-users.json')))


def auth(login):
    return ADMIN if login == 'admin' else 'Basic ' + base64.b64encode(f'{login}:{CREDS[login]}'.encode()).decode()


def call(login, method, url, body=None):
    data = json.dumps(body).encode() if body is not None else (b'{}' if method == 'POST' else None)
    request = urllib.request.Request(url, data=data, method=method)
    request.add_header('Authorization', auth(login))
    request.add_header('Accept', 'application/json')
    if data is not None:
        request.add_header('Content-Type', 'application/json')
    try:
        with urllib.request.urlopen(request, timeout=120) as response:
            text = response.read().decode()
            return response.status, (json.loads(text) if text.strip() else None)
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()[:300]


def rpc(login, method, params):
    code, answer = call(login, 'POST', HOST + '/ebx-privacy/rest/v1/contract', {'jsonrpc': '2.0', 'id': 1, 'method': method, 'params': params})
    if code != 200:
        return code
    return answer.get('error', {}).get('data', {}).get('type') or 'OK'


failures = 0


def check(name, cond, detail=''):
    global failures
    failures += not cond
    print(('OK  ' if cond else 'FAIL') + ' ' + name + ('' if cond else '   ' + str(detail)[:500]))


def first(table, field):
    code, page = call('admin', 'GET', PRIV + f'{table}?pageSize=3')
    row = page['rows'][0]['content']
    key = row['id']['content']
    value = (row.get(field) or {}).get('content')
    return key, value


USERS = ['privacy.dpo', 'privacy.legal', 'privacy.agent', 'privacy.auditor', 'privacy.intake']
READ = {   # table: who reads it
    'DataSubjectRequest': {'privacy.dpo', 'privacy.legal', 'privacy.agent', 'privacy.auditor'},
    'DataBreach': {'privacy.dpo', 'privacy.legal', 'privacy.auditor'},
    'Consent': {'privacy.dpo', 'privacy.legal', 'privacy.agent', 'privacy.auditor'},
}
WRITE = {   # table: (field written back with its own value, who may write)
    'DataSubjectRequest': ('internalNotes', {'privacy.dpo', 'privacy.legal', 'privacy.agent'}),
    'DataBreach': ('measures', {'privacy.dpo', 'privacy.legal'}),
    'Consent': ('channel', {'privacy.dpo'}),
}
for table, readers in READ.items():
    seen = {u for u in USERS if call(u, 'GET', PRIV + f'{table}?pageSize=3')[0] == 200}
    check(f'{table}: read by {sorted(readers)} only', seen == readers, sorted(seen))
for table, (field, writers) in WRITE.items():
    key, value = first(table, field)
    allowed = set()
    for u in USERS:
        code, _ = call(u, 'PUT', PRIV + f'{table}/{key}', {'content': {field: {'content': value}}})
        if code in (200, 204):
            allowed.add(u)
    check(f'{table}: written by {sorted(writers)} only', allowed == writers, sorted(allowed))

MATRIX = {   # operation, params: who gets OK (FORBIDDEN otherwise)
    ('breach.plan', 'breach'): {'privacy.dpo', 'privacy.legal'},
    ('breach.calendar', 'breach'): {'privacy.dpo', 'privacy.legal', 'privacy.auditor'},
    ('reports.dashboard', None): {'privacy.dpo', 'privacy.legal', 'privacy.auditor'},
    ('maintenance.run', 'steps'): {'privacy.dpo'},
    ('subject.resolve', 'subject'): {'privacy.dpo', 'privacy.intake'},
}
breach = str(call('admin', 'GET', PRIV + 'DataBreach?pageSize=3')[1]['rows'][0]['content']['id']['content'])
params = {'breach': {'breach': breach}, 'steps': {'steps': ['breaches']}, 'subject': {'domain': 'BTOC_CUSTOMERS', 'recordKey': '1'}, None: {}}
for (method, kind), allowed in MATRIX.items():
    answers = {u: rpc(u, method, params[kind]) for u in USERS}
    got = {u for u, a in answers.items() if a == 'OK'}
    refused = all(a == 'FORBIDDEN' for u, a in answers.items() if u not in allowed)
    check(f'contract {method}: {sorted(allowed)} only, the others FORBIDDEN', got == allowed and refused, answers)

# the channel's technical account opens a request (writes with all privileges once allowed), the auditor cannot
code, opened = call('privacy.intake', 'POST', HOST + '/ebx-privacy/rest/v1/requests', {'type': 'ACCESS', 'channel': 'TEST-ROLES',
                    'person': {'lastName': 'Liddell', 'firstName': 'Bette'}})
check('the channel account opens a request through the intake endpoint', code == 201, (code, opened))
code, _ = call('privacy.auditor', 'POST', HOST + '/ebx-privacy/rest/v1/requests', {'type': 'ACCESS', 'channel': 'TEST-ROLES',
               'person': {'lastName': 'Liddell'}})
check('the auditor cannot open a request (403)', code == 403, code)
if isinstance(opened, dict) and opened.get('request'):
    rid = opened['request']
    wfs = call('admin', 'GET', WF + 'publications/PrivacyRequest/workflows?pageSize=500')[1] or {}
    time.sleep(3)   # a workflow terminated while its first token still runs leaves an orphan work item (RC4 product bug)
    for w in wfs.get('rows', []):
        if any(e.get('name') == 'requestId' and e.get('value') == rid for e in (w.get('dataContext') or {}).get('entries', [])):
            call('admin', 'POST', WF + f"workflows/{urllib.parse.quote(w['key'], safe='')}/actions/terminate")
    for row in call('admin', 'GET', PRIV + 'MatchCandidate?pageSize=50&filter=' + urllib.parse.quote(f"./request='{rid}'"))[1]['rows']:
        call('admin', 'DELETE', PRIV + f"MatchCandidate/{row['content']['id']['content']}")
    call('admin', 'DELETE', PRIV + f'DataSubjectRequest/{rid}')
sys.exit(1 if failures else 0)
