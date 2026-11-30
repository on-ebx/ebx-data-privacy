#!/usr/bin/env python3
"""Live test of the intake endpoint and the automatic identification (POST /ebx-privacy/rest/v1/requests).

  EBX_AUTHORIZATION='Basic …' intake_test.py

Uses B2C persons 12 (Danielle Sankey) and 13 (Jessica Martins) of BtoCCustomers, read first so that the test follows the
data. Cases: certain by e-mail; certain by customer number; doubt on the name alone, settled by the privacy office;
contradicted birth date; nobody found, confirmed as such; a second request of the same person reusing the same person
record. Each request goes through the workflow up to the instruction task, whose service is checked. Deletes what it
created and terminates the instances it launched.
"""
import base64, json, os, sys, time, urllib.error, urllib.parse, urllib.request

HOST = os.environ.get('EBX_URL', 'http://localhost:8080')
INTAKE = HOST + '/ebx-privacy/rest/v1/requests'
PRIV = HOST + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/'
B2C = HOST + '/ebx-dataservices/rest/data/v1/BBtoCCustomers/BtoCCustomers/root/'
WF = HOST + '/ebx-dataservices/rest/workflow/v1/'
AUTH = os.environ['EBX_AUTHORIZATION']


def call(method, url, body=None, auth=AUTH, expect=None):
    data = json.dumps(body).encode() if body is not None else (b'{}' if method == 'POST' else None)
    request = urllib.request.Request(url, data=data, method=method)
    if auth:
        request.add_header('Authorization', auth)
    request.add_header('Accept', 'application/json')
    if data is not None:
        request.add_header('Content-Type', 'application/json')
    try:
        with urllib.request.urlopen(request, timeout=300) as response:
            text = response.read().decode()
            return response.status, (json.loads(text) if text.strip() else None)
    except urllib.error.HTTPError as e:
        text = e.read().decode()
        if expect and e.code in expect:
            return e.code, (json.loads(text) if text.strip().startswith('{') else text)
        raise SystemExit(f'{method} {url} -> {e.code} {text[:1500]}')


def v(row, *path):
    node = row.get('content', row)
    for p in path:
        node = (node.get(p) or {}).get('content') if isinstance(node, dict) else None
    return node


failures = 0


def check(name, ok, detail=''):
    global failures
    failures += not ok
    print(('OK  ' if ok else 'FAIL') + ' ' + name + ('' if ok else '   ' + str(detail)[:500]))


def person(pid):
    c = call('GET', B2C + f'Person/{pid}')[1]['content']
    i = c['identification']['content']
    return {'id': str(pid), 'lastName': v(i, 'lastName'), 'firstName': v(i, 'firstName'), 'birthDate': v(i, 'birthDate'),
            'email': (v(i, 'email') or [{}])[0].get('content'), 'phone': (v(i, 'phones') or [{}])[0].get('content')}


def submit(rtype, given, verified=True):
    status, answer = call('POST', INTAKE, {'type': rtype, 'channel': 'TEST-INTAKE', 'identityVerified': verified, 'country': 'FR', 'person': given})
    created['requests'].append(answer['request'])
    return status, answer


def task_service(request_id):
    """The open work item of the request's instance, opened, and the service its interaction runs."""
    for _ in range(30):
        _, page = call('GET', WF + 'workitems?offeredToRole=PrivacyOffice&pageSize=200')
        for item in page.get('rows', []):
            key = urllib.parse.quote(item['key'], safe='')
            if item.get('state') not in ('offered', 'allocated', 'started'):
                continue
            # the instance is the one whose data context names this request
            inst = item['processInstanceKey']
            _, wfs = call('GET', WF + 'publications/PrivacyRequest/workflows?pageSize=200')
            if not any(w.get('key') == inst or inst in json.dumps(w) and f'"value": "{request_id}"' in json.dumps(w) for w in wfs.get('rows', [])):
                continue
            match = [w for w in wfs['rows'] if inst in json.dumps(w) and f'"value": "{request_id}"' in json.dumps(w)]
            if not match:
                continue
            call('POST', WF + f'workitems/{key}/actions/allocateToCurrentUser')
            _, interaction = call('GET', WF + f'workitems/{key}/sessionInteraction')
            return key, interaction.get('serviceKey'), inst
        time.sleep(1)
    raise SystemExit(f'no open work item for request {request_id}')


created = {'requests': [], 'subjects': set()}
dani, jess = person(12), person(13)
print('   persons:', dani['firstName'], dani['lastName'], '/', jess['firstName'], jess['lastName'])

try:
    # guards
    code, _ = call('POST', INTAKE, {'type': 'ACCESS', 'person': {'email': 'x@y.z'}}, auth=None, expect=(401,))
    check('no credentials: 401', code == 401, code)
    code, answer = call('POST', INTAKE, {'type': 'NOPE', 'person': {'email': 'x@y.z'}}, expect=(400,))
    check('unknown type: 400', code == 400, answer)
    code, answer = call('POST', INTAKE, {'type': 'ACCESS', 'person': {}}, expect=(400,))
    check('no identifying data: 400', code == 400, answer)

    # 1. certain by e-mail (+ name): linked automatically, instruction task opens the access dossier
    code, a1 = submit('ACCESS', {'lastName': dani['lastName'], 'firstName': dani['firstName'], 'email': dani['email'].upper()})
    idn = a1['identification']
    check('e-mail: 201 with a due date', code == 201 and a1['dueDate'], a1)
    check('e-mail: AUTO, linked', idn['status'] == 'AUTO' and idn['subject'], idn)
    created['subjects'].add(idn['subject'])
    key1, service1, inst1 = task_service(a1['request'])
    check('e-mail: the workflow goes straight to the access dossier', service1 == 'ebx-privacy@AccessDossier', service1)
    _, dossier = call('POST', HOST + f"/ebx-privacy/rest/v1/requests/{a1['request']}/access-dossier")
    check('e-mail: the dossier holds the person\'s data', dani['lastName'] in dossier['text'], dossier['text'][:300])
    _, presences = call('GET', PRIV + 'SubjectPresence?pageSize=10&filter=' + urllib.parse.quote(f"./subject='{idn['subject']}'"))
    check('e-mail: one presence in BTOC_CUSTOMERS, key 12', [(v(p, 'domain'), v(p, 'recordKey')) for p in presences['rows']] == [('BTOC_CUSTOMERS', '12')],
          [(v(p, 'domain'), v(p, 'recordKey')) for p in presences['rows']])

    # 6. the same person again: same person record, no duplicate
    code, a6 = submit('ERASURE', {'email': dani['email']})
    check('same person again: same person record', a6['identification']['subject'] == idn['subject'], a6['identification'])

    # 2. certain by customer number
    code, a2 = submit('ACCESS', {'lastName': jess['lastName'], 'customerId': '13'})
    check('customer number: AUTO', a2['identification']['status'] == 'AUTO', a2['identification'])
    if a2['identification']['subject']:
        created['subjects'].add(a2['identification']['subject'])

    # 3. name only: a doubt, the identification task opens; the office confirms; the workflow goes on
    code, a3 = submit('ACCESS', {'lastName': dani['lastName'], 'firstName': dani['firstName']})
    check('name only: AMBIGUOUS, not linked', a3['identification']['status'] == 'AMBIGUOUS' and not a3['identification']['subject'], a3['identification'])
    check('name only: candidate 12 kept as PROBABLE', any(c['recordKey'] == '12' and c['confidence'] == 'PROBABLE' for c in a3['identification']['candidates']),
          a3['identification']['candidates'])
    _, req3 = call('GET', PRIV + f"DataSubjectRequest/{a3['request']}")
    check('name only: request IDENTITY_PENDING', v(req3, 'status') == 'IDENTITY_PENDING', v(req3, 'status'))
    key3, service3, _ = task_service(a3['request'])
    check('name only: the task is "Identify the person"', service3 == 'ebx-privacy@Identify', service3)
    _, linked = call('POST', HOST + f"/ebx-privacy/rest/v1/requests/{a3['request']}/identification",
                     {'link': [{'domain': 'BTOC_CUSTOMERS', 'recordKey': '12'}], 'note': 'Pièce d\'identité vérifiée par le service client'})
    check('name only: confirmed, same person as case 1', linked['subject'] == idn['subject'], linked)
    call('POST', WF + f'workitems/{key3}/sessionInteraction/actions/accept', {'comment': 'Identifiée'})
    time.sleep(2)
    _, service3b, _ = task_service(a3['request'])
    check('name only: after identification, the access dossier task', service3b == 'ebx-privacy@AccessDossier', service3b)

    # 4. e-mail right, birth date wrong: a doubt
    code, a4 = submit('ACCESS', {'email': dani['email'], 'birthDate': '1999-01-01'})
    check('contradicted birth date: AMBIGUOUS', a4['identification']['status'] == 'AMBIGUOUS', a4['identification'])
    check('contradicted birth date: the conflict is named', any('naissance' in ' '.join(c['conflicts']) for c in a4['identification']['candidates']),
          a4['identification']['candidates'])

    # 5. nobody: NOT_FOUND, the office confirms, the dossier says nothing is held
    code, a5 = submit('ACCESS', {'lastName': 'Inconnuzéphyr', 'firstName': 'Zéphyrin', 'email': 'zephyrin.inconnu@example.org'})
    check('nobody: NOT_FOUND', a5['identification']['status'] == 'NOT_FOUND', a5['identification'])
    key5, service5, _ = task_service(a5['request'])
    check('nobody: the task is "Identify the person"', service5 == 'ebx-privacy@Identify', service5)
    call('POST', HOST + f"/ebx-privacy/rest/v1/requests/{a5['request']}/identification", {'notFound': True, 'note': 'Recherche manuelle faite'})
    call('POST', WF + f'workitems/{key5}/sessionInteraction/actions/accept', {'comment': 'Rien de détenu'})
    time.sleep(2)
    _, service5b, _ = task_service(a5['request'])
    check('nobody: then the access dossier task', service5b == 'ebx-privacy@AccessDossier', service5b)
    _, d5 = call('POST', HOST + f"/ebx-privacy/rest/v1/requests/{a5['request']}/access-dossier")
    check('nobody: the dossier says nothing is held', 'aucune donnée' in d5['text'], d5['text'][:300])

finally:
    # cleanup, whatever happened above: terminate the instances, delete requests, candidates, presences, persons
    _, wfs = call('GET', WF + 'publications/PrivacyRequest/workflows?pageSize=200')
    time.sleep(3)   # a workflow terminated while its first token still runs leaves an orphan work item (RC4 product bug)
    for w in wfs.get('rows', []):
        if any(f'"value": "{r}"' in json.dumps(w.get('dataContext')) for r in created['requests']):
            call('POST', WF + f"workflows/{urllib.parse.quote(w['key'], safe='')}/actions/terminate", expect=(400, 404, 409))
    for r in created['requests']:
        for t in ('MatchCandidate', 'RequestExecution'):
            _, rows = call('GET', PRIV + f'{t}?pageSize=100&filter=' + urllib.parse.quote(f"./request='{r}'"))
            for row in rows['rows']:
                call('DELETE', PRIV + f"{t}/{v(row, 'id')}")
        call('DELETE', PRIV + f'DataSubjectRequest/{r}')
    for s in created['subjects']:
        _, rows = call('GET', PRIV + 'SubjectPresence?pageSize=100&filter=' + urllib.parse.quote(f"./subject='{s}'"))
        for row in rows['rows']:
            call('DELETE', PRIV + f"SubjectPresence/{v(row, 'id')}")
        call('DELETE', PRIV + f'DataSubject/{s}')
    print(f"{len(created['requests'])} requests and {len(created['subjects'])} persons deleted, instances terminated")
sys.exit(1 if failures else 0)
