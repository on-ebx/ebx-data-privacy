#!/usr/bin/env python3
"""Live test of the identity check (contract identity.challenge / identity.verify / identity.confirm, 1.9.0).

  EBX_AUTHORIZATION='Basic …' identity_test.py

A channel (the PrivacyIntake test account) opens an access request for a B2C customer without having verified who
is asking. The access dossier cannot be saved into the answer (409 IDENTITY_NOT_VERIFIED). The channel asks for a code:
it goes, through the Connectors flow 'Privacy: identity codes -> Kafka', to the address held in the customer's own
record, and the answer only shows it masked. The code read on the topic is right once a wrong one has been refused;
the request is then verified and the dossier saved. Also: the code is not kept in clear anywhere (EBX row, Connectors
log), its hash is hidden from the office, five wrong codes lock it, the agent cannot set "identity verified" by hand,
the auditor cannot ask for a code, the agent confirms another proof, a consent withdrawal needs no proof.
Everything it creates is removed.
"""
import base64, json, os, sys, time, urllib.error, urllib.parse, urllib.request

HOST = os.environ.get('EBX_URL', 'http://localhost:8080')
PRIV = HOST + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/'
B2C = HOST + '/ebx-dataservices/rest/data/v1/BBtoCCustomers/BtoCCustomers/root/'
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
        with urllib.request.urlopen(request, timeout=300) as response:
            text = response.read().decode()
            return response.status, (json.loads(text) if text.strip() else None)
    except urllib.error.HTTPError as e:
        text = e.read().decode()
        return e.code, (json.loads(text) if text.strip().startswith('{') else text[:300])


def rpc(login, method, params):
    code, answer = call(login, 'POST', HOST + '/ebx-privacy/rest/v1/contract', {'jsonrpc': '2.0', 'id': 1, 'method': method, 'params': params})
    if code != 200:
        return {'httpError': code}
    return answer.get('result') if 'result' in answer else {'error': answer['error'].get('data', {}).get('type'), 'message': answer['error'].get('message')}


def connectors(tool, arguments):
    code, answer = call('admin', 'POST', HOST + '/ebx-connectors/rest/mcp',
                        {'jsonrpc': '2.0', 'id': 1, 'method': 'tools/call', 'params': {'name': tool, 'arguments': arguments}})
    return ''.join(part.get('text', '') for part in (answer or {}).get('result', {}).get('content', []))


def v(row, *path):
    node = row.get('content', row)
    for p in path:
        node = (node.get(p) or {}).get('content') if isinstance(node, dict) else None
    return node


failures = 0


def check(name, cond, detail=''):
    global failures
    failures += not cond
    print(('OK  ' if cond else 'FAIL') + ' ' + name + ('' if cond else '   ' + str(detail)[:600]))


def code_on_topic(check_id):
    for _ in range(10):
        peek = json.loads(connectors('connectors_call', {'connector': 'Kafka', 'operation': 'peek',
                                                          'inputs': json.dumps({'topic': 'privacy.identity.codes', 'max': '1000'})}) or '{}')
        for message in peek.get('document', {}).get('messages', []):
            value = message.get('value') or {}
            if str(value.get('check')) == str(check_id):
                return value
        time.sleep(1)
    return {}


def checks_of(rid):
    _, page = call('admin', 'GET', PRIV + 'IdentityCheck?pageSize=50&filter=' + urllib.parse.quote(f"./request='{rid}'"))
    return page.get('rows', []) if isinstance(page, dict) else []


created = []
c = call('admin', 'GET', B2C + 'Person/12')[1]['content']['identification']['content']
person = {'lastName': v(c, 'lastName'), 'firstName': v(c, 'firstName'), 'email': (v(c, 'email') or [{}])[0].get('content')}


def open_request(rtype='ACCESS'):
    answer = rpc('privacy.intake', 'request.open', {'type': rtype, 'channel': 'TEST-IDENTITY', 'country': 'FR', 'person': person})
    rid = str(answer.get('request'))
    created.append(rid)
    return rid, answer


try:
    rid, opened = open_request()
    check('the channel opens an access request, linked to the customer', (opened.get('identification') or {}).get('status') == 'AUTO', opened)
    code, refused = call('admin', 'POST', HOST + f'/ebx-privacy/rest/v1/requests/{rid}/access-dossier?save=true')
    check('dossier not saved while the identity is not verified (409)', code == 409 and isinstance(refused, dict) and refused.get('code') == 'IDENTITY_NOT_VERIFIED', (code, refused))
    check('the auditor cannot ask for a code', rpc('privacy.auditor', 'identity.challenge', {'request': rid}).get('error') == 'FORBIDDEN')

    sent = rpc('privacy.intake', 'identity.challenge', {'request': rid})
    check('a code is sent, the address shown masked', sent.get('status') == 'SENT' and '***@' in (sent.get('sentTo') or '')
          and person['email'] not in json.dumps(sent), sent)
    message = code_on_topic(sent.get('check'))
    check('the code reaches the topic, to the address on file', message.get('to') == person['email'] and len(str(message.get('code', ''))) == 6,
          {k: message.get(k) for k in ('check', 'to')})
    secret = str(message.get('code', ''))
    row = checks_of(rid)[-1] if checks_of(rid) else {}
    check('the EBX row keeps the hash only (no code, no address)', not v(row, 'code') and not v(row, 'recipient') and bool(v(row, 'codeHash')),
          {k: bool(v(row, k)) for k in ('code', 'recipient', 'codeHash')})
    _, seen = call('privacy.dpo', 'GET', PRIV + f"IdentityCheck/{v(row, 'id')}")
    check('the office sees the check, not its hash', isinstance(seen, dict) and v(seen, 'status') == 'SENT' and 'codeHash' not in seen.get('content', {}),
          list((seen or {}).get('content', {}).keys()) if isinstance(seen, dict) else seen)
    log = connectors('connectors_log_search', {'mapping': '1112', 'max': 20})
    check('the code is not in the Connectors log', secret and secret not in log, log[:300])

    wrong = '000000' if secret != '000000' else '111111'
    answer = rpc('privacy.intake', 'identity.verify', {'request': rid, 'code': wrong})
    check('a wrong code is refused, four tries left', answer.get('verified') is False and answer.get('attemptsLeft') == 4, answer)
    answer = rpc('privacy.intake', 'identity.verify', {'request': rid, 'code': secret})
    check('the right code verifies the request', answer.get('verified') is True and answer.get('status') == 'VERIFIED', answer)
    req = call('admin', 'GET', PRIV + f'DataSubjectRequest/{rid}')[1]
    check('identity verified at / how written', bool(v(req, 'identityVerifiedAt')) and '***@' in (v(req, 'identityVerifiedHow') or ''),
          (v(req, 'identityVerifiedAt'), v(req, 'identityVerifiedHow')))
    code, saved = call('admin', 'POST', HOST + f'/ebx-privacy/rest/v1/requests/{rid}/access-dossier?save=true')
    check('the dossier is saved once verified', code == 200 and saved.get('saved') is True, (code, str(saved)[:200]))

    # five wrong codes lock the code; the right one then no longer works
    rid2, _ = open_request()
    sent2 = rpc('privacy.intake', 'identity.challenge', {'request': rid2})
    secret2 = str(code_on_topic(sent2.get('check')).get('code', ''))
    wrong2 = '000000' if secret2 != '000000' else '111111'
    last = None
    for _ in range(5):
        last = rpc('privacy.intake', 'identity.verify', {'request': rid2, 'code': wrong2})
    check('five wrong codes lock it', last.get('status') == 'LOCKED', last)
    after = rpc('privacy.intake', 'identity.verify', {'request': rid2, 'code': secret2})
    check('a locked code no longer verifies', after.get('verified') is False and after.get('status') == 'NO_CODE', after)

    # the agent cannot set "identity verified" by hand, but confirms another proof through the contract
    code, _ = call('privacy.agent', 'PUT', PRIV + f'DataSubjectRequest/{rid2}', {'content': {'identityVerifiedAt': {'content': '2026-10-22T10:00:00.000'}}})
    still = v(call('admin', 'GET', PRIV + f'DataSubjectRequest/{rid2}')[1], 'identityVerifiedAt')
    check('the agent cannot write "identity verified at"', code not in (200, 204) or not still, (code, still))
    confirmed = rpc('privacy.agent', 'identity.confirm', {'request': rid2, 'how': "Carte d'identité vue en agence"})
    req2 = call('admin', 'GET', PRIV + f'DataSubjectRequest/{rid2}')[1]
    check('the agent confirms another proof, who and how kept', confirmed.get('verified') is True and 'privacy.agent' in (v(req2, 'identityVerifiedHow') or ''),
          (confirmed, v(req2, 'identityVerifiedHow')))

    rid3, _ = open_request('CONSENT_WITHDRAWAL')
    check('a consent withdrawal needs no proof', rpc('privacy.intake', 'identity.challenge', {'request': rid3}).get('status') == 'NOT_REQUIRED')
finally:
    _, wfs = call('admin', 'GET', WF + 'publications/PrivacyRequest/workflows?pageSize=500')
    time.sleep(3)   # a workflow terminated while its first token still runs leaves an orphan work item (RC4 product bug)
    for w in (wfs or {}).get('rows', []) if isinstance(wfs, dict) else []:
        if any(e.get('name') == 'requestId' and e.get('value') in created for e in (w.get('dataContext') or {}).get('entries', [])):
            call('admin', 'POST', WF + f"workflows/{urllib.parse.quote(w['key'], safe='')}/actions/terminate")
    for rid in created:
        for row in checks_of(rid):
            call('admin', 'DELETE', PRIV + f"IdentityCheck/{v(row, 'id')}")
        _, page = call('admin', 'GET', PRIV + 'MatchCandidate?pageSize=50&filter=' + urllib.parse.quote(f"./request='{rid}'"))
        for row in (page or {}).get('rows', []) if isinstance(page, dict) else []:
            call('admin', 'DELETE', PRIV + f"MatchCandidate/{v(row, 'id')}")
        call('admin', 'DELETE', PRIV + f'DataSubjectRequest/{rid}')
sys.exit(1 if failures else 0)
