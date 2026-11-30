#!/usr/bin/env python3
"""The roles of ebx-privacy and one test account per role, in the default EBX directory (idempotent).

  EBX_AUTHORIZATION='Basic …' test_users.py

Roles: PrivacyOffice (DPO's office), PrivacyLegal (lawyer), PrivacyAgent (customer service), PrivacyAuditor (reads,
changes nothing), PrivacyIntake (a channel's technical account). Accounts privacy.dpo, privacy.legal, privacy.agent,
privacy.auditor, privacy.intake. Their passwords are drawn at random on the first run and kept in .test-users.json next
to this file (git-ignored, mode 600): tests read them there; they are never printed. The directory stores
DirectoryDefault.hashPassword(login, password), computed here by HashPassword.java against the server's own jars (a clear
password written through Data Services never matches, CLAUDE.md §16).
"""
import json, os, secrets, string, subprocess, sys, urllib.error, urllib.parse, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
CREDS = os.path.join(HERE, '.test-users.json')
BASE = os.environ.get('EBX_URL', 'http://localhost:8080') + '/ebx-dataservices/rest/data/v1/Bebx-directory/ebx-directory/directory/'
AUTH = os.environ['EBX_AUTHORIZATION']
SERVER = os.environ.get('EBX_SERVER', os.path.expanduser('~/Fasttrack/Test 6.3.0/FT 6.3 RC/Workspace/ebx-ps-fasttrack/ebx-ps-fasttrack-server'))
ROLES = {
    'PrivacyOffice': ("DPO's office", 'Délégué à la protection des données et son équipe : tout.'),
    'PrivacyLegal': ('Legal', 'Juriste : décisions sur les demandes, violations et leurs notifications, rapports.'),
    'PrivacyAgent': ('Customer service', 'Service client : reçoit les demandes, identifie la personne, prépare le dossier d\'accès.'),
    'PrivacyAuditor': ('Auditor', 'Auditeur : lit tout, ne modifie rien.'),
    'PrivacyIntake': ('Channel', "Compte technique d'un canal (portail, CRM) : le contrat d'appel uniquement."),
}
USERS = {'privacy.dpo': ('Dora', 'Delegate', 'PrivacyOffice'), 'privacy.legal': ('Louis', 'Legal', 'PrivacyLegal'),
         'privacy.agent': ('Ana', 'Agent', 'PrivacyAgent'), 'privacy.auditor': ('Otto', 'Auditor', 'PrivacyAuditor'),
         'privacy.intake': ('Ivan', 'Intake', 'PrivacyIntake')}


def call(method, path, body=None):
    request = urllib.request.Request(BASE + path, data=json.dumps(body).encode() if body is not None else None, method=method)
    request.add_header('Authorization', AUTH)
    request.add_header('Accept', 'application/json')
    if body is not None:
        request.add_header('Content-Type', 'application/json')
    try:
        with urllib.request.urlopen(request, timeout=60) as response:
            text = response.read().decode()
            return response.status, (json.loads(text) if text.strip() else None)
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()[:400]


def hashes(pairs):
    build = os.path.join(HERE, '.build')
    os.makedirs(build, exist_ok=True)
    cp = os.pathsep.join([os.path.join(SERVER, 'lib', '*'), os.path.join(SERVER, 'lib', 'tomcat', '*'), build])
    tomcat = subprocess.run(['find', os.path.dirname(SERVER), '-name', 'servlet-api.jar'], capture_output=True, text=True).stdout.split('\n')[0]
    if tomcat:
        cp += os.pathsep + os.path.join(os.path.dirname(tomcat), '*')
    if not os.path.exists(os.path.join(build, 'HashPassword.class')):
        subprocess.run(['javac', '-cp', cp, '-d', build, os.path.join(HERE, 'HashPassword.java')], check=True)
    args = [x for login, password in pairs for x in (login, password)]
    out = subprocess.run(['java', '-cp', cp, 'HashPassword'] + args, capture_output=True, text=True, check=True).stdout.split()
    return [line for line in out if len(line) == 128]


creds = json.load(open(CREDS)) if os.path.exists(CREDS) else {}
for login in USERS:
    if login not in creds:
        creds[login] = ''.join(secrets.choice(string.ascii_letters + string.digits) for _ in range(20))
with open(CREDS, 'w') as out:
    json.dump(creds, out, indent=1)
os.chmod(CREDS, 0o600)

for role, (label, description) in ROLES.items():
    code, _ = call('GET', f'roles/{role}')
    if code != 200:
        code, answer = call('POST', 'roles', {'rows': [{'content': {'name': {'content': role}, 'documentation': {'content': {'localizedDocumentations': {'content': [
            {'content': {'locale': {'content': 'en-US'}, 'label': {'content': label}, 'description': {'content': description}}}]}}}}}]})
        print('role', role, '->', code if code < 300 else answer)

hashed = dict(zip(USERS, hashes([(login, creds[login]) for login in USERS])))
for login, (first, last, role) in USERS.items():
    content = {'login': {'content': login}, 'firstName': {'content': first}, 'lastName': {'content': last},
               'email': {'content': f'{login}@example.org'}, 'password': {'content': hashed[login]},
               'builtInRoles': {'content': {'administrator': {'content': False}, 'readOnly': {'content': False}}}}
    code, _ = call('GET', f'users/{login}')
    code, answer = call('PUT', f'users/{login}', {'content': content}) if code == 200 else call('POST', 'users', {'rows': [{'content': content}]})
    if code >= 300:
        print('user', login, '->', code, answer)
    code, _ = call('GET', f'usersRoles/{role}%7C{login}')
    if code != 200:
        code, answer = call('POST', 'usersRoles', {'rows': [{'content': {'role': {'content': role}, 'user': {'content': login}}}]})
        if code >= 300:
            print('usersRoles', role, login, '->', code, answer)
print(len(USERS), 'test accounts in place (passwords in tools/security/.test-users.json)')
