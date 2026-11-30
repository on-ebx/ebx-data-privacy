#!/usr/bin/env python3
"""Registers the scheduled task of ebx-privacy in EBX's Task Scheduler (idempotent), through its REST API.

  EBX_AUTHORIZATION='Basic …' register.py [--cron '0 5 * * * ?']

Task privacy|PrivacyMaintenance = com.on.ebx.privacy.scheduler.PrivacyScheduledTask of module ebx-privacy (no
userReference: CLAUDE.md §2), schedule privacy|PrivacyMaintenanceHourly every hour at :05 by default, all steps,
retention 60 months. Bodies are bare JSON arrays (not the Data Services envelope); a schedule's start is read as UTC.
On an instance whose scheduler holds the marker "_$_ALL_GROUPS_PAUSED_$_" (a migrated repository), a new group stays
paused: only schedules/resume-all lifts it, and it resumes every other paused schedule too - left to the administrator.
"""
import json, os, sys, urllib.error, urllib.request

BASE = os.environ.get('EBX_URL', 'http://localhost:8080') + '/ebx-dataservices/rest/scheduler/v1/'
AUTH = os.environ['EBX_AUTHORIZATION']
CRON = sys.argv[sys.argv.index('--cron') + 1] if '--cron' in sys.argv else '0 5 * * * ?'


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
        return e.code, e.read().decode()[:600]


TASK = {'key': {'group': 'privacy', 'name': 'PrivacyMaintenance'}, 'classToInstantiate': 'com.on.ebx.privacy.scheduler.PrivacyScheduledTask',
        'module': 'ebx-privacy', 'recover': False,
        'documentation': [{'locale': 'en-US', 'label': 'Privacy maintenance', 'description': 'Erasure orders and acknowledgements, overdue breach notifications, '
                           'legal holds at term (follow-up erasure), retention of the requesters\' identity.'},
                          {'locale': 'fr-FR', 'label': 'Maintenance protection des données', 'description': "Ordres d'effacement et accusés, notifications de "
                           "violation en retard, gels légaux arrivés à échéance (effacement de suite), conservation de l'identité des demandeurs."}]}
SCHEDULE = {'type': 'cron', 'key': {'group': 'privacy', 'name': 'PrivacyMaintenanceHourly'}, 'taskKey': {'group': 'privacy', 'name': 'PrivacyMaintenance'},
            'start': '2026-10-01T00:00:00.000', 'misfireInstruction': 0, 'expression': CRON, 'parameters': {'retentionMonths': '60'},
            'documentation': [{'locale': 'en-US', 'label': 'Privacy maintenance - hourly', 'description': 'Every hour.'},
                              {'locale': 'fr-FR', 'label': 'Maintenance protection des données - chaque heure', 'description': 'Toutes les heures.'}]}

for path, body in (('tasks', TASK), ('schedules', SCHEDULE)):
    key = f"{body['key']['group']}%7C{body['key']['name']}"
    code, _ = call('GET', f'{path}/{key}')
    code, answer = call('PUT', f'{path}/{key}', body) if code == 200 else call('POST', path, [body])
    print(path, key.replace('%7C', '|'), '->', code, '' if code < 300 else answer)
code, answer = call('GET', 'schedules/privacy%7CPrivacyMaintenanceHourly')
print('schedule:', answer.get('expression') if isinstance(answer, dict) else answer)
