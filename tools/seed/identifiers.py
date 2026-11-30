#!/usr/bin/env python3
"""Identification roles of the B2C domain's person fields, and the domain switched on (demo data, idempotent).

  EBX_AUTHORIZATION='Basic …' identifiers.py

Tells the automatic identification of an incoming request which field of /root/Person holds the last name, first name,
birth date, e-mail and phone. The customer number given by a requester is compared with the person's primary key.
Written as VALIDATED so that a new domain analysis keeps it.
"""
import json, os, urllib.error, urllib.parse, urllib.request

BASE = os.environ.get('EBX_URL', 'http://localhost:8080') + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/'
AUTH = os.environ['EBX_AUTHORIZATION']
DOMAIN = 'BTOC_CUSTOMERS'
ROLES = {'./identification/lastName': 'LAST_NAME', './identification/firstName': 'FIRST_NAME', './identification/birthDate': 'BIRTH_DATE',
         './identification/email': 'EMAIL', './identification/phones': 'PHONE'}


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


table = call('GET', BASE + 'RegisteredTable?pageSize=10&filter=' + urllib.parse.quote(f"./domain='{DOMAIN}' and osd:is-null(./pathToSubject)"))['rows'][0]
tid = table['content']['id']['content']
done = 0
for row in call('GET', BASE + 'PersonalDataField?pageSize=100&filter=' + urllib.parse.quote(f"./registeredTable='{tid}'"))['rows']:
    path = row['content']['fieldPath']['content']
    if path in ROLES:
        call('PUT', BASE + f"PersonalDataField/{row['content']['id']['content']}",
             {'content': {'identifierRole': {'content': ROLES[path]}, 'status': {'content': 'VALIDATED'}}})
        done += 1
call('PUT', BASE + f'RegisteredDomain/{DOMAIN}', {'content': {'active': {'content': True}}})
print(done, 'identification roles written;', DOMAIN, 'active')
