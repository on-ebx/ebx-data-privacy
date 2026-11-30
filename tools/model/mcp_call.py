#!/usr/bin/env python3
"""Calls one tool of an EBX MCP server over HTTP (JSON-RPC tools/call) and prints the result text.

  EBX_URL=http://localhost:8080 EBX_AUTHORIZATION='Basic …' mcp_call.py <server> <tool> '<arguments JSON>' | @file

The Authorization header is read from the environment only and never printed.
"""
import json, os, sys, urllib.request

server, tool, raw = sys.argv[1], sys.argv[2], sys.argv[3]
arguments = json.loads(open(raw[1:]).read() if raw.startswith('@') else raw)
body = json.dumps({'jsonrpc': '2.0', 'id': 1, 'method': 'tools/call', 'params': {'name': tool, 'arguments': arguments}}).encode()
request = urllib.request.Request(os.environ.get('EBX_URL', 'http://localhost:8080') + '/ebx-assistant/mcp/v1/' + server,
                                 data=body, method='POST')
request.add_header('Content-Type', 'application/json')
request.add_header('Accept', 'application/json, text/event-stream')
request.add_header('Authorization', os.environ['EBX_AUTHORIZATION'])
with urllib.request.urlopen(request, timeout=900) as response:
    text = response.read().decode('utf-8')
# the endpoint may answer plain JSON or one server-sent event
if text.lstrip().startswith('event:') or text.lstrip().startswith('data:'):
    text = ''.join(line[5:].strip() for line in text.splitlines() if line.startswith('data:'))
answer = json.loads(text)
if 'error' in answer:
    print(json.dumps(answer['error'], ensure_ascii=False)); sys.exit(1)
for part in answer['result'].get('content', []):
    print(part.get('text', ''))
