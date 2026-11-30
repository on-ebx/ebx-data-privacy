#!/usr/bin/env python3
"""Live test of the erasure engine (POST /ebx-privacy/rest/v1/requests/{id}/erasure[?execute=true]).

  EBX_AUTHORIZATION='Basic …' erasure_test.py [--keep]

Creates its own B2C persons in BtoCCustomers (never touches the demo's), registers them as DataSubjects, then:
  A. full erasure: a person changed twice (history), an address, and a change made in a child dataspace that is
     closed before the erasure; afterwards neither the current record nor any history row of the open dataspaces may
     hold an original value, the closed dataspace was reopened and closed again, the history count covers its row;
  B. partial erasure: a KYC legal hold on IDENTITY + FINANCIAL keeps name and bank details, contact data goes;
  C. blocked: a hold with no category keeps everything, the request is refused, nothing changes.
Deletes what it created unless --keep (the closed child dataspace stays closed, it holds only anonymized values).
"""
import json, os, sys, time, urllib.error, urllib.parse, urllib.request

HOST = os.environ.get('EBX_URL', 'http://localhost:8080')
REST = HOST + '/ebx-dataservices/rest/'
B2C = REST + 'data/v1/BBtoCCustomers/BtoCCustomers/root/'
PRIV = REST + 'data/v1/BPrivacy/Privacy/root/'
AUTH = os.environ['EBX_AUTHORIZATION']
RUN = time.strftime('%H%M%S')
ORIGINALS = ['Testeffacement', 'Zoéline', 'zoe.testeffacement', '+33611223344', '+33655667788', 'FR7630006000011234567890189',
             'Rue des Essais', '75099', 'Testville', 'Enfant-Testeffacement']


def call(method, url, body=None, form=None, ok=(200, 201, 204)):
    data = json.dumps(body).encode() if body is not None else form.encode() if form is not None else (b'{}' if method == 'POST' else None)
    request = urllib.request.Request(url, data=data, method=method)
    request.add_header('Authorization', AUTH)
    request.add_header('Accept', 'application/json')
    if data is not None:
        request.add_header('Content-Type', 'application/x-www-form-urlencoded' if form is not None else 'application/json')
    try:
        with urllib.request.urlopen(request, timeout=300) as response:
            text = response.read().decode()
            return json.loads(text) if text.strip() else None
    except urllib.error.HTTPError as e:
        raise SystemExit(f'{method} {url} -> {e.code} {e.read().decode()[:1500]}')


def v(row, *path):
    node = row.get('content', row)
    for p in path:
        node = (node.get(p) or {}).get('content') if isinstance(node, dict) else None
    return node


failures = 0


def check(name, ok, detail=''):
    global failures
    failures += not ok
    print(('OK  ' if ok else 'FAIL') + ' ' + name + ('' if ok else '   ' + str(detail)[:400]))


def person(last, first, email, phone):
    ident = {'household': {'content': '1'}, 'lastName': {'content': last}, 'firstName': {'content': first},
             'birthDate': {'content': '1985-06-15'}, 'email': {'content': [{'content': email}]}, 'phones': {'content': [{'content': phone}]}}
    bill = {'bankAccountHolder': {'content': first + ' ' + last}, 'bank': {'content': 'Banque Test'}, 'IBAN': {'content': 'FR7630006000011234567890189'}}
    call('POST', B2C + 'Person', {'rows': [{'content': {'identification': {'content': ident}, 'billingInformation': {'content': bill}}}]})
    rows = call('GET', B2C + 'Person?pageSize=10&filter=' + urllib.parse.quote(f"./identification/lastName='{last}'"))['rows']
    return max(v(r, 'identification', 'id') for r in rows)


def subject(pid, golden):
    call('POST', PRIV + 'DataSubject', {'rows': [{'content': {'id': {'content': pid}, 'domain': {'content': 'BTOC_CUSTOMERS'},
        'goldenKey': {'content': str(golden)}, 'residenceCountry': {'content': 'FR'}, 'category': {'content': 'CUSTOMER'}}}]})


def erasure_request(pid):
    call('POST', PRIV + 'DataSubjectRequest', {'rows': [{'content': {'requestType': {'content': 'ERASURE'}, 'channel': {'content': 'TEST-ER-' + RUN},
        'subject': {'content': pid}, 'receivedAt': {'content': '2026-10-20T09:00:00.000'},
        'identityVerifiedAt': {'content': '2026-10-20T09:00:00.000'}}}]})
    rows = call('GET', PRIV + 'DataSubjectRequest?pageSize=50&filter=' + urllib.parse.quote(f"./subject='{pid}'"))['rows']
    return max(v(r, 'id') for r in rows)


def hold(pid, categories):
    call('POST', PRIV + 'LegalHold', {'rows': [{'content': {'subject': {'content': pid}, 'reason': {'content': 'AML_KYC'},
        'legalReference': {'content': 'Code monétaire et financier, art. L561-12'}, 'status': {'content': 'ACTIVE'},
        'categories': {'content': [{'content': c} for c in categories]}}}]})


def history(key):
    url = REST + 'history/v1/BBtoCCustomers/BtoCCustomers/root/Person?pageSize=100&filter=' + urllib.parse.quote(f'./identification/id={key}')
    return call('GET', url).get('rows', [])


created = {'persons': [], 'subjects': [], 'requests': [], 'addresses': []}

# ---------- A: full erasure, history in an open and a closed dataspace
pa = person('Testeffacement', 'Zoéline', 'zoe.testeffacement@example.org', '+33611223344')
created['persons'].append(pa)
call('PUT', B2C + f'Person/{pa}', {'content': {'identification': {'content': {'phones': {'content': [{'content': '+33655667788'}]}}}}})
call('PUT', B2C + f'Person/{pa}', {'content': {'billingInformation': {'content': {'bank': {'content': 'Banque Test 2'}}}}})
call('POST', B2C + 'Address', {'rows': [{'content': {'information': {'content': {'person': {'content': str(pa)}}},
    'details': {'content': {'street': {'content': 'Rue des Essais'}, 'zipCode': {'content': '75099'}, 'city': {'content': 'Testville'}}}}}]})
addresses = [v(r, 'information', 'id') for r in call('GET', B2C + 'Address?pageSize=10&filter=' + urllib.parse.quote(f"./information/person='{pa}'"))['rows']]
created['addresses'] += addresses
child = 'BPrivacyEraseTest' + RUN
call('POST', REST + 'data/v1/BBtoCCustomers:createDataspace', {'content': {'key': child, 'owner': 'Badministrator',
    'documentation': [{'locale': 'fr-FR', 'label': 'Test effacement ' + RUN, 'description': 'ebx-privacy erasure_test: closed child'}]}})
call('PUT', REST + f'data/v1/{child}/BtoCCustomers/root/Person/{pa}', {'content': {'identification': {'content': {'lastName': {'content': 'Enfant-Testeffacement'}}}}})
call('POST', REST + f'data/v1/{child}:close', form='deleteHistoryOnClose=false&deleteDataOnClose=false')
history_before = history(pa)
check('A: history rows exist before (create + 2 changes)', len(history_before) >= 3, len(history_before))

sa = 'TEST-ER-A-' + RUN
subject(sa, pa)
created['subjects'].append(sa)
call('POST', PRIV + 'SystemReference', {'rows': [{'content': {'subject': {'content': sa}, 'system': {'content': 'Salesforce'},
    'objectName': {'content': 'Contact'}, 'externalKey': {'content': '003TESTER' + RUN}, 'status': {'content': 'AVAILABLE'}}}]})
ra = erasure_request(sa)
created['requests'].append(ra)
plan = call('POST', HOST + f'/ebx-privacy/rest/v1/requests/{ra}/erasure')
person_step = next(t for t in plan['tables'] if t['table'] == '/root/Person')
check('A: plan anonymizes the person, nothing held', person_step['action'] == 'ANONYMIZE' and not plan['partial'] and not plan['blocked'], plan)
check('A: plan finds the address', any(t['table'] == '/root/Address' and t['records'] for t in plan['tables']), plan['tables'])
done = call('POST', HOST + f'/ebx-privacy/rest/v1/requests/{ra}/erasure?execute=true')
print('   A executed in', done.get('millis'), 'ms; reopened', done.get('reopened'), 'closeErrors', repr(done.get('closeErrors')))
check('A: decision FULL', done['decision'] == 'FULL', done.get('decision'))
check('A: closed dataspace reopened and closed again', done['reopened'] >= 1 and not done['closeErrors'], (done['reopened'], done['closeErrors']))
person_done = next(t for t in done['tables'] if t['table'] == '/root/Person')
check('A: history rows rewritten cover the closed dataspace (> open history)', person_done['historyRows'] > len(history_before),
      (person_done['historyRows'], len(history_before)))
cur = call('GET', B2C + f'Person/{pa}')['content']
ident, bill = v(cur, 'identification'), v(cur, 'billingInformation')
check('A: names emptied', not v(ident, 'lastName') and not v(ident, 'firstName'), (v(ident, 'lastName'), v(ident, 'firstName')))
check('A: birth date keeps the year only', v(ident, 'birthDate') == '1985-01-01', v(ident, 'birthDate'))
emails = [e['content'] for e in v(ident, 'email') or []]
check('A: e-mail replaced by a unique token', len(emails) == 1 and emails[0].startswith('anon-') and emails[0].endswith('@anonymized.invalid'), emails)
phones = [p['content'] for p in v(ident, 'phones') or []]
check('A: phone replaced by a token', len(phones) == 1 and phones[0].startswith('anon-'), phones)
check('A: IBAN emptied, holder masked, unclassified bank kept', not v(bill, 'IBAN') and v(bill, 'bankAccountHolder') == '***'
      and v(bill, 'bank') == 'Banque Test 2', (v(bill, 'IBAN'), v(bill, 'bankAccountHolder'), v(bill, 'bank')))
addr = call('GET', B2C + f'Address/{addresses[0]}')['content']
check('A: address street / zip / city emptied', not v(addr, 'details', 'street') and not v(addr, 'details', 'zipCode') and not v(addr, 'details', 'city'),
      v(addr, 'details'))
dump = json.dumps(history(pa), ensure_ascii=False)
leaks = [o for o in ORIGINALS if o in dump]
check('A: no original value left in the open history', not leaks, leaks)
dump_now = json.dumps(cur, ensure_ascii=False) + json.dumps(addr, ensure_ascii=False)
check('A: no original value left in the current records', not [o for o in ORIGINALS if o in dump_now], [o for o in ORIGINALS if o in dump_now])
subj = call('GET', PRIV + f'DataSubject/{sa}')['content']
check('A: person ANONYMIZED in the register', v(subj, 'status') == 'ANONYMIZED', v(subj, 'status'))
execs = call('GET', PRIV + 'RequestExecution?pageSize=50&filter=' + urllib.parse.quote(f"./request='{ra}'"))['rows']
check('A: one execution per table + the order sent to Salesforce (Kafka, lot 6)', len(execs) == 4 and sum(1 for e in execs if v(e, 'status') == 'SENT' and v(e, 'system') == 'Salesforce') == 1,
      [(v(e, 'action'), v(e, 'status')) for e in execs])
req = call('GET', PRIV + f'DataSubjectRequest/{ra}')['content']
check('A: answer written for the person', 'effacées' in (v(req, 'responseToSubject') or ''), v(req, 'responseToSubject'))

# ---------- B: partial, a KYC hold keeps identity and bank details
pb = person('Testgel', 'Partielle', 'partielle.testgel@example.org', '+33699887766')
created['persons'].append(pb)
sb = 'TEST-ER-B-' + RUN
subject(sb, pb)
created['subjects'].append(sb)
hold(sb, ['IDENTITY', 'FINANCIAL'])
rb = erasure_request(sb)
created['requests'].append(rb)
done = call('POST', HOST + f'/ebx-privacy/rest/v1/requests/{rb}/erasure?execute=true')
check('B: decision PARTIAL', done['decision'] == 'PARTIAL', done.get('decision'))
cur = call('GET', B2C + f'Person/{pb}')['content']
ident, bill = v(cur, 'identification'), v(cur, 'billingInformation')
check('B: identity kept under the hold', v(ident, 'lastName') == 'Testgel' and v(ident, 'birthDate') == '1985-06-15', (v(ident, 'lastName'), v(ident, 'birthDate')))
check('B: IBAN kept under the hold', v(bill, 'IBAN') == 'FR7630006000011234567890189', v(bill, 'IBAN'))
check('B: contact data erased', all(e['content'].startswith('anon-') for e in v(ident, 'email') or []), v(ident, 'email'))
check('B: person PARTIALLY_ANONYMIZED', v(call('GET', PRIV + f'DataSubject/{sb}')['content'], 'status') == 'PARTIALLY_ANONYMIZED')
check('B: answer names the legal reason', 'L561-12' in (v(call('GET', PRIV + f'DataSubjectRequest/{rb}')['content'], 'responseToSubject') or ''))

# ---------- C: blocked, a hold with no category keeps everything
pc = person('Testbloque', 'Totale', 'totale.testbloque@example.org', '+33644556677')
created['persons'].append(pc)
sc = 'TEST-ER-C-' + RUN
subject(sc, pc)
created['subjects'].append(sc)
hold(sc, [])
rc = erasure_request(sc)
created['requests'].append(rc)
done = call('POST', HOST + f'/ebx-privacy/rest/v1/requests/{rc}/erasure?execute=true')
check('C: decision REFUSED', done['decision'] == 'REFUSED', done.get('decision'))
check('C: nothing changed', v(call('GET', B2C + f'Person/{pc}')['content'], 'identification', 'lastName') == 'Testbloque')
check('C: executions BLOCKED_BY_HOLD', all(v(e, 'status') == 'BLOCKED_BY_HOLD' for e in
      call('GET', PRIV + 'DataSubjectRequest/' + str(rc))['content'] and call('GET', PRIV + 'RequestExecution?pageSize=50&filter=' + urllib.parse.quote(f"./request='{rc}'"))['rows']))

if '--keep' in sys.argv:
    print('kept:', created, 'child dataspace', child)
else:
    for r in created['requests']:
        for e in call('GET', PRIV + 'RequestExecution?pageSize=50&filter=' + urllib.parse.quote(f"./request='{r}'"))['rows']:
            call('DELETE', PRIV + f"RequestExecution/{v(e, 'id')}")
        call('DELETE', PRIV + f'DataSubjectRequest/{r}')
    for s in created['subjects']:
        for t in ('LegalHold', 'SystemReference'):
            for row in call('GET', PRIV + f'{t}?pageSize=50&filter=' + urllib.parse.quote(f"./subject='{s}'"))['rows']:
                call('DELETE', PRIV + f"{t}/{v(row, 'id')}")
        call('DELETE', PRIV + f'DataSubject/{s}')
    for a in created['addresses']:
        call('DELETE', B2C + f'Address/{a}')
    for p in created['persons']:
        call('DELETE', B2C + f'Person/{p}')
    print('test records deleted; closed child dataspace', child, 'left closed (anonymized values only)')
sys.exit(1 if failures else 0)
