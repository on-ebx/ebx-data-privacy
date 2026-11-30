#!/usr/bin/env python3
"""End-to-end test (and demo) of lot 7a: a data breach across eight countries and its notification calendar.

  EBX_AUTHORIZATION='Basic …' breach_test.py [--keep | --clean]

--keep leaves the breach at its starting point for a demo (ordinary risk, eight countries, calendar computed, nothing notified).

Unauthorised access to the e-mailing tool, discovered ten hours ago, contact and identity data of customers in France
(12,000), Germany (2,500), Switzerland (800), the UK (3,400), California (650), Brazil (2,100), South Korea (1,500) and
China (40). breach.plan gives, per regulation:
  GDPR   one notification to the lead authority (CNIL: one-stop shop), France and Germany together, 72 h;
  UK     the Information Commission, 72 h;           Switzerland  not required while the risk is not high;
  CCPA   a copy to the California Attorney General (more than 500 residents), the persons within 30 days;
  LGPD   ANPD within 3 business days, the persons too;  PIPA  PIPC within 72 h (1,000 persons or more);
  PIPL   CAC immediately: already overdue.
The risk then turns high (bank details found in the extract): Switzerland must be notified, and the persons under
the GDPR and the UK GDPR informed, in the same notifications (no duplicate). The UK is notified on time; China late,
refused without the reasons of the delay, accepted with them (NOTIFIED_LATE, set by the data model's trigger); a late
date typed without reasons is flagged by the model's constraint. Korea taken out of the scope loses its unsent
notification; China, already notified, keeps its own.
"""
import datetime, json, os, sys, time, urllib.error, urllib.parse, urllib.request

HOST = os.environ.get('EBX_URL', 'http://localhost:8080')
CONTRACT = HOST + '/ebx-privacy/rest/v1/contract'
PRIV = HOST + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/'
AUTH = os.environ['EBX_AUTHORIZATION']
TITLE = 'Accès non autorisé à l\'outil d\'e-mailing'


def call(method, url, body=None, ok_codes=(), headers=None):
    data = json.dumps(body).encode() if body is not None else (b'{}' if method == 'POST' else None)
    request = urllib.request.Request(url, data=data, method=method)
    request.add_header('Authorization', AUTH)
    request.add_header('Accept', 'application/json')
    for k, val in (headers or {}).items():
        request.add_header(k, val)
    if data is not None:
        request.add_header('Content-Type', 'application/json')
    try:
        with urllib.request.urlopen(request, timeout=300) as response:
            text = response.read().decode()
            return json.loads(text) if text.strip() else None
    except urllib.error.HTTPError as e:
        if e.code in ok_codes:
            return {'http': e.code, 'body': e.read().decode()}
        raise SystemExit(f'{method} {url} -> {e.code} {e.read().decode()[:1500]}')


def rpc(method, params):
    return call('POST', CONTRACT, {'jsonrpc': '2.0', 'id': 1, 'method': method, 'params': params})


def ok(answer):
    if 'result' not in answer:
        raise SystemExit(f'unexpected: {answer}')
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
    print(('OK  ' if cond else 'FAIL') + ' ' + name + ('' if cond else '   ' + str(detail)[:900]))


def cleanup():
    breaches = call('GET', PRIV + 'DataBreach?pageSize=50&filter=' + urllib.parse.quote(f"./title='{TITLE.replace(chr(39), chr(39) * 2)}'"))['rows']
    for b in breaches:
        for t in ('BreachNotification', 'BreachScope'):
            for row in call('GET', PRIV + f"{t}?pageSize=100&filter=" + urllib.parse.quote(f"./breach='{v(b, 'id')}'"))['rows']:
                call('DELETE', PRIV + f"{t}/{v(row, 'id')}")
        call('DELETE', PRIV + f"DataBreach/{v(b, 'id')}")
    print(f'{len(breaches)} test breach(es) deleted with their scope and notifications')


if '--clean' in sys.argv:
    cleanup()
    sys.exit(0)
cleanup()

SCOPE = {'FR': 12000, 'DE': 2500, 'CH': 800, 'GB': 3400, 'US-CA': 650, 'BR': 2100, 'KR': 1500, 'CN': 40}


def create_breach(discovered):
    """The breach as the DPO enters it: discovered ten hours ago, ordinary risk, eight countries in its scope."""
    call('POST', PRIV + 'DataBreach', {'rows': [{'content': {'title': c(TITLE), 'discoveredAt': c(discovered.isoformat() + '.000'),
        'breachType': c('CONFIDENTIALITY'), 'riskLevel': c('RISK'), 'systems': c("Outil d'e-mailing (prestataire)"),
        'description': c("Identifiants d'un compte administrateur du prestataire d'e-mailing utilisés depuis l'étranger ; export de la base des contacts."),
        'categories': c([c('CONTACT'), c('IDENTITY')]), 'subjectCount': c(22990)}}]})
    created = str(v(call('GET', PRIV + 'DataBreach?pageSize=5&filter=' + urllib.parse.quote(f"./title='{TITLE.replace(chr(39), chr(39) * 2)}'"))['rows'][0], 'id'))
    call('POST', PRIV + 'BreachScope', {'rows': [{'content': {'breach': c(created), 'country': c(k), 'persons': c(n)}} for k, n in SCOPE.items()]})
    return created


discovered = datetime.datetime.now().replace(microsecond=0) - datetime.timedelta(hours=10)
breach = create_breach(discovered)
print(f'   breach {breach}, discovered {discovered}')


def calendar(answer):
    return {line['regulation']: line for line in ok(answer)['calendar']}


def at(hours=0, days=0):
    # hours are elapsed time (a deadline crossing a change of clock moves by an hour), days are calendar days
    elapsed = (discovered.astimezone() + datetime.timedelta(hours=hours)).astimezone().replace(tzinfo=None)
    return (elapsed + datetime.timedelta(days=days)).isoformat()


def business_days(n):
    d = discovered
    while n:
        d += datetime.timedelta(days=1)
        n -= d.weekday() < 5
    return d.isoformat()


cal = calendar(rpc('breach.plan', {'breach': breach}))
print('   calendar:', [(r, l['authority'], l['status'], l['dueAt']) for r, l in cal.items()])
gdpr, uk, ch, ccpa, lgpd, pipa, pipl = (cal.get(k, {}) for k in ('GDPR', 'UK_GDPR', 'CH_FADP', 'CCPA', 'LGPD', 'PIPA', 'PIPL'))
check('GDPR: one notification to the CNIL for France and Germany, 72 h', gdpr.get('authority') == 'CNIL' and gdpr.get('persons') == 14500
      and gdpr.get('dueAt') == at(72) and gdpr.get('status') == 'TO_NOTIFY' and set(gdpr.get('countries', '').split(', ')) == {'FR', 'DE'}, gdpr)
check('UK: Information Commission, 72 h, persons not yet', uk.get('authority') == 'UK_IC' and uk.get('dueAt') == at(72) and not uk.get('subjectsRequired'), uk)
check('Switzerland: not required while the risk is not high', ch.get('status') == 'NOT_REQUIRED', ch)
check('CCPA: copy to the Attorney General (650 > 500), persons within 30 days', ccpa.get('authority') == 'US_CA_AG' and ccpa.get('status') == 'TO_NOTIFY'
      and ccpa.get('subjectsRequired') and ccpa.get('subjectsDueAt') == at(days=30), ccpa)
check('LGPD: ANPD within 3 business days, persons too', lgpd.get('authority') == 'BR_ANPD' and lgpd.get('dueAt') == business_days(3) and lgpd.get('subjectsRequired'), lgpd)
check('PIPA: PIPC within 72 h (1,500 persons), persons within 3 days', pipa.get('authority') == 'KR_PIPC' and pipa.get('dueAt') == at(72)
      and pipa.get('subjectsDueAt') == at(days=3), pipa)
check('PIPL: CAC immediately, already overdue', pipl.get('authority') == 'CN_CAC' and pipl.get('status') == 'OVERDUE' and pipl.get('hoursLeft') <= -9, pipl)
ids = {k: l['notification'] for k, l in cal.items()}

# the risk turns high: bank details found in the extract
call('PUT', PRIV + f'DataBreach/{breach}', {'content': {'riskLevel': c('HIGH_RISK'), 'categories': c([c('CONTACT'), c('IDENTITY'), c('FINANCIAL')])}})
cal = calendar(rpc('breach.plan', {'breach': breach}))
check('high risk: Switzerland must now be notified (without delay, no fixed deadline)', cal['CH_FADP']['status'] == 'TO_NOTIFY' and cal['CH_FADP']['dueAt'] is None, cal['CH_FADP'])
check('high risk: persons to inform under the GDPR and the UK GDPR', cal['GDPR']['subjectsRequired'] and cal['UK_GDPR']['subjectsRequired'])
check('recomputed in place: the same notifications, no duplicate', {k: l['notification'] for k, l in cal.items()} == ids, cal.keys())

# the UK on time, China late
uk = ok(rpc('breach.notified', {'notification': ids['UK_GDPR'], 'reference': 'ICO-IR-2026-55187'}))['notification']
check('UK notified on time: NOTIFIED (set by the trigger), reference kept', uk['status'] == 'NOTIFIED' and uk['reference'] == 'ICO-IR-2026-55187', uk)
refused = rpc('breach.notified', {'notification': ids['PIPL']})
check('China late without reasons: refused', refused.get('error', {}).get('data', {}).get('type') == 'INVALID_PARAMS', refused)
cn = ok(rpc('breach.notified', {'notification': ids['PIPL'], 'reference': 'CAC-2026-10-0093',
                                'lateReason': "Résidents chinois identifiés dans l'extrait 9 h après la découverte ; notification faite dès l'identification."}))['notification']
check('China with the reasons: NOTIFIED_LATE', cn['status'] == 'NOTIFIED_LATE' and cn['lateReason'], cn)
pip = ok(rpc('breach.subjectsInformed', {'notification': ids['PIPL']}))['notification']
check('China: persons informed recorded', pip['subjectsInformedAt'] is not None, pip)

# a late date typed in the form without reasons: the model's constraint flags it
late = (datetime.datetime.now() + datetime.timedelta(days=10)).replace(microsecond=0).isoformat() + '.000'
call('PUT', PRIV + f"BreachNotification/{ids['LGPD']}", {'content': {'notifiedAt': c(late)}}, ok_codes=(400, 403, 422))
report = call('GET', HOST + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy?includeValidation=true', headers={'Accept-Language': 'fr-FR'})
messages = [m.get('message') or '' for m in (report.get('validation') or [])]
check('a late date without reasons is flagged by the model (motifs du retard)', any('motifs du retard' in m for m in messages), messages[:10])
call('PUT', PRIV + f"BreachNotification/{ids['LGPD']}", {'content': {'notifiedAt': c(None)}})

# Korea out of the scope: its unsent notification goes; China, notified, stays
for row in call('GET', PRIV + 'BreachScope?pageSize=20&filter=' + urllib.parse.quote(f"./breach='{breach}' and (./country='KR' or ./country='CN')"))['rows']:
    call('DELETE', PRIV + f"BreachScope/{v(row, 'id')}")
cal = calendar(rpc('breach.plan', {'breach': breach}))
check('scope without Korea and China: PIPA dropped, PIPL kept as notified', 'PIPA' not in cal and cal.get('PIPL', {}).get('status') == 'NOTIFIED_LATE', list(cal))

cleanup()
if '--keep' in sys.argv:
    # the demo starts where the DPO does: the breach entered, its calendar computed, nothing notified yet (docs/DEMO.md path 4)
    demo = create_breach(datetime.datetime.now().replace(microsecond=0) - datetime.timedelta(hours=10))
    ok(rpc('breach.plan', {'breach': demo}))
    print(f'   demo breach {demo} left at its starting point (risk, eight countries, calendar computed)')
sys.exit(1 if failures else 0)
