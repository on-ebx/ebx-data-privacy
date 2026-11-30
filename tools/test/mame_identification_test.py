#!/usr/bin/env python3
"""Live test: the identification follows the domain's own Match and Merge policy when the domain has one.

  EBX_AUTHORIZATION='Basic …' mame_identification_test.py

Registers, for the test only, the scratch dataset PrivacyProbe (person table /root/Person, Match and Merge policy
"PersonProbe": same last name AND same e-mail -> SUSPECT, never MATCH) as a second domain, then submits requests:
  1. last name + e-mail of probe person 1: the rules alone would say CERTAIN (same e-mail), the policy says SUSPECT:
     the candidate is PROBABLE, marked "Match and Merge : suspect", the request waits for a person;
  2. e-mail alone: the policy, which needs the last name, finds nobody: the rules' CERTAIN is lowered to PROBABLE with
     the reason "non reconnu par la politique";
  3. the customer number (the record's own key): stays CERTAIN in that domain.
The B2C domain (no Match and Merge on its person table) keeps the rules, as intake_test shows. Deletes what it created.
"""
import json, os, sys, time, urllib.error, urllib.parse, urllib.request

HOST = os.environ.get('EBX_URL', 'http://localhost:8080')
INTAKE = HOST + '/ebx-privacy/rest/v1/requests'
PRIV = HOST + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/'
PROBE = HOST + '/ebx-dataservices/rest/data/v1/BPrivacyProbe/PrivacyProbe/root/'
WF = HOST + '/ebx-dataservices/rest/workflow/v1/'
AUTH = os.environ['EBX_AUTHORIZATION']
DOMAIN = 'TEST_PRIVACY_PROBE'


def call(method, url, body=None, expect=None):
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
        if expect and e.code in expect:
            return None
        raise SystemExit(f'{method} {url} -> {e.code} {e.read().decode()[:1500]}')


def v(row, field):
    x = row.get('content', row).get(field)
    return x.get('content') if isinstance(x, dict) else x


failures = 0


def check(name, ok, detail=''):
    global failures
    failures += not ok
    print(('OK  ' if ok else 'FAIL') + ' ' + name + ('' if ok else '   ' + str(detail)[:600]))


def probe_candidate(answer):
    return [c for c in answer['identification']['candidates'] if c['domain'] == DOMAIN]


def unregister():
    """Removes the probe domain with its table and fields (also what an interrupted run left)."""
    for t in (call('GET', PRIV + 'RegisteredTable?pageSize=50&filter=' + urllib.parse.quote(f"./domain='{DOMAIN}'")) or {}).get('rows', []):
        for f in call('GET', PRIV + 'PersonalDataField?pageSize=50&filter=' + urllib.parse.quote(f"./registeredTable='{v(t, 'id')}'"))['rows']:
            call('DELETE', PRIV + f"PersonalDataField/{v(f, 'id')}")
        call('DELETE', PRIV + f"RegisteredTable/{v(t, 'id')}")
    call('DELETE', PRIV + f'RegisteredDomain/{DOMAIN}', expect=(404,))


# the scratch model PrivacyProbe (with its Match and Merge policy) must exist: check it before writing anything
if call('GET', PROBE + 'Person?pageSize=3&includeContent=false', expect=(404,)) is None:
    unregister()
    print('SKIPPED: this test needs the scratch dataset PrivacyProbe (Match and Merge on /root/Person), absent here')
    sys.exit(0)


unregister()
# register the probe as a domain (rows deleted at the end)
call('POST', PRIV + 'RegisteredDomain', {'rows': [{'content': {k: {'content': x} for k, x in {
    'code': DOMAIN, 'label': 'Test : PrivacyProbe (Match and Merge)', 'dataspace': 'PrivacyProbe', 'dataset': 'PrivacyProbe',
    'dataModel': 'urn:ebx:publication:PrivacyProbe', 'subjectTable': '/root/Person', 'active': True}.items()}}]})
call('POST', PRIV + 'RegisteredTable', {'rows': [{'content': {'domain': {'content': DOMAIN}, 'tablePath': {'content': '/root/Person'},
                                                               'historized': {'content': True}, 'onErasure': {'content': 'ANONYMIZE'}}}]})
table = call('GET', PRIV + 'RegisteredTable?pageSize=5&filter=' + urllib.parse.quote(f"./domain='{DOMAIN}'"))['rows'][0]
tid = v(table, 'id')
fields = [('./lastName', 'IDENTITY', 'LAST_NAME'), ('./firstName', 'IDENTITY', 'FIRST_NAME'), ('./email', 'CONTACT', 'EMAIL'),
          ('./birthDate', 'IDENTITY', 'BIRTH_DATE')]
call('POST', PRIV + 'PersonalDataField', {'rows': [{'content': {'registeredTable': {'content': str(tid)}, 'fieldPath': {'content': p},
    'category': {'content': c}, 'identifierRole': {'content': r}, 'anonymizationRule': {'content': 'EMPTY'}, 'status': {'content': 'VALIDATED'}}}
    for p, c, r in fields]})
person = call('GET', PROBE + 'Person/1')['content']
last, first, email = v(person, 'lastName'), v(person, 'firstName'), v(person, 'email')
print('   probe person 1:', first, last, email)
requests = []

# 1. name + e-mail: the policy says SUSPECT, so a doubt even though the e-mail is identical
a1 = call('POST', INTAKE, {'type': 'ACCESS', 'channel': 'TEST-MAME', 'person': {'lastName': last, 'firstName': first, 'email': email}})
requests.append(a1['request'])
c1 = probe_candidate(a1)
check('name + e-mail: candidate #1 found in the probe domain', any(c['recordKey'] == '1' for c in c1), a1['identification']['candidates'])
check('name + e-mail: PROBABLE, as the policy says SUSPECT', any(c['recordKey'] == '1' and c['confidence'] == 'PROBABLE' for c in c1), c1)
check('name + e-mail: the policy\'s verdict is shown', any('Match and Merge : suspect' in c['matched'] for c in c1), c1)
check('name + e-mail: the request waits for a person', a1['identification']['status'] == 'AMBIGUOUS', a1['identification']['status'])

# 2. e-mail alone: the policy needs the last name, finds nobody; the rules' CERTAIN is lowered
a2 = call('POST', INTAKE, {'type': 'ACCESS', 'channel': 'TEST-MAME', 'person': {'email': email}})
requests.append(a2['request'])
c2 = probe_candidate(a2)
check('e-mail alone: PROBABLE, not recognised by the policy',
      any(c['recordKey'] == '1' and c['confidence'] == 'PROBABLE' and any('politique' in x for x in c['conflicts']) for c in c2), c2)
check('e-mail alone: not linked automatically', a2['identification']['status'] != 'AUTO', a2['identification']['status'])

# 3. the record's own key: stays CERTAIN in the probe domain
a3 = call('POST', INTAKE, {'type': 'ACCESS', 'channel': 'TEST-MAME', 'person': {'lastName': last, 'customerId': '1'}})
requests.append(a3['request'])
c3 = probe_candidate(a3)
check('customer number: CERTAIN in the probe domain', any(c['recordKey'] == '1' and c['confidence'] == 'CERTAIN' for c in c3), c3)

# cleanup
wfs = call('GET', WF + 'publications/PrivacyRequest/workflows?pageSize=200') or {}
time.sleep(3)   # a workflow terminated while its first token still runs leaves an orphan work item (RC4 product bug)
for w in wfs.get('rows', []):
    if any(f'"value": "{r}"' in json.dumps(w.get('dataContext')) for r in requests):
        call('POST', WF + f"workflows/{urllib.parse.quote(w['key'], safe='')}/actions/terminate", expect=(400, 404, 409))
subjects = set()
for r in requests:
    row = call('GET', PRIV + f'DataSubjectRequest/{r}')['content']
    if v(row, 'subject'):
        subjects.add(v(row, 'subject'))
    for c in call('GET', PRIV + 'MatchCandidate?pageSize=100&filter=' + urllib.parse.quote(f"./request='{r}'"))['rows']:
        call('DELETE', PRIV + f"MatchCandidate/{v(c, 'id')}")
    call('DELETE', PRIV + f'DataSubjectRequest/{r}')
for s in subjects:
    for p in call('GET', PRIV + 'SubjectPresence?pageSize=100&filter=' + urllib.parse.quote(f"./subject='{s}'"))['rows']:
        call('DELETE', PRIV + f"SubjectPresence/{v(p, 'id')}")
    call('DELETE', PRIV + f'DataSubject/{s}')
for f in call('GET', PRIV + f"PersonalDataField?pageSize=50&filter=" + urllib.parse.quote(f"./registeredTable='{tid}'"))['rows']:
    call('DELETE', PRIV + f"PersonalDataField/{v(f, 'id')}")
unregister()
print(f'{len(requests)} requests deleted, probe domain unregistered')
sys.exit(1 if failures else 0)
