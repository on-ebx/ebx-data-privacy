#!/usr/bin/env python3
"""End-to-end test (and demo) of lot 5 ter: one customer per jurisdiction, through the same channel.

  EBX_AUTHORIZATION='Basic …' international_test.py [--keep | --clean]

Nine B2C customers registered by the channel with their country of residence and language: France, Germany, Switzerland,
United Kingdom, California (two), Brazil, South Korea, China.
1. The same access request gives each its own due date (Korea 10 days, Brazil 15, Switzerland 30, France and the UK one
   month, California 45), and the dossier speaks the person's language (German, Portuguese…) and names their authority.
2. "Do not sell or share" (CCPA): the advertising partners' audience reaches the Californians without consent (opt-out
   model) and nobody in an opt-in jurisdiction without it; the Global Privacy Control signal of one Californian and the
   OPT_OUT_SALE request of the other take them out at once (15 business days to answer the request).
3. Transfers abroad: each person's transfers are checked under each regulation that frames them; the person living in
   China shows the gap (no PIPL safeguard for the CRM host in the United States), and the domain's gap list names it.
Workflows launched by the requests are terminated; everything is deleted unless --keep.
"""
import calendar, datetime, json, os, sys, time, urllib.error, urllib.parse, urllib.request

HOST = os.environ.get('EBX_URL', 'http://localhost:8080')
CONTRACT = HOST + '/ebx-privacy/rest/v1/contract'
PRIV = HOST + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/'
B2C = HOST + '/ebx-dataservices/rest/data/v1/BBtoCCustomers/BtoCCustomers/root/'
WF = HOST + '/ebx-dataservices/rest/workflow/v1/'
AUTH = os.environ['EBX_AUTHORIZATION']
MARK = 'intl-demo.example'


def call(method, url, body=None, ok_codes=()):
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
        if e.code in ok_codes:
            return None
        raise SystemExit(f'{method} {url} -> {e.code} {e.read().decode()[:1500]}')


def rpc(method, params):
    answer = call('POST', CONTRACT, {'jsonrpc': '2.0', 'id': 1, 'method': method, 'params': params})
    if 'result' not in answer:
        raise SystemExit(f'{method}: {answer}')
    return answer['result']


def c(value):
    return {'content': value}


def v(row, *path):
    node = row.get('content', row)
    for p in path:
        node = (node.get(p) or {}).get('content') if isinstance(node, dict) else None
    return node


failures = 0


def check(name, cond, detail=''):
    global failures
    failures += not cond
    print(('OK  ' if cond else 'FAIL') + ' ' + name + ('' if cond else '   ' + str(detail)[:700]))


def cleanup():
    customers = call('GET', B2C + 'Person?pageSize=100&filter=' + urllib.parse.quote(f"osd:contains-case-insensitive(./identification/email,'{MARK}')"))['rows']
    requests = call('GET', PRIV + 'DataSubjectRequest?pageSize=200&filter=' + urllib.parse.quote("./channel='TEST-INTL'"))['rows']
    ids = {str(v(r, 'id')) for r in requests}
    wfs = call('GET', WF + 'publications/PrivacyRequest/workflows?pageSize=500') or {}
    for w in wfs.get('rows', []):
        if any(e.get('name') == 'requestId' and e.get('value') in ids for e in (w.get('dataContext') or {}).get('entries', [])):
            call('POST', WF + f"workflows/{urllib.parse.quote(w['key'], safe='')}/actions/terminate", ok_codes=(400, 404, 409))
    for r in requests:
        for t in ('MatchCandidate', 'RequestExecution'):
            for row in call('GET', PRIV + f"{t}?pageSize=100&filter=" + urllib.parse.quote(f"./request='{v(r, 'id')}'"))['rows']:
                call('DELETE', PRIV + f"{t}/{v(row, 'id')}")
        call('DELETE', PRIV + f"DataSubjectRequest/{v(r, 'id')}")
    subjects = set()
    for row in customers:
        key = str(v(row, 'identification', 'id'))
        for p in call('GET', PRIV + 'SubjectPresence?pageSize=10&filter=' + urllib.parse.quote(f"./domain='BTOC_CUSTOMERS' and ./recordKey='{key}'"))['rows']:
            subjects.add(v(p, 'subject'))
    for s in subjects:
        for t in ('Consent', 'LegalHold', 'SystemReference', 'SubjectPresence'):
            for row in call('GET', PRIV + f'{t}?pageSize=100&filter=' + urllib.parse.quote(f"./subject='{s}'"))['rows']:
                call('DELETE', PRIV + f"{t}/{v(row, 'id')}")
        call('DELETE', PRIV + f'DataSubject/{s}')
    for row in customers:
        call('DELETE', B2C + f"Person/{v(row, 'identification', 'id')}", ok_codes=(404,))
    print(f'{len(customers)} customers, {len(subjects)} persons and {len(requests)} requests deleted (workflows terminated)')


if '--clean' in sys.argv:
    cleanup()
    sys.exit(0)
cleanup()

CUSTOMERS = [
    # key, last, first, country, language
    ('FR', 'Martin', 'Camille', 'FR', 'fr'),
    ('CH', 'Meier', 'Lukas', 'CH', 'de'),
    ('DE', 'Schmidt', 'Anna', 'DE', 'de'),
    ('GB', 'Smith', 'Oliver', 'GB', 'en'),
    ('CA1', 'Johnson', 'Emily', 'US-CA', 'en'),
    ('CA2', 'Lee', 'Jacob', 'US-CA', 'en'),
    ('BR', 'Souza', 'Ana', 'BR', 'pt'),
    ('KR', 'Kim', 'Minjun', 'KR', 'en'),
    ('CN', 'Zhang', 'Wei', 'CN', 'en'),
]
people = {}
for key, last, first, country, language in CUSTOMERS:
    email = f'{first.lower()}.{last.lower()}@{MARK}'
    created = call('POST', B2C + 'Person?includeDetails=true', {'rows': [{'content': {'identification': c({
        'household': c('1'), 'lastName': c(last), 'firstName': c(first), 'email': c([c(email)])})}}]})
    customer = (created.get('rows', [created])[0])['details'].rstrip('/').split('/')[-1]
    subject = rpc('subject.register', {'domain': 'BTOC_CUSTOMERS', 'recordKey': customer, 'residenceCountry': country, 'language': language})['subject']
    people[key] = {'customer': customer, 'subject': subject, 'email': email, 'last': last, 'country': country}
regs = {k: rpc('subject.status', {'subject': p['subject']}) and call('GET', PRIV + f"DataSubject/{p['subject']}")['content'] for k, p in people.items()}
regs = {k: sorted(x['content'] for x in (r['applicableRegulations']['content'] or [])) for k, r in regs.items()}
check('each person gets the regulation of their country', regs == {'FR': ['GDPR'], 'DE': ['GDPR'], 'CH': ['CH_FADP'], 'GB': ['UK_GDPR'], 'CA1': ['CCPA'],
      'CA2': ['CCPA'], 'BR': ['LGPD'], 'KR': ['PIPA'], 'CN': ['PIPL']}, regs)

# ---------------------------------------------------------------- 1. the same access request, six due dates
today = datetime.date.today()


def plus_months(d, n):
    m = d.month - 1 + n
    y, m = d.year + m // 12, m % 12 + 1
    return datetime.date(y, m, min(d.day, calendar.monthrange(y, m)[1]))


def plus_business_days(d, n):
    while n:
        d += datetime.timedelta(days=1)
        n -= d.weekday() < 5
    return d


EXPECTED = {'FR': plus_months(today, 1), 'DE': plus_months(today, 1), 'CH': today + datetime.timedelta(days=30), 'GB': plus_months(today, 1),
            'CA1': today + datetime.timedelta(days=45), 'BR': today + datetime.timedelta(days=15), 'KR': today + datetime.timedelta(days=10)}
dossiers = {}
for key in EXPECTED:
    p = people[key]
    opened = rpc('request.open', {'type': 'ACCESS', 'channel': 'TEST-INTL', 'identityVerified': True, 'country': p['country'],
                                  'person': {'email': p['email'], 'lastName': p['last']}})
    p['access'] = opened['request']
    check(f"{key}: identified at once, due {EXPECTED[key]}", opened['identification']['status'] == 'AUTO' and opened['dueDate'] == str(EXPECTED[key]),
          (opened['identification']['status'], opened['dueDate']))
    dossiers[key] = call('POST', HOST + f"/ebx-privacy/rest/v1/requests/{p['access']}/access-dossier")['text']
# register texts (authority names included) are read in English for any language other than French
for key, language_marker, authority in (('FR', 'Vos droits et vos recours', 'Commission nationale'), ('DE', 'Ihre Rechte und Rechtsbehelfe', 'Federal Commissioner for Data Protection'), ('CH', 'Ihre Rechte und Rechtsbehelfe', 'Federal Data Protection and Information Commissioner'),
                                         ('GB', 'Your rights and remedies', 'Information Commission'), ('CA1', 'Your rights and remedies', 'California Privacy Protection Agency'),
                                         ('BR', 'Os seus direitos e recursos', 'National Data Protection Authority of Brazil'), ('KR', 'Your rights and remedies', 'Personal Information Protection Commission')):
    check(f'{key}: dossier in the person\'s language, naming their authority', language_marker.upper() in dossiers[key] and authority in dossiers[key],
          dossiers[key][-700:])
check('FR: the transfer to Ireland explained in French (same legal area)', 'GDPR : dans le même espace juridique' in dossiers['FR'], dossiers['FR'][:1500])
check('CH: the transfer safeguards titled in German', 'Garantien für die Übermittlung' in dossiers['CH'], dossiers['CH'][:1500])
check('BR: the dossier gives the LGPD safeguard of the CRM transfer', 'LGPD : ' in dossiers['BR'] and 'ANPD' in dossiers['BR'], dossiers['BR'][:1500])

# ---------------------------------------------------------------- 2. sale or sharing (CCPA)
purpose = call('GET', PRIV + 'Purpose?pageSize=5&filter=' + urllib.parse.quote("./label='Partage avec des partenaires publicitaires'"))['rows']
share = str(v(purpose[0], 'id'))


def audience():
    a = rpc('consent.audience', {'domain': 'BTOC_CUSTOMERS', 'purpose': share})
    reasons = {x['recordKey']: x['reason'] for x in a['excluded']}
    return {k: ('allowed' if p['customer'] in a['allowed'] else reasons.get(p['customer'])) for k, p in people.items()}


before = audience()
check('advertising audience: the Californians are in without consent (opt-out model)', before['CA1'] == 'allowed' and before['CA2'] == 'allowed', before)
check('advertising audience: nobody of an opt-in jurisdiction without consent', all(before[k] == 'NO_CONSENT' for k in ('FR', 'DE', 'CH', 'GB', 'BR', 'KR', 'CN')), before)
gpc = rpc('consent.optOutOfSale', {'domain': 'BTOC_CUSTOMERS', 'recordKey': people['CA1']['customer'], 'signal': 'GPC'})
check('Global Privacy Control for CA1: refusal recorded and published', any(x['purpose'] == share and x['status'] == 'REFUSED'
      and (x.get('publication') or {}).get('published') for x in gpc['purposes']), gpc)
p = people['CA2']
opt = rpc('request.open', {'type': 'OPT_OUT_SALE', 'channel': 'TEST-INTL', 'identityVerified': True, 'country': 'US-CA',
                           'person': {'email': p['email'], 'lastName': p['last']}})
check('CA2 "Do not sell or share" request: due in 15 business days', opt['dueDate'] == str(plus_business_days(today, 15)), opt['dueDate'])
notes = v(call('GET', PRIV + f"DataSubjectRequest/{opt['request']}")['content'], 'internalNotes') or ''
check('CA2: the opt-out is applied as soon as the person is identified', 'Sharing with advertising partners' in notes, notes)   # a Californian: notes in English
after = audience()
check('advertising audience afterwards: both Californians out (CONSENT_REFUSED)', after['CA1'] == 'CONSENT_REFUSED' and after['CA2'] == 'CONSENT_REFUSED', after)
geo = str(v(call('GET', PRIV + 'Purpose?pageSize=5&filter=' + urllib.parse.quote("./label='Offres géolocalisées (localisation précise)'"))['rows'][0], 'id'))
lim = rpc('request.open', {'type': 'LIMIT_SENSITIVE', 'channel': 'TEST-INTL', 'identityVerified': True, 'country': 'US-CA',
                           'person': {'email': p['email'], 'lastName': p['last']}})
check('CA2 "Limit the use of my sensitive data": due in 15 business days', lim['dueDate'] == str(plus_business_days(today, 15)), lim['dueDate'])
ga = rpc('consent.audience', {'domain': 'BTOC_CUSTOMERS', 'purpose': geo})
greason = {x['recordKey']: x['reason'] for x in ga['excluded']}
check('geolocated offers: CA2 out once limited, CA1 still in (opt-out model)', greason.get(people['CA2']['customer']) == 'CONSENT_REFUSED'
      and people['CA1']['customer'] in ga['allowed'], (greason.get(people['CA2']['customer']), people['CA1']['customer'] in ga['allowed']))
news = rpc('consent.audience', {'domain': 'BTOC_CUSTOMERS', 'purpose': '9'})
check('the newsletter (no sale) still reaches CA1 under the opt-out model', people['CA1']['customer'] in news['allowed'])

# ---------------------------------------------------------------- 3. transfers abroad
def transfers(key):
    return {(t['recipient'][:20], t['regulation']): t['status'] for t in rpc('transfers.check', {'subject': people[key]['subject']})['transfers']}


cn, br, fr, ca = transfers('CN'), transfers('BR'), transfers('FR'), transfers('CA1')
check('CN: both transfers lack a PIPL safeguard', set(cn.values()) == {'GAP'} and len(cn) == 2, cn)
check('BR: both transfers covered under the LGPD (ANPD clauses)', set(br.values()) == {'COVERED'} and len(br) == 2, br)
check('FR: covered under the GDPR (DPF adequacy, Ireland inside the EEA)', set(fr.values()) == {'COVERED'} and len(fr) == 2, fr)
check('CA1: the CCPA frames no transfer, nothing to check', ca == {}, ca)
gaps = rpc('transfers.gaps', {'domain': 'BTOC_CUSTOMERS'})['gaps']
check("the domain's gap list names PIPL, with the Chinese resident", any(g['regulation'] == 'PIPL' and people['CN']['subject'] in g['persons'] for g in gaps), gaps)
print('   gaps of the domain:', [(g['recipient'][:30], g['regulation'], g['count']) for g in gaps])

if '--keep' not in sys.argv:
    cleanup()
sys.exit(1 if failures else 0)
