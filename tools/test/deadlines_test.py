#!/usr/bin/env python3
"""Live test of the due-date triggers of /root/DataSubjectRequest (dataset Privacy).

  EBX_AUTHORIZATION='Basic …' deadlines_test.py

Inserts requests marked channel=TEST-DEADLINES, compares dueDate / extendedDueDate with dates computed here
independently, then deletes them. Prints one line per case and exits 1 on any difference.
"""
import datetime as dt, json, os, sys, urllib.error, urllib.parse, urllib.request

BASE = os.environ.get('EBX_URL', 'http://localhost:8080') + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/DataSubjectRequest'
AUTH = os.environ['EBX_AUTHORIZATION']
MARK = 'TEST-DEADLINES'


def call(method, url, body=None):
    request = urllib.request.Request(url, data=json.dumps(body).encode() if body is not None else None, method=method)
    request.add_header('Authorization', AUTH)
    request.add_header('Accept', 'application/json')
    if body is not None:
        request.add_header('Content-Type', 'application/json')
    try:
        with urllib.request.urlopen(request, timeout=120) as response:
            text = response.read().decode()
            return json.loads(text) if text.strip() else None
    except urllib.error.HTTPError as e:
        raise SystemExit(f'{method} {url} -> {e.code} {e.read().decode()[:1200]}')


def months(d, n):
    m = d.month - 1 + n
    y, m = d.year + m // 12, m % 12 + 1
    import calendar
    return dt.date(y, m, min(d.day, calendar.monthrange(y, m)[1]))


def business(d, n):
    while n:
        d += dt.timedelta(days=1)
        if d.weekday() < 5:
            n -= 1
    return d


R = dt.date(2026, 10, 20)
CASES = [   # name, type, regulations, receivedAt, identityVerifiedAt, pauses, extended, expected due, expected extended
    ('GDPR access', 'ACCESS', ['GDPR'], R, None, [], False, months(R, 1), None),
    ('UK access, identity late, 5-day pause', 'ACCESS', ['UK_GDPR'], R, dt.date(2026, 10, 25),
     [('2026-10-26T10:00:00.000', '2026-10-31T10:00:00.000')], False, months(dt.date(2026, 10, 25), 1) + dt.timedelta(days=5), None),
    ('UK erasure, identity late (start moves, no pause right)', 'ERASURE', ['UK_GDPR'], R, dt.date(2026, 10, 25),
     [('2026-10-26T10:00:00.000', '2026-10-31T10:00:00.000')], False, months(dt.date(2026, 10, 25), 1), None),
    ('Swiss access', 'ACCESS', ['CH_FADP'], R, None, [], False, R + dt.timedelta(days=30), None),
    ('GDPR + Swiss: shortest wins', 'ACCESS', ['GDPR', 'CH_FADP'], R, None, [], False, R + dt.timedelta(days=30), None),
    ('CCPA opt-out, business days', 'OPT_OUT_SALE', ['CCPA'], R, None, [], False, business(R, 15), None),
    ('PIPL access: no legal deadline', 'ACCESS', ['PIPL'], R, None, [], False, None, None),
    ('GDPR access extended', 'ACCESS', ['GDPR'], R, None, [], True, months(R, 1), months(months(R, 1), 2)),
]


def body(case):
    name, rtype, regs, received, verified, pauses, extended, *_ = case
    content = {'requestType': {'content': rtype}, 'channel': {'content': MARK}, 'internalNotes': {'content': name},
               'regulations': {'content': [{'content': r} for r in regs]},
               'receivedAt': {'content': received.isoformat() + 'T09:00:00.000'}, 'extended': {'content': extended}}
    if verified:
        content['identityVerifiedAt'] = {'content': verified.isoformat() + 'T15:00:00.000'}
    if pauses:
        content['pauses'] = {'content': [{'content': {'pausedFrom': {'content': f}, 'pausedTo': {'content': t}}} for f, t in pauses]}
    return {'content': content}


def stored():
    page = call('GET', BASE + '?pageSize=100&filter=' + urllib.parse.quote(f"./channel='{MARK}'"))
    return {r['content']['internalNotes']['content']: r for r in page['rows']}


def value(row, field):
    return (row['content'].get(field) or {}).get('content')


failures = 0
call('POST', BASE, {'rows': [body(c) for c in CASES[:-1]]})   # the extended case is created plain, then modified
call('POST', BASE, {'rows': [body(CASES[-1][:6] + (False,) + CASES[-1][7:])]})
rows = stored()
key = value(rows[CASES[-1][0]], 'id')
call('PUT', f'{BASE}/{key}', {'content': {'extended': {'content': True}}})   # exercises the beforeModify trigger
rows = stored()
for case in CASES:
    row = rows[case[0]]
    got = (value(row, 'dueDate'), value(row, 'extendedDueDate'))
    want = (case[7].isoformat() if case[7] else None, case[8].isoformat() if case[8] else None)
    ok = got == want
    failures += not ok
    print(('OK  ' if ok else 'FAIL') + f' {case[0]}: due {got[0]} / extended {got[1]}' + ('' if ok else f'   expected {want}'))
for row in rows.values():
    call('DELETE', f'{BASE}/{value(row, "id")}')
print(f'{len(rows)} test requests deleted')
sys.exit(1 if failures else 0)
