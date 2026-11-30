#!/usr/bin/env python3
"""End-to-end test (and demo) of lot 5 bis: a KYC domain whose legal hold keeps the KYC file while the rest is erased.

  EBX_AUTHORIZATION='Basic …' kyc_test.py [--keep | --clean]

What the KYC channel (the onboarding of a payment account) does, for two customers A and B:
  B2C customer created, subject.register, newsletter consent; KYC file (dataset Kyc, publication KycCompliance) with an
  identity document; subject.register of the KYC file onto the SAME person; legalHold.put AML_KYC on KYC_FILES,
  appliesTo ORIGIN_DOMAIN, 60 months after the end of the relation.
Screening against the French national register of asset freezes (DG Trésor, the real published file): B is made the
homonym of a person listed there, the alert is opened, the analyst closes it as a false positive.
A closes the account (legalHold.end: the hold ends five years later) and asks for erasure: the B2C data are erased,
history included; the KYC file, the document and nothing else are kept (decision PARTIAL, answer quoting the hold).
When the hold ends (released here, lot 7 will watch the end dates), a new request erases the KYC file too.
The Kyc dataset holds only what this test writes: a run (or --clean) removes every KYC file there with its person,
requests and B2C customer. --keep leaves the data for a demo.
"""
import json, os, re, subprocess, sys, time, unicodedata, urllib.error, urllib.parse, urllib.request

HOST = os.environ.get('EBX_URL', 'http://localhost:8080')
CONTRACT = HOST + '/ebx-privacy/rest/v1/contract'
PRIV = HOST + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/'
B2C = HOST + '/ebx-dataservices/rest/data/v1/BBtoCCustomers/BtoCCustomers/root/'
KYC = HOST + '/ebx-dataservices/rest/data/v1/BKyc/Kyc/root/'
REGISTER = 'https://gels-avoirs.dgtresor.gouv.fr/ApiPublic/api/v1/publication/derniere-publication-fichier-json'
AUTH = os.environ['EBX_AUTHORIZATION']
TODAY = time.strftime('%Y-%m-%d')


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


def created_key(answer):
    return (answer.get('rows', [answer])[0])['details'].rstrip('/').split('/')[-1]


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
    print(('OK  ' if cond else 'FAIL') + ' ' + name + ('' if cond else '   ' + str(detail)[:600]))


def cleanup():
    """Every KYC file of the Kyc dataset, with its documents, alerts, person, requests and B2C customer."""
    files = call('GET', KYC + 'KycFile?pageSize=500')['rows']
    for f in files:
        kyc_id, customer = str(v(f, 'id')), v(f, 'customerNumber')
        presences = call('GET', PRIV + 'SubjectPresence?pageSize=10&filter=' + urllib.parse.quote(f"./domain='KYC_FILES' and ./recordKey='{kyc_id}'"))['rows']
        for subject in {v(p, 'subject') for p in presences}:
            for p in call('GET', PRIV + 'SubjectPresence?pageSize=10&filter=' + urllib.parse.quote(f"./subject='{subject}' and ./domain='BTOC_CUSTOMERS'"))['rows']:
                call('DELETE', B2C + f"Person/{v(p, 'recordKey')}", ok_codes=(404,))
            for r in call('GET', PRIV + 'DataSubjectRequest?pageSize=50&filter=' + urllib.parse.quote(f"./subject='{subject}'"))['rows']:
                for e in call('GET', PRIV + 'RequestExecution?pageSize=100&filter=' + urllib.parse.quote(f"./request='{v(r, 'id')}'"))['rows']:
                    call('DELETE', PRIV + f"RequestExecution/{v(e, 'id')}")
                call('DELETE', PRIV + f"DataSubjectRequest/{v(r, 'id')}")
            for table in ('Consent', 'LegalHold', 'SystemReference', 'SubjectPresence'):
                for r in call('GET', PRIV + f'{table}?pageSize=100&filter=' + urllib.parse.quote(f"./subject='{subject}'"))['rows']:
                    call('DELETE', PRIV + f"{table}/{v(r, 'id')}")
            call('DELETE', PRIV + f'DataSubject/{subject}')
        for table in ('ScreeningAlert', 'IdentityDocument'):
            for r in call('GET', KYC + f'{table}?pageSize=100&filter=' + urllib.parse.quote(f"./kycFile='{kyc_id}'"))['rows']:
                call('DELETE', KYC + f"{table}/{v(r, 'id')}")
        call('DELETE', KYC + f'KycFile/{kyc_id}')
        if customer and customer.isdigit():
            call('DELETE', B2C + f'Person/{customer}', ok_codes=(404,))
    print(f'{len(files)} KYC file(s) deleted with their documents, alerts, persons, requests and B2C customers')


if '--clean' in sys.argv:
    cleanup()
    sys.exit(0)
cleanup()


# ---------------------------------------------------------------- the freeze register (real file)
def norm(text):
    text = unicodedata.normalize('NFKD', text or '').encode('ascii', 'ignore').decode().upper()
    return ' '.join(sorted(re.sub(r'[^A-Z ]', ' ', text).split()))


started = time.time()
# curl, not urllib: it checks the certificate against the system's trust store (python.org builds ship without one)
register = json.loads(subprocess.run(['curl', '-sf', '-m', '60', REGISTER], check=True, capture_output=True).stdout.decode('utf-8'))
entries = register['Publications']['PublicationDetail']
listed = {}
homonym = None
for e in entries:
    if e.get('Nature') != 'Personne physique':
        continue
    first = next((d['Valeur'][0].get('Prenom') for d in e.get('RegistreDetail', []) if d.get('TypeChamp') == 'PRENOM' and d.get('Valeur')), None)
    names = [norm(f"{e['Nom']} {first or ''}")]
    for d in e.get('RegistreDetail', []):
        if d.get('TypeChamp') == 'ALIAS':
            names += [norm(a.get('Alias', '')) for a in d.get('Valeur', [])]
    for n in names:
        if n:
            listed.setdefault(n, e)
    if homonym is None and first:
        homonym = (e['Nom'].title(), first.title(), e['IdRegistre'])
print(f"   register of {register['Publications']['DatePublication'][:10]}: {len(entries)} entries, read in {time.time() - started:.1f} s;"
      f" B is the homonym of entry {homonym[2]}")


def screen(kyc_id, last, first):
    hit = listed.get(norm(f'{last} {first}'))
    if hit:
        call('POST', KYC + 'ScreeningAlert', {'rows': [{'content': {'kycFile': c(kyc_id), 'screenedAt': c(time.strftime('%Y-%m-%dT%H:%M:%S.000')),
            'listName': c('Registre national des gels (DG Trésor)'), 'registryId': c(str(hit['IdRegistre'])), 'matchedName': c(hit['Nom']),
            'score': c(100), 'status': c('OPEN')}}]})
    return hit


# ---------------------------------------------------------------- onboarding
def onboard(last, first, birth, doc_number):
    customer = created_key(call('POST', B2C + 'Person?includeDetails=true', {'rows': [{'content': {'identification': c({
        'household': c('1'), 'lastName': c(last), 'firstName': c(first), 'birthDate': c(birth),
        'email': c([c(f'{first.lower()}.{last.lower()}.kyc@example.org'.replace(' ', ''))])})}}]}))
    subject = rpc('subject.register', {'domain': 'BTOC_CUSTOMERS', 'recordKey': customer, 'residenceCountry': 'FR', 'lastContact': TODAY})['subject']
    rpc('consent.record', {'domain': 'BTOC_CUSTOMERS', 'recordKey': customer, 'purpose': '9', 'status': 'GRANTED', 'textVersion': '1', 'channel': 'onboarding-web'})
    kyc_id = created_key(call('POST', KYC + 'KycFile?includeDetails=true', {'rows': [{'content': {
        'customerNumber': c(customer), 'lastName': c(last), 'firstName': c(first), 'birthDate': c(birth), 'birthPlace': c('Lyon'),
        'nationality': c('FR'), 'residenceCountry': c('FR'), 'occupation': c('Ingénieure'), 'fundsOrigin': c('Salaires'),
        'pep': c(False), 'riskLevel': c('LOW'), 'status': c('VALIDATED'), 'openedAt': c(TODAY), 'lastReview': c(TODAY), 'nextReview': c('2029-10-22')}}]}))
    call('POST', KYC + 'IdentityDocument', {'rows': [{'content': {'kycFile': c(kyc_id), 'documentType': c('ID_CARD'), 'documentNumber': c(doc_number),
        'issuingCountry': c('FR'), 'expiryDate': c('2033-05-31'), 'verifiedAt': c(time.strftime('%Y-%m-%dT%H:%M:%S.000')),
        'verificationMethod': c('REMOTE_PROVIDER'), 'scanReference': c(f'idnow://session/{doc_number}')}}]})
    joined = rpc('subject.register', {'domain': 'KYC_FILES', 'recordKey': kyc_id, 'subject': subject})
    hold = rpc('legalHold.put', {'domain': 'KYC_FILES', 'recordKey': kyc_id, 'reason': 'AML_KYC', 'country': 'FR', 'durationMonths': 60,
                                 'legalReference': 'Code monétaire et financier, art. L561-12', 'appliesTo': 'ORIGIN_DOMAIN'})
    return {'customer': customer, 'subject': subject, 'kyc': kyc_id, 'joined': joined, 'hold': hold, 'last': last, 'first': first, 'doc': doc_number}


A = onboard('Kycdemo', 'Alice', '1988-03-14', 'X4RT2K9P1')
B = onboard(homonym[0], homonym[1], '1990-01-01', 'Y7QW3M2Z8')
print(f"   A: customer {A['customer']}, KYC file {A['kyc']}; B: customer {B['customer']}, KYC file {B['kyc']}")
check('A: the KYC file joins the person of the B2C customer', A['joined'] == {'subject': A['subject'], 'created': False}, A['joined'])
check('A: AML hold on the KYC domain only, no end date yet', A['hold']['appliesTo'] == 'ORIGIN_DOMAIN' and A['hold']['originDomain'] == 'KYC_FILES'
      and A['hold']['endDate'] is None, A['hold'])
status = rpc('subject.status', {'subject': A['subject']})
check('A: one person, present in both domains', sorted(p['domain'] for p in status['presences']) == ['BTOC_CUSTOMERS', 'KYC_FILES'], status['presences'])

# ---------------------------------------------------------------- screening
check('screening: A is not on the freeze register', screen(A['kyc'], A['last'], A['first']) is None)
hit = screen(B['kyc'], B['last'], B['first'])
alerts = call('GET', KYC + 'ScreeningAlert?pageSize=10&filter=' + urllib.parse.quote(f"./kycFile='{B['kyc']}'"))['rows']
check('screening: B, homonym of a listed person, gets an OPEN alert', hit is not None and len(alerts) == 1 and v(alerts[0], 'status') == 'OPEN', alerts)
call('PUT', KYC + f"ScreeningAlert/{v(alerts[0], 'id')}", {'content': {'status': c('FALSE_POSITIVE'), 'decidedBy': c('analyste.lcbft'),
    'note': c('Homonyme : date et lieu de naissance différents de la fiche du registre')}})

# ---------------------------------------------------------------- A closes the account, then asks for erasure
call('PUT', B2C + f"Person/{A['customer']}", {'content': {'identification': c({'email': c([c('alice.nouvelle.adresse@example.org')])})}})
call('PUT', KYC + f"KycFile/{A['kyc']}", {'content': {'status': c('CLOSED'), 'relationEnd': c(TODAY)}})
end = rpc('legalHold.end', {'domain': 'KYC_FILES', 'recordKey': A['kyc'], 'relationEnd': TODAY})
check('closure: the KYC hold runs five years after the end of the relation', [h['endDate'][:4] for h in end['legalHolds']] == [str(int(TODAY[:4]) + 5)], end)


def erase(subject):
    call('POST', PRIV + 'DataSubjectRequest', {'rows': [{'content': {'requestType': c('ERASURE'), 'channel': c('TEST-KYC'), 'subject': c(subject),
        'receivedAt': c(time.strftime('%Y-%m-%dT%H:%M:%S.000')),
        'identityVerifiedAt': c(time.strftime('%Y-%m-%dT%H:%M:%S.000'))}}]})
    request = str(max(v(r, 'id') for r in call('GET', PRIV + 'DataSubjectRequest?pageSize=50&filter=' + urllib.parse.quote(f"./subject='{subject}'"))['rows']))
    return request, call('POST', HOST + f'/ebx-privacy/rest/v1/requests/{request}/erasure?execute=true')


request1, done = erase(A['subject'])
b2c = call('GET', B2C + f"Person/{A['customer']}")['content']['identification']['content']
kyc = call('GET', KYC + f"KycFile/{A['kyc']}")['content']
doc = call('GET', KYC + 'IdentityDocument?pageSize=5&filter=' + urllib.parse.quote(f"./kycFile='{A['kyc']}'"))['rows'][0]
check('first erasure: PARTIAL', done.get('decision') == 'PARTIAL', done.get('decision'))
check('first erasure: B2C customer erased (name emptied)', not v(b2c, 'lastName') and not v(b2c, 'firstName'), b2c)
check('first erasure: KYC file kept as it was', v(kyc, 'lastName') == 'Kycdemo' and v(kyc, 'birthPlace') == 'Lyon', kyc)
check('first erasure: identity document kept', v(doc, 'documentNumber') == A['doc'], doc)
check('first erasure: the answer quotes the hold on the KYC domain', 'KYC_FILES' in (done.get('answer') or '') or 'AML_KYC' in (done.get('answer') or ''),
      (done.get('answer') or '')[:400])
executions = call('GET', PRIV + 'RequestExecution?pageSize=50&filter=' + urllib.parse.quote(f"./request='{request1}'"))['rows']
kept = [v(e, 'message') for e in executions if v(e, 'action') == 'NONE_LEGAL_HOLD']
check('first erasure: the three KYC tables traced as kept under the hold', len(kept) == 3, [(v(e, 'action'), (v(e, 'message') or '')[:60]) for e in executions])
audience = rpc('consent.audience', {'domain': 'BTOC_CUSTOMERS', 'purpose': '9'})
reason = {x['recordKey']: x['reason'] for x in audience['excluded']}
check('newsletter: A excluded once partially anonymized, B still in', reason.get(A['customer']) == 'PERSON_PARTIALLY_ANONYMIZED'
      and B['customer'] in audience['allowed'], (reason.get(A['customer']), B['customer'] in audience['allowed']))

# ---------------------------------------------------------------- the hold comes to its end: the rest goes
rpc('legalHold.release', {'hold': A['hold']['hold']})
request2, done2 = erase(A['subject'])
kyc = call('GET', KYC + f"KycFile/{A['kyc']}")['content']
doc = call('GET', KYC + 'IdentityDocument?pageSize=5&filter=' + urllib.parse.quote(f"./kycFile='{A['kyc']}'"))['rows'][0]
check('after the hold: FULL erasure', done2.get('decision') == 'FULL', done2.get('decision'))
check('after the hold: KYC file anonymized (name masked, mandatory; birth date kept to the year)', v(kyc, 'lastName') in (None, '', '***') and (v(kyc, 'birthDate') or '').startswith('1988'), kyc)
check('after the hold: document number replaced by a token', (v(doc, 'documentNumber') or '').startswith('anon-'), v(doc, 'documentNumber'))
check('after the hold: the person is ANONYMIZED', rpc('subject.status', {'subject': A['subject']})['status'] == 'ANONYMIZED')
check('B untouched: KYC file and customer as they were', call('GET', KYC + f"KycFile/{B['kyc']}")['content']['lastName']['content'] == B['last'])

if '--keep' not in sys.argv:
    cleanup()
sys.exit(1 if failures else 0)
