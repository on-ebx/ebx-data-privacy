#!/usr/bin/env python3
"""Live end-to-end test of the PrivacyRequest workflow, through the Workflow REST API.

  EBX_AUTHORIZATION='Basic …' request_workflow_test.py

Case 1, access: person TEST-WF-1 (BtoCCustomers person 1, FR), an ACCESS request, the workflow launched with its id:
the request goes IN_PROGRESS, a work item offered to PrivacyOffice opens the access dossier, the dossier is saved into
the answer (what the service's button does), the task is accepted: the request ends ANSWERED with an answer date.
Case 2, erasure: same person, an ERASURE request: the erasure service opens, it is refused with a comment: the request
ends REJECTED, decision REFUSED (nothing is erased: the person is the demo's). Case 3, rectification: the record task
opens, accepted: ANSWERED. Deletes the test records at the end (the instances are complete).
"""
import base64, json, os, sys, time, urllib.error, urllib.parse, urllib.request

HOST = os.environ.get('EBX_URL', 'http://localhost:8080')
DATA = HOST + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/'
WF = HOST + '/ebx-dataservices/rest/workflow/v1/'
AUTH = os.environ['EBX_AUTHORIZATION']
# the office's work items are taken by the office's own test account (admin need not hold the role, as on a clean instance)
CREDS = json.load(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'security', '.test-users.json')))
DPO = 'Basic ' + base64.b64encode(f"privacy.dpo:{CREDS['privacy.dpo']}".encode()).decode()
PID = 'TEST-WF-1'
MARK = 'TEST-WF'


def call(method, url, body=None, auth=None):
    data = json.dumps(body).encode() if body is not None else (b'{}' if method == 'POST' else None)
    request = urllib.request.Request(url, data=data, method=method)
    request.add_header('Authorization', auth or AUTH)
    request.add_header('Accept', 'application/json')
    if data is not None:
        request.add_header('Content-Type', 'application/json')
    try:
        with urllib.request.urlopen(request, timeout=120) as response:
            text = response.read().decode()
            return json.loads(text) if text.strip() else None
    except urllib.error.HTTPError as e:
        raise SystemExit(f'{method} {url} -> {e.code} {e.read().decode()[:1500]}')


def content(row, field):
    v = (row.get('content') or row).get(field)
    return v.get('content') if isinstance(v, dict) else v


failures = 0


def check(name, ok, detail=''):
    global failures
    failures += not ok
    print(('OK  ' if ok else 'FAIL') + ' ' + name + ('' if ok else '   ' + str(detail)))


def request_row(rid):
    return call('GET', DATA + f'DataSubjectRequest/{rid}')['content']


def new_request(rtype):
    call('POST', DATA + 'DataSubjectRequest', {'rows': [{'content': {
        'requestType': {'content': rtype}, 'channel': {'content': MARK}, 'subject': {'content': PID},
        'receivedAt': {'content': '2026-10-20T09:00:00.000'}, 'identityVerifiedAt': {'content': '2026-10-20T09:00:00.000'}}}]})
    rows = call('GET', DATA + 'DataSubjectRequest?pageSize=50&filter=' + urllib.parse.quote(f"./channel='{MARK}' and ./requestType='{rtype}'"))['rows']
    return max(content(r, 'id') for r in rows)


def leftovers():
    """Removes what an interrupted run left: its instances (terminated), its requests, its test person."""
    rows = call('GET', DATA + 'DataSubjectRequest?pageSize=100&filter=' + urllib.parse.quote(f"./channel='{MARK}'")).get('rows', [])
    ids = {str(content(r, 'id')) for r in rows}
    if ids:
        for wf in call('GET', WF + 'publications/PrivacyRequest/workflows?pageSize=200').get('rows', []):
            text = json.dumps(wf)
            if any(f'"value": "{i}"' in text or f'"value":"{i}"' in text for i in ids) and instance_key(wf):
                try:
                    call('POST', WF + f"workflows/{urllib.parse.quote(instance_key(wf), safe='')}/actions/terminate")
                except SystemExit:
                    pass
        for i in ids:
            call('DELETE', DATA + f'DataSubjectRequest/{i}')
    try:
        call('DELETE', DATA + 'DataSubject/' + PID)
    except SystemExit:
        pass
    if ids:
        print(f'leftovers of an earlier run removed: {len(ids)} request(s)')


def launch(rid):
    call('POST', WF + 'publications/PrivacyRequest/workflows', {'dataContext': {'entries': [{'name': 'requestId', 'value': str(rid)}]}})
    for _ in range(30):
        for wf in call('GET', WF + 'publications/PrivacyRequest/workflows?pageSize=100').get('rows', []):
            if json.dumps(wf).find(f'"value": "{rid}"') >= 0 or json.dumps(wf).find(f'"value":"{rid}"') >= 0:
                return wf
        time.sleep(1)
    raise SystemExit(f'no instance found for request {rid}')


def work_item(instance_key):
    for _ in range(30):
        for item in call('GET', WF + 'workitems?offeredToRole=PrivacyOffice&pageSize=100').get('rows', []):
            if instance_key in json.dumps(item):
                return item
        time.sleep(1)
    raise SystemExit(f'no work item for instance {instance_key}')


def instance_key(wf):
    return wf.get('key') or wf.get('processInstanceKey') or wf.get('id')


def finish(item, action, comment):
    key = urllib.parse.quote(item['key'], safe='')
    call('POST', WF + f'workitems/{key}/actions/allocateToCurrentUser', auth=DPO)
    interaction = call('GET', WF + f'workitems/{key}/sessionInteraction', auth=DPO)
    if '-v' in sys.argv:
        print('interaction', json.dumps(interaction)[:600])
    return key, interaction


leftovers()
call('POST', DATA + 'DataSubject', {'rows': [{'content': {
    'id': {'content': PID}, 'domain': {'content': 'BTOC_CUSTOMERS'}, 'goldenKey': {'content': '1'},
    'residenceCountry': {'content': 'FR'}, 'category': {'content': 'CUSTOMER'}}}]})

# case 1: access
rid = new_request('ACCESS')
wf = launch(rid)
if '-v' in sys.argv:
    print('instance', json.dumps(wf)[:800])
key = instance_key(wf)
item = work_item(key)
if '-v' in sys.argv:
    print('work item', json.dumps(item)[:800])
check('access: request IN_PROGRESS once launched', content(request_row(rid), 'status') == 'IN_PROGRESS', content(request_row(rid), 'status'))
check('access: task offered to PrivacyOffice', item.get('offeredToProfiles') == ['PrivacyOffice'], item.get('offeredToProfiles'))
wkey, interaction = finish(item, 'accept', None)
check('access: the task opens the access dossier', interaction.get('serviceKey') == 'ebx-privacy@AccessDossier', interaction.get('serviceKey'))
call('POST', HOST + f'/ebx-privacy/rest/v1/requests/{rid}/access-dossier?save=true')
call('POST', WF + f'workitems/{wkey}/sessionInteraction/actions/accept', {'comment': 'Dossier envoyé par courriel sécurisé.'}, auth=DPO)
time.sleep(2)
row = request_row(rid)
check('access: request ANSWERED', content(row, 'status') == 'ANSWERED', content(row, 'status'))
check('access: answer date set', bool(content(row, 'respondedAt')))
check('access: answer holds the dossier', 'Liddell' in (content(row, 'responseToSubject') or ''))
check('access: decision FULL', content(row, 'decision') == 'FULL', content(row, 'decision'))

# case 2: erasure, refused
rid2 = new_request('ERASURE')
wf2 = launch(rid2)
item2 = work_item(instance_key(wf2))
wkey2, interaction2 = finish(item2, 'reject', None)
check('erasure: the task opens the erasure service', interaction2.get('serviceKey') == 'ebx-privacy@Erasure', interaction2.get('serviceKey'))
call('POST', WF + f'workitems/{wkey2}/sessionInteraction/actions/reject', {'comment': 'Obligation légale de conservation (LCB-FT, 5 ans).'}, auth=DPO)
time.sleep(2)
row2 = request_row(rid2)
check('erasure: request REJECTED', content(row2, 'status') == 'REJECTED', content(row2, 'status'))
check('erasure: decision REFUSED', content(row2, 'decision') == 'REFUSED', content(row2, 'decision'))
check('erasure: no answer date', not content(row2, 'respondedAt'))

# case 3: rectification, the plain record task
rid3 = new_request('RECTIFICATION')
wf3 = launch(rid3)
item3 = work_item(instance_key(wf3))
wkey3, interaction3 = finish(item3, 'accept', None)
check('rectification: the task opens the request record', not interaction3.get('serviceKey')
      and '/root/DataSubjectRequest[./id=' in json.dumps(interaction3), interaction3.get('serviceKey'))
call('POST', WF + f'workitems/{wkey3}/sessionInteraction/actions/accept', {'comment': 'Adresse corrigée.'}, auth=DPO)
time.sleep(2)
check('rectification: request ANSWERED', content(request_row(rid3), 'status') == 'ANSWERED', content(request_row(rid3), 'status'))

for r in (rid, rid2, rid3):
    call('DELETE', DATA + f'DataSubjectRequest/{r}')
call('DELETE', DATA + 'DataSubject/' + PID)
print('test records deleted')
sys.exit(1 if failures else 0)
