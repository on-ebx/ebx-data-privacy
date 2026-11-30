#!/usr/bin/env python3
"""Live test of lot 6: an erasure reaches the systems outside EBX and is followed system by system.

  EBX_AUTHORIZATION='Basic …' external_systems_test.py [--keep | --clean]

A B2C test customer known by four external systems (SystemReference):
  Salesforce (register: KAFKA)  -> order on privacy.erasure.orders, the simulator answers on privacy.erasure.acks,
                                   erasure.sync reads it: DONE, reference ANONYMIZED;
  DataWarehouse (REST)          -> SENT, then erasure.acknowledge: DONE, reference ANONYMIZED;
  PaperArchive (MANUAL)         -> SENT with the owner's instruction, then a person sets DONE (Data Services, as in the
                                   UI): the data model's trigger marks the reference ANONYMIZED;
  LegacyERP (not in register)   -> stays TO_SEND with the reason; once registered (MANUAL), erasure.sync sends it.
A failed acknowledgement is retried with erasure.sync retryFailed. Deletes what it created (Kafka messages stay); --keep leaves
it for a demo (the erasure service then shows the follow-up), --clean removes it.
"""
import json, os, sys, time, urllib.error, urllib.parse, urllib.request

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'demo'))
import external_system_sim  # noqa: E402

HOST = os.environ.get('EBX_URL', 'http://localhost:8080')
PRIV = HOST + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/'
B2C = HOST + '/ebx-dataservices/rest/data/v1/BBtoCCustomers/BtoCCustomers/root/'
CONTRACT = HOST + '/ebx-privacy/rest/v1/contract'
AUTH = os.environ['EBX_AUTHORIZATION']
RUN = time.strftime('%H%M%S')


def call(method, url, body=None):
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
        raise SystemExit(f'{method} {url} -> {e.code} {e.read().decode()[:1500]}')


def rpc(method, params):
    answer = call('POST', CONTRACT, {'jsonrpc': '2.0', 'id': 1, 'method': method, 'params': params})
    if 'result' not in answer:
        raise SystemExit(f'{method}: {answer}')
    return answer['result']


def v(row, field):
    x = row.get('content', row).get(field)
    return x.get('content') if isinstance(x, dict) else x


failures = 0


def check(name, cond, detail=''):
    global failures
    failures += not cond
    print(('OK  ' if cond else 'FAIL') + ' ' + name + ('' if cond else '   ' + str(detail)[:600]))


def by_system(orders):
    return {o['system']: o for o in orders}


def cleanup():
    """Every test request (channel TEST-LOT6-…: the customer's name is erased by the test itself), with its person, orders,
    references and B2C customer; the LegacyERP test system."""
    requests = call('GET', PRIV + 'DataSubjectRequest?pageSize=200&filter=' + urllib.parse.quote("starts-with(./channel,'TEST-LOT6')"))['rows']
    subjects = {v(r, 'subject') for r in requests if v(r, 'subject')}
    for r in requests:
        for e in call('GET', PRIV + 'RequestExecution?pageSize=100&filter=' + urllib.parse.quote(f"./request='{v(r, 'id')}'"))['rows']:
            call('DELETE', PRIV + f"RequestExecution/{v(e, 'id')}")
        call('DELETE', PRIV + f"DataSubjectRequest/{v(r, 'id')}")
    for subject in subjects:
        for p in call('GET', PRIV + 'SubjectPresence?pageSize=10&filter=' + urllib.parse.quote(f"./subject='{subject}' and ./domain='BTOC_CUSTOMERS'"))['rows']:
            try:
                call('DELETE', B2C + f"Person/{v(p, 'recordKey')}")
            except SystemExit:
                pass
        for table in ('SystemReference', 'SubjectPresence', 'Consent', 'LegalHold'):
            for r in call('GET', PRIV + f'{table}?pageSize=100&filter=' + urllib.parse.quote(f"./subject='{subject}'"))['rows']:
                call('DELETE', PRIV + f"{table}/{v(r, 'id')}")
        call('DELETE', PRIV + f'DataSubject/{subject}')
    if call('GET', PRIV + 'ExternalSystem?pageSize=5&filter=' + urllib.parse.quote("./code='LegacyERP'"))['rows']:
        call('DELETE', PRIV + 'ExternalSystem/LegacyERP')
    print(f"{len(requests)} test request(s) deleted with {len(subjects)} person(s), their orders, references and B2C customers; LegacyERP removed (Kafka messages stay)")


if '--clean' in sys.argv:
    cleanup()
    sys.exit(0)
cleanup()   # what a --keep run left (LegacyERP registered would change the scenario)

# a B2C customer, its person, its references in four systems, an erasure request
created = call('POST', B2C + 'Person?includeDetails=true', {'rows': [{'content': {'identification': {'content': {
    'household': {'content': '1'}, 'lastName': {'content': 'Lot6Test'}, 'firstName': {'content': 'Ext'},
    'email': {'content': [{'content': f'ext.lot6test.{RUN}@example.org'}]}}}}}]})
customer = (created.get('rows', [created])[0])['details'].rstrip('/').split('/')[-1]
subject = rpc('subject.register', {'domain': 'BTOC_CUSTOMERS', 'recordKey': customer, 'residenceCountry': 'FR'})['subject']
SYSTEMS = [('Salesforce', 'Contact', f'003LOT6{RUN}'), ('DataWarehouse', 'DIM_CUSTOMER', f'C-{customer}'),
           ('PaperArchive', 'Dossier client', f'BOX-12/{customer}'), ('LegacyERP', 'KNA1', f'90{customer}')]
call('POST', PRIV + 'SystemReference', {'rows': [{'content': {'subject': {'content': subject}, 'system': {'content': s},
    'objectName': {'content': o}, 'externalKey': {'content': k}, 'status': {'content': 'AVAILABLE'}}} for s, o, k in SYSTEMS]})
call('POST', PRIV + 'DataSubjectRequest', {'rows': [{'content': {'requestType': {'content': 'ERASURE'}, 'channel': {'content': 'TEST-LOT6-' + RUN},
    'subject': {'content': subject}, 'receivedAt': {'content': time.strftime('%Y-%m-%dT%H:%M:%S.000')},
    'identityVerifiedAt': {'content': time.strftime('%Y-%m-%dT%H:%M:%S.000')}}}]})
request = str(max(v(r, 'id') for r in call('GET', PRIV + 'DataSubjectRequest?pageSize=20&filter=' + urllib.parse.quote(f"./subject='{subject}'"))['rows']))
print(f'   customer {customer}, person {subject}, request {request}')

# the erasure: EBX data first, then the orders
done = call('POST', HOST + f'/ebx-privacy/rest/v1/requests/{request}/erasure?execute=true')
orders = by_system(done.get('orders') or [])
check('erasure: four orders, one per system', sorted(orders) == sorted(s for s, _, _ in SYSTEMS), done.get('orders'))
check('Salesforce (Kafka): SENT', orders.get('Salesforce', {}).get('status') == 'SENT', orders.get('Salesforce'))
check('DataWarehouse (REST): SENT, waiting for its report', orders.get('DataWarehouse', {}).get('status') == 'SENT', orders.get('DataWarehouse'))
check('PaperArchive (manual): SENT with the owner', orders.get('PaperArchive', {}).get('status') == 'SENT'
      and 'Service des archives' in orders.get('PaperArchive', {}).get('message', ''), orders.get('PaperArchive'))
check('LegacyERP (not in the register): TO_SEND with the reason', orders.get('LegacyERP', {}).get('status') == 'TO_SEND'
      and 'registre' in orders.get('LegacyERP', {}).get('message', ''), orders.get('LegacyERP'))

# Salesforce answers on Kafka; ebx-privacy reads the answers
answered = external_system_sim.run('Salesforce')
check('the Salesforce simulator received the order and answered', any(k == f'003LOT6{RUN}' and s == 'DONE' for _, k, s in answered), answered)
sync = rpc('erasure.sync', {'request': request})
state = by_system(sync['state'])
check('erasure.sync read the acknowledgement', (sync['acknowledgements'] or {}).get('updated', 0) >= 1, sync['acknowledgements'])
check('Salesforce: DONE, reference ANONYMIZED', state['Salesforce']['status'] == 'DONE' and state['Salesforce']['referenceStatus'] == 'ANONYMIZED', state['Salesforce'])

# the warehouse reports by REST: first a failure, then the retry succeeds
dw = state['DataWarehouse']['execution']
a = rpc('erasure.acknowledge', {'execution': dw, 'status': 'FAILED', 'message': 'Table DIM_CUSTOMER verrouillée par un chargement'})
check('DataWarehouse reports FAILED: reference still AVAILABLE', a['status'] == 'FAILED' and a['referenceStatus'] == 'AVAILABLE', a)
retry = by_system(rpc('erasure.sync', {'request': request, 'retryFailed': True})['orders'])
check('retryFailed sends it again (attempt 2)', retry.get('DataWarehouse', {}).get('status') == 'SENT'
      and rpc('erasure.orders', {'request': request})['orders'][[o['system'] for o in rpc('erasure.orders', {'request': request})['orders']].index('DataWarehouse')]['attempts'] == 2, retry)
a = rpc('erasure.acknowledge', {'execution': dw, 'status': 'DONE', 'message': 'Purge DIM_CUSTOMER + FACT_ORDERS', 'recordsTouched': 12})
check('DataWarehouse reports DONE: reference ANONYMIZED', a['status'] == 'DONE' and a['referenceStatus'] == 'ANONYMIZED', a)

# the archivist sets DONE in EBX (here through Data Services, as the form does)
pa = state['PaperArchive']['execution']
call('PUT', PRIV + f'RequestExecution/{pa}', {'content': {'status': {'content': 'DONE'}, 'message': {'content': 'Dossier détruit (bordereau 2026-118)'}}})
pa_state = by_system(rpc('erasure.orders', {'request': request})['orders'])['PaperArchive']
check('PaperArchive set DONE by a person: reference ANONYMIZED (trigger)', pa_state['referenceStatus'] == 'ANONYMIZED', pa_state)

# LegacyERP gets registered, the next sync sends its order
call('POST', PRIV + 'ExternalSystem', {'rows': [{'content': {'code': {'content': 'LegacyERP'}, 'label': {'content': 'ERP historique (test)'},
    'channel': {'content': 'MANUAL'}, 'owner': {'content': 'Équipe ERP'}, 'active': {'content': True}}}]})
legacy = by_system(rpc('erasure.sync', {'request': request})['orders']).get('LegacyERP', {})
check('LegacyERP once registered: SENT at the next sync', legacy.get('status') == 'SENT' and 'Équipe ERP' in legacy.get('message', ''), legacy)

if '--keep' not in sys.argv:
    cleanup()
sys.exit(1 if failures else 0)
