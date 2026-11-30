#!/usr/bin/env python3
"""The customer portal of the demo: the calls a channel makes, one command each (docs/DEMO.md, the demo scenario pages).

  EBX_AUTHORIZATION='Basic …' portal.py <command> [arguments]

  access  LAST FIRST EMAIL        an access request, identity not verified (POST /ebx-privacy/rest/v1/requests)
  erase   LAST FIRST EMAIL        an erasure request from a customer logged in to the portal (identityVerified: true)
  challenge REQUEST               send the customer a code (contract identity.challenge)
  code    REQUEST                 the code as the mailing system received it (topic privacy.identity.codes)
  verify  REQUEST CODE            the code the customer typed (contract identity.verify)
  confirm REQUEST HOW             customer service confirms another proof (identity.confirm, as privacy.agent)
  unsubscribe EMAIL               the unsubscribe link of the newsletter (consent.record WITHDRAWN, purpose 9)
  consent EMAIL                   the last message on topic privacy.consent for that customer
  audience [PURPOSE]              who may receive the newsletter (purpose 9) or another purpose (consent.audience)
  publish                         send the newsletter audience to marketing.newsletter (consent.publishAudience)

The channel's calls run as the test account privacy.intake (password in tools/security/.test-users.json); reading the
B2C customer number of an e-mail and the Kafka topics uses EBX_AUTHORIZATION (an administrator).
"""
import base64, json, os, sys, urllib.error, urllib.parse, urllib.request

HOST = os.environ.get('EBX_URL', 'http://localhost:8080')
HERE = os.path.dirname(os.path.abspath(__file__))
CREDS = json.load(open(os.path.join(HERE, '..', 'security', '.test-users.json')))
NEWSLETTER = '9'
FLOW = 'B2C: newsletter audience -> Kafka'


def basic(login):
    return 'Basic ' + base64.b64encode(f'{login}:{CREDS[login]}'.encode()).decode()


def http(method, url, body=None, auth=None):
    data = json.dumps(body).encode() if body is not None else None
    request = urllib.request.Request(url, data=data, method=method)
    request.add_header('Authorization', auth or os.environ['EBX_AUTHORIZATION'])
    request.add_header('Accept', 'application/json')
    if data is not None:
        request.add_header('Content-Type', 'application/json')
    try:
        with urllib.request.urlopen(request, timeout=120) as response:
            text = response.read().decode()
            return response.status, json.loads(text) if text.strip() else None
    except urllib.error.HTTPError as e:
        text = e.read().decode()
        return e.code, json.loads(text) if text.strip().startswith('{') else text


def rpc(method, params, login='privacy.intake'):
    _, answer = http('POST', HOST + '/ebx-privacy/rest/v1/contract', {'jsonrpc': '2.0', 'id': 1, 'method': method, 'params': params}, basic(login))
    return answer.get('result', answer.get('error')) if isinstance(answer, dict) else answer


def customer(email):
    _, page = http('GET', HOST + '/ebx-dataservices/rest/data/v1/BBtoCCustomers/BtoCCustomers/root/Person?pageSize=5&filter='
                   + urllib.parse.quote(f"./identification/email='{email}'"))
    rows = page.get('rows', []) if isinstance(page, dict) else []
    if not rows:
        sys.exit(f'no B2C customer with the e-mail {email}')
    return str(rows[0]['content']['identification']['content']['id']['content'])


def name(key):
    status, row = http('GET', HOST + f'/ebx-dataservices/rest/data/v1/BBtoCCustomers/BtoCCustomers/root/Person/{key}')
    if status != 200:
        return '?'
    i = row['content']['identification']['content']
    return ' '.join(str((i.get(f) or {}).get('content') or '') for f in ('firstName', 'lastName')).strip() or '(anonymized)'


def peek(topic):
    _, answer = http('POST', HOST + '/ebx-connectors/rest/mcp', {'jsonrpc': '2.0', 'id': 1, 'method': 'tools/call', 'params': {
        'name': 'connectors_call', 'arguments': {'connector': 'Kafka', 'operation': 'peek', 'inputs': json.dumps({'topic': topic, 'max': '1000'})}}})
    text = ''.join(p.get('text', '') for p in answer.get('result', {}).get('content', []))
    return json.loads(text).get('document', {}).get('messages', []) if text.startswith('{') else []


def show(answer):
    print(json.dumps(answer, ensure_ascii=False, indent=1))


def main(args):
    if not args:
        sys.exit(__doc__)
    command, rest = args[0], args[1:]
    if command in ('access', 'erase') and len(rest) == 3:
        last, first, email = rest
        status, answer = http('POST', HOST + '/ebx-privacy/rest/v1/requests', {
            'type': 'ACCESS' if command == 'access' else 'ERASURE', 'channel': 'portal', 'country': 'FR', 'identityVerified': command == 'erase',
            'person': {'lastName': last, 'firstName': first, 'email': email}}, basic('privacy.intake'))
        print(status)
        show(answer)
    elif command == 'challenge' and len(rest) == 1:
        show(rpc('identity.challenge', {'request': rest[0]}))
    elif command == 'code' and len(rest) == 1:
        found = [m['value'] for m in peek('privacy.identity.codes') if str((m.get('value') or {}).get('request')) == rest[0]]
        show(found[-1] if found else f'no code on the topic for request {rest[0]}')
    elif command == 'verify' and len(rest) == 2:
        show(rpc('identity.verify', {'request': rest[0], 'code': rest[1]}))
    elif command == 'confirm' and len(rest) == 2:
        show(rpc('identity.confirm', {'request': rest[0], 'how': rest[1]}, 'privacy.agent'))
    elif command == 'unsubscribe' and len(rest) == 1:
        show(rpc('consent.record', {'domain': 'BTOC_CUSTOMERS', 'recordKey': customer(rest[0]), 'purpose': NEWSLETTER, 'status': 'WITHDRAWN',
                                    'channel': 'unsubscribe-link'}))
    elif command == 'consent' and len(rest) == 1:
        key = customer(rest[0])
        found = [m for m in peek('privacy.consent') if str(m.get('key')) == key]
        show(found[-1] if found else f'no message on privacy.consent for customer {key}')
    elif command == 'audience' and len(rest) <= 1:
        answer = rpc('consent.audience', {'domain': 'BTOC_CUSTOMERS', 'purpose': rest[0] if rest else NEWSLETTER})
        if not isinstance(answer, dict) or 'allowed' not in answer:
            return show(answer)
        print(f"{answer['label']}: {answer['allowedCount']} of {answer['total']} customers may receive it")
        for key in answer['allowed']:
            print(f"  IN   {key:>5}  {name(key)}")
        for row in answer.get('excluded', []):
            if row['reason'] != 'NO_CONSENT':   # the customers who never answered are counted, not listed
                print(f"  OUT  {row['recordKey']:>5}  {name(row['recordKey'])}  ({row['reason']})")
        print('  reasons:', ', '.join(f'{k} {v}' for k, v in answer['reasons'].items()))
    elif command == 'publish' and not rest:
        show(rpc('consent.publishAudience', {'domain': 'BTOC_CUSTOMERS', 'purpose': NEWSLETTER, 'flow': FLOW}))
    else:
        sys.exit(__doc__)


if __name__ == '__main__':
    main(sys.argv[1:])
