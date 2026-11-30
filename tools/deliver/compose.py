#!/usr/bin/env python3
"""Composes the EBX Staging domain of ebx-privacy on the source instance and downloads its archive.

  EBX_AUTHORIZATION='Basic …' compose.py <archive.zip> [--with-register]

What travels by Staging (CLAUDE.md §6): the five roles, the data model PrivacyGovernance and its publication (data-model
scripts, validation rules, permissions and the enumeration / record labels go with them), dataspace Privacy and its
permissions, dataset Privacy, the REFERENCE tables (regulations, rights, articles in French and English, legal bases,
data categories, countries, authorities, safeguards), the two script libraries and the workflow script, as sources and as
publications. With --with-register the example register goes too (domains, tables, fields, activities, purposes, transfers,
external systems): it describes the FastTrack demo domains and only makes sense where those exist.
What does NOT travel by Staging, on purpose: the workflow model (Staging throws on its empty notification profiles: it is
imported as JSON by install.py), the perspective (importing a Perspective overwrites the instance's root perspective: it
is created by ebx-perspective-admin), the scheduled task (Scheduler REST API), the Connectors flows (their own export),
requests, persons, consents and the other records of the business.
The domain is recreated at every run (its selection is frozen once made), then exported with GET /archives/<domain>.
"""
import json, os, sys, urllib.error, urllib.parse, urllib.request

HOST = os.environ.get('EBX_URL', 'http://localhost:8080')
API = HOST + '/ebx-dataservices/rest/staging/v1'
DOMAIN = 'ebx.privacy'
ROLES = ['PrivacyOffice', 'PrivacyLegal', 'PrivacyAgent', 'PrivacyAuditor', 'PrivacyIntake']
REFERENCE = ['Regulation', 'RegulationRight', 'RegulationArticle', 'LegalBasis', 'PersonalDataCategory', 'DataSubjectCategory',
             'Country', 'CountryRegulation', 'SupervisoryAuthority', 'TransferSafeguard']
REGISTER = ['RegisteredDomain', 'RegisteredTable', 'PersonalDataField', 'ProcessingActivity', 'Purpose', 'Transfer', 'TransferBasis',
            'ExternalSystem', 'ConsentText']
SCRIPTS = [('ScriptSource', 'definition.library.Privacy.lib.deadlines'), ('ScriptSource', 'definition.library.Privacy.lib.subjects'),
           ('ScriptSource', 'definition.workflow.Privacy.workflow.setRequestStatus'),
           ('ScriptPublication', 'definition.Privacy.lib.deadlines'), ('ScriptPublication', 'definition.Privacy.lib.subjects'),
           ('ScriptPublication', 'definition.Privacy.workflow.setRequestStatus')]


def call(method, path, body=None, raw=False):
    request = urllib.request.Request(API + path, data=json.dumps(body).encode() if body is not None else None, method=method)
    request.add_header('Authorization', os.environ['EBX_AUTHORIZATION'])
    request.add_header('Accept', 'application/octet-stream' if raw else 'application/json')
    if body is not None:
        request.add_header('Content-Type', 'application/json')
    try:
        with urllib.request.urlopen(request, timeout=900) as response:
            data = response.read()
            return response.status, data if raw else (json.loads(data) if data.strip() else None)
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode('utf-8', 'replace')[:800]


def component(type_name, element_id, name, context=None):
    code, answer = call('POST', f'/domains/{DOMAIN}/components',
                        {'element': {'typeName': type_name, 'id': element_id, 'context': context or {}}, 'name': name})
    if code not in (200, 201):
        sys.exit(f'component {name} ({type_name} {element_id}): HTTP {code} {answer}')


def main():
    archive = sys.argv[1]
    tables = REFERENCE + (REGISTER if '--with-register' in sys.argv else [])
    call('DELETE', f'/domains/{DOMAIN}')
    code, answer = call('POST', '/domains', {'uniqueName': DOMAIN, 'label': 'ON EBX Privacy',
                                             'description': 'ebx-privacy: model, reference data, roles, scripts (tools/deliver/compose.py)'})
    if code not in (200, 201):
        sys.exit(f'domain: HTTP {code} {answer}')
    for role in ROLES:
        component('Profile', 'R' + role, 'role_' + role)
    component('Datamodel', 'PrivacyGovernance', 'model')
    component('DatamodelPublication', 'PrivacyGovernance', 'publication')
    component('Dataspace', 'BPrivacy', 'dataspace')
    component('DataspacePermissions', 'BPrivacy', 'dataspace_permissions', {'Dataspace': 'BPrivacy'})
    component('Dataset', 'Privacy', 'dataset', {'Dataspace': 'BPrivacy'})
    for table in tables:
        component('DataTable', '/root/' + table, 'table_' + table, {'Dataspace': 'BPrivacy', 'Dataset': 'Privacy'})
    for type_name, element_id in SCRIPTS:
        component(type_name, element_id, ('src_' if type_name == 'ScriptSource' else 'pub_') + element_id.split('.')[-1])
    code, data = call('GET', f'/archives/{DOMAIN}', raw=True)
    if code != 200:
        sys.exit(f'archive: HTTP {code} {data}')
    open(archive, 'wb').write(data)
    print(f'{archive}: {len(data):,} bytes, {len(ROLES)} roles, {len(tables)} tables, {len(SCRIPTS)} scripts')


if __name__ == '__main__':
    main()
