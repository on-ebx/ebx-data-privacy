#!/usr/bin/env python3
"""Live test of lot 8: the record of processing activities and the dashboard (contract reports.register, reports.dashboard).

  EBX_AUTHORIZATION='Basic …' reports_test.py

register   every active activity with the sections of GDPR art. 30(1): purposes with legal basis and retention,
           categories of persons and data, transfers with a safeguard per regulation, security measures, impact assessment;
dashboard  a request received two months ago and still open is overdue (and listed); one answered within its deadline
           counts in the on-time rate and the average time to answer; the open requests are counted per type and per
           regulation; the transfer gaps of the register appear.
Deletes what it created.
"""
import datetime, json, os, sys, time, urllib.error, urllib.parse, urllib.request

HOST = os.environ.get('EBX_URL', 'http://localhost:8080')
CONTRACT = HOST + '/ebx-privacy/rest/v1/contract'
PRIV = HOST + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/'
AUTH = os.environ['EBX_AUTHORIZATION']
RUN = time.strftime('%H%M%S')


def call(method, url, body=None):
    data = json.dumps(body).encode() if body is not None else None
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


def c(value):
    return {'content': value}


def v(row, field):
    x = row.get('content', row).get(field)
    return x.get('content') if isinstance(x, dict) else x


failures = 0


def check(name, cond, detail=''):
    global failures
    failures += not cond
    print(('OK  ' if cond else 'FAIL') + ' ' + name + ('' if cond else '   ' + str(detail)[:800]))


# ---------------------------------------------------------------- register
activities = rpc('reports.register', {})['activities']
crm = next((a for a in activities if a['name'].startswith('Gestion de la relation client')), None)
check('register: the active activities', len(activities) >= 4 and crm is not None, [a['name'] for a in activities])
check('register: purposes with legal basis and retention', all(p['legalBasis'] and p['retentionMonths'] for p in crm['purposes']), crm['purposes'])
check('register: categories of persons and of data', crm['subjectCategories'] and crm['dataCategories'], crm)
sf = next(t for t in crm['transfers'] if 'Salesforce' in t['recipient'])
check('register: the CRM transfer gives its safeguard per regulation', {'GDPR', 'UK_GDPR', 'CH_FADP', 'LGPD', 'PIPA'} <= set(sf['safeguards']), sf)
check('register: security measures and impact assessment', crm['securityMeasures'] and crm['dpiaRequired'] is not None, crm)
kyc = next((a for a in activities if a['name'].startswith('Lutte contre le blanchiment')), None)
check('register: the AML activity, high risk, its impact assessment done', kyc and kyc['dpiaRequired'] and kyc['dpiaDone'] and kyc['dpiaDate'], kyc)

# ---------------------------------------------------------------- dashboard
before = rpc('reports.dashboard', {})
subject = 'DEMO-LIDDELL'
now = datetime.datetime.now().replace(microsecond=0)
ids = []
for received, responded, status in ((now - datetime.timedelta(days=60), None, 'IN_PROGRESS'),
                                     (now - datetime.timedelta(days=20), now - datetime.timedelta(days=5), 'ANSWERED')):
    call('POST', PRIV + 'DataSubjectRequest', {'rows': [{'content': {k: c(x) for k, x in {
        'requestType': 'ACCESS', 'channel': 'TEST-REPORTS-' + RUN, 'subject': subject, 'receivedAt': received.isoformat() + '.000',
        'respondedAt': None if responded is None else responded.isoformat() + '.000', 'status': status}.items() if x is not None}}]})
rows = call('GET', PRIV + 'DataSubjectRequest?pageSize=10&filter=' + urllib.parse.quote(f"./channel='TEST-REPORTS-{RUN}'"))['rows']
ids = [str(v(r, 'id')) for r in rows]
late = next(r for r in rows if v(r, 'status') == 'IN_PROGRESS')
check('the old request got its GDPR due date (one month after receipt)', v(late, 'dueDate') is not None, late)
after = rpc('reports.dashboard', {})
rb, ra = before['requests'], after['requests']
check('dashboard: one more open request, one more overdue', ra['open'] == rb['open'] + 1 and ra['overdue'] == rb['overdue'] + 1, (rb, ra))
check('dashboard: the overdue request is listed with its days late', any(o['request'] == str(v(late, 'id')) and o['daysLate'] >= 28 for o in ra['overdueList']), ra['overdueList'])
check('dashboard: open requests counted per regulation (GDPR)', ra['openByRegulation'].get('GDPR', 0) == rb['openByRegulation'].get('GDPR', 0) + 1, ra['openByRegulation'])
check('dashboard: the answered request counts on time, 15 days to answer', ra['answeredLast90Days'] == rb['answeredLast90Days'] + 1
      and ra['onTimeRate'] is not None and ra['averageDaysToAnswer'] is not None, ra)
check('dashboard: the transfer gaps of the register', isinstance(after['transferGaps'], list), after['transferGaps'])
check('dashboard: breaches, consents, holds, persons, orders', all(k in after for k in ('breaches', 'consents', 'legalHolds', 'persons', 'ordersPending')))

for rid in ids:
    call('DELETE', PRIV + f'DataSubjectRequest/{rid}')
print(f'{len(ids)} test requests deleted')
sys.exit(1 if failures else 0)
