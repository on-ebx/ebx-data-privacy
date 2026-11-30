#!/usr/bin/env python3
"""Calls the EBX REST API: ebx_rest.py METHOD PATH [JSON body | @file] [content type]

Prints the HTTP status, then the body. EBX_URL (default http://localhost:8080) and EBX_AUTHORIZATION
come from the environment; the Authorization header is never printed.
"""
import os, sys, urllib.error, urllib.request

method, path = sys.argv[1], sys.argv[2]
body = None
if len(sys.argv) > 3:
    raw = sys.argv[3]
    body = open(raw[1:], 'rb').read() if raw.startswith('@') else raw.encode()
request = urllib.request.Request(os.environ.get('EBX_URL', 'http://localhost:8080') + path, data=body, method=method)
request.add_header('Authorization', os.environ['EBX_AUTHORIZATION'])
request.add_header('Accept', 'application/json')
if body is not None:
    request.add_header('Content-Type', sys.argv[4] if len(sys.argv) > 4 else 'application/json')
try:
    with urllib.request.urlopen(request, timeout=600) as response:
        print(response.status)
        print(response.read().decode('utf-8', 'replace'))
except urllib.error.HTTPError as e:
    print(e.code)
    print(e.read().decode('utf-8', 'replace')[:4000])
