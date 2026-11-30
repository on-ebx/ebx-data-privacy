#!/usr/bin/env python3
"""Checks (and with --put saves) the layouts of this folder in the Layout Designer, through its MCP endpoint.

  EBX_AUTHORIZATION='Basic …' apply.py [--put] [Table ...]

Calls layout_validate (or layout_put) over JSON-RPC on /ebx-layout-designer/rest/mcp for dataspace and dataset
Privacy. Prints one line per table; exits 1 on any error. The Authorization header is read from the environment only.
"""
import glob, json, os, sys, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
URL = os.environ.get('EBX_URL', 'http://localhost:8080') + '/ebx-layout-designer/rest/mcp'


def call(tool, arguments):
    body = json.dumps({'jsonrpc': '2.0', 'id': 1, 'method': 'tools/call', 'params': {'name': tool, 'arguments': arguments}}).encode()
    request = urllib.request.Request(URL, data=body, method='POST')
    request.add_header('Content-Type', 'application/json')
    request.add_header('Accept', 'application/json, text/event-stream')
    request.add_header('Authorization', os.environ['EBX_AUTHORIZATION'])
    with urllib.request.urlopen(request, timeout=300) as response:
        text = response.read().decode('utf-8')
    if text.lstrip().startswith(('event:', 'data:')):
        text = ''.join(line[5:].strip() for line in text.splitlines() if line.startswith('data:'))
    answer = json.loads(text)
    if 'error' in answer:
        raise SystemExit(json.dumps(answer['error'], ensure_ascii=False))
    return json.loads(''.join(part.get('text', '') for part in answer['result'].get('content', [])))


put = '--put' in sys.argv
names = [a for a in sys.argv[1:] if not a.startswith('--')] or sorted(os.path.basename(p)[:-5] for p in glob.glob(os.path.join(HERE, '*.json')))
failed = 0
for name in names:
    layout = json.load(open(os.path.join(HERE, name + '.json'), encoding='utf-8'))
    args = {'dataspace': 'Privacy', 'dataset': 'Privacy', 'table': layout['table'], 'layout': layout}
    answer = call('layout_put' if put else 'layout_validate', args)
    errors = answer.get('errors') or []
    ok = not errors and answer.get('valid', True) is not False and answer.get('success', True) is not False
    failed += not ok
    print(('OK  ' if ok else 'FAIL') + f' {name}', ('version ' + str(answer.get('version'))) if put and ok else '',
          '' if ok else json.dumps(errors or answer, ensure_ascii=False)[:800],
          ('warnings: ' + json.dumps(answer.get('warnings'), ensure_ascii=False)[:400]) if answer.get('warnings') else '')
sys.exit(1 if failed else 0)
