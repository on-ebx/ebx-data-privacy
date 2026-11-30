#!/usr/bin/env python3
"""A stand-in for an external system that receives ON EBX erasure orders on Kafka (the CRM "Salesforce" of the demo).

  EBX_AUTHORIZATION='Basic …' external_system_sim.py [--system Salesforce] [--fail <externalKey>,…]

Reads the orders waiting on privacy.erasure.orders (Kafka connector of ebx-connectors, operation consume: the messages
returned are committed, each order is read once), keeps those of its own system, "erases" the record and answers on
privacy.erasure.acks with {execution, status DONE, message, recordsTouched, at} — FAILED for the keys given with --fail.
ebx-privacy reads the answers with the contract operation erasure.sync. Orders of other systems are left alone (they
are committed all the same: a real deployment gives each system its own consumer group).
"""
import json, os, sys, time, urllib.request

HOST = os.environ.get('EBX_URL', 'http://localhost:8080')
MCP = HOST + '/ebx-connectors/rest/mcp'


def tool(name, arguments):
    body = {'jsonrpc': '2.0', 'id': 1, 'method': 'tools/call', 'params': {'name': name, 'arguments': arguments}}
    request = urllib.request.Request(MCP, data=json.dumps(body).encode(), method='POST')
    request.add_header('Authorization', os.environ['EBX_AUTHORIZATION'])
    request.add_header('Content-Type', 'application/json')
    request.add_header('Accept', 'application/json, text/event-stream')
    with urllib.request.urlopen(request, timeout=120) as response:
        answer = json.loads(response.read().decode())
    if 'error' in answer:
        raise SystemExit(f'{name}: {answer["error"]}')
    return json.loads(''.join(p.get('text', '') for p in answer['result']['content']))


def run(system='Salesforce', fail=()):
    """Answers the orders of `system`; returns [(execution, externalKey, status)]."""
    read = tool('connectors_call', {'connector': 'Kafka', 'operation': 'consume', 'inputs': json.dumps({'topic': 'privacy.erasure.orders', 'max': '500'})})
    answered = []
    for message in ((read.get('document') or {}).get('messages') or []):
        order = message.get('value') or {}
        if order.get('system') != system:
            continue
        key = order.get('externalKey')
        failed = key in fail
        ack = {'execution': order.get('execution'), 'status': 'FAILED' if failed else 'DONE',
               'message': (f'{system} : {order.get("objectName")} {key} introuvable, effacement refusé' if failed
                           else f'{system} : {order.get("objectName")} {key} anonymisé (nom, e-mail, téléphone, historique des échanges)'),
               'recordsTouched': 0 if failed else 1, 'at': time.strftime('%Y-%m-%dT%H:%M:%S.000')}
        tool('connectors_call', {'connector': 'Kafka', 'operation': 'publish', 'allowWrite': True,
                                 'inputs': json.dumps({'topic': 'privacy.erasure.acks', 'key': str(key)}), 'document': ack})
        answered.append((order.get('execution'), key, ack['status']))
    return answered


if __name__ == '__main__':
    system = sys.argv[sys.argv.index('--system') + 1] if '--system' in sys.argv else 'Salesforce'
    fail = sys.argv[sys.argv.index('--fail') + 1].split(',') if '--fail' in sys.argv else []
    for execution, key, status in run(system, fail):
        print(f'{system}: order {execution} on {key} -> {status}')
