#!/usr/bin/env python3
"""The DataPrivacy perspective, as data: prints the `items` argument of perspective_create (ebx-perspective-admin).

Eight sections, from the DPO's oversight (dashboard, record of art. 30) and daily work (requests) to the reference data, and the demo (scenario pages, reset);
the default entry is the dashboard (domain/properties/defaultSelection, set by Data Services after creation). Icons and logo are served by the module
itself (tools/icons/make_icons.py). Recreate with: perspective_create(key="DataPrivacy", labelEn="Data privacy",
labelFr="Protection des données", logoUrl=LOGO, items=<this output>).
"""
import json

ICONS = '/ebx-privacy/www/icons/'
LOGO = '/ebx-privacy/www/logo-privacy.svg'
DS = {'dataspace': 'Privacy', 'dataset': 'Privacy'}

SECTIONS = [   # icon, label en, label fr, [(table, icon)]
    ('requests', 'Requests', 'Demandes', [('DataSubjectRequest', 'request'), ('RequestExecution', 'request-execution')]),
    ('persons', 'Persons and consents', 'Personnes et consentements',
     [('DataSubject', 'data-subject'), ('Consent', 'consent'), ('ConsentText', 'consent-text'), ('SystemReference', 'system-reference')]),
    ('register', 'Register of processing', 'Registre des traitements',
     [('ProcessingActivity', 'processing-activity'), ('Purpose', 'purpose'), ('Transfer', 'transfer'),
      ('PersonalDataField', 'personal-data-field')]),
    ('holds', 'Legal holds and breaches', 'Gels légaux et violations',
     [('LegalHold', 'legal-hold'), ('DataBreach', 'data-breach'), ('BreachNotification', 'breach-notification')]),
    ('domains', 'Registered domains', 'Domaines enregistrés', [('RegisteredDomain', 'registered-domain'), ('RegisteredTable', 'registered-table')]),
    ('reference', 'Regulations and reference data', 'Réglementations et référentiels',
     [('Regulation', 'regulation'), ('RegulationRight', 'regulation-right'), ('RegulationArticle', 'regulation-article'),
      ('LegalBasis', 'legal-basis'), ('CountryRegulation', 'country-regulation'), ('Country', 'country'),
      ('SupervisoryAuthority', 'authority'), ('TransferSafeguard', 'transfer-safeguard'),
      ('PersonalDataCategory', 'data-category'), ('DataSubjectCategory', 'subject-category')]),
]


# the reports of the module, opened as table-view services (lot 8); the dashboard is the perspective's default entry
PILOT = [   # serviceKey, table of the view, icon, label en, label fr
    ('ebx-privacy@PrivacyDashboard', '/root/DataSubjectRequest', 'dashboard', 'Dashboard', 'Tableau de bord'),
    ('ebx-privacy@Article30Register', '/root/ProcessingActivity', 'article30', 'Record of processing (art. 30)', 'Registre des traitements (art. 30)'),
]

# the demo, last: the step-by-step pages (links) and the reset, for the presenter (docs/DEMO.md)
DEMO = [   # serviceKey, icon, label en, label fr
    ('ebx-privacy@PrivacyDemoScenarios', 'demo-scenario', 'Demo scenarios', 'Scénarios de démo'),
    ('ebx-privacy@PrivacyDemoReset', 'demo-reset', 'Reset the demo', 'Réinitialiser la démo'),
]


def service(key, table, icon, en, fr):
    return {'type': 'action', 'labelEn': en, 'labelFr': fr, 'iconUrl': ICONS + icon + '.svg', 'serviceKey': key,
            'parameters': [{'name': 'service', 'value': key}, {'name': 'branch', 'value': 'Privacy'},
                           {'name': 'instance', 'value': 'Privacy'}, {'name': 'xpath', 'value': table}]}


def demo_section():
    return {'type': 'section', 'labelEn': 'Demo', 'labelFr': 'Démonstration', 'iconUrl': ICONS + 'demo.svg',
            'children': [service(key, '/root/DataSubjectRequest', icon, en, fr) for key, icon, en, fr in DEMO]}


def items():
    pilot = {'type': 'section', 'labelEn': 'Oversight', 'labelFr': 'Pilotage', 'iconUrl': ICONS + 'pilot.svg',
             'children': [{'type': 'action', 'labelEn': en, 'labelFr': fr, 'iconUrl': ICONS + icon + '.svg', 'serviceKey': key,
                           'parameters': [{'name': 'service', 'value': key}, {'name': 'branch', 'value': 'Privacy'},
                                          {'name': 'instance', 'value': 'Privacy'}, {'name': 'xpath', 'value': table}]}
                          for key, table, icon, en, fr in PILOT]}
    return [pilot] + [{'type': 'section', 'labelEn': en, 'labelFr': fr, 'iconUrl': ICONS + icon + '.svg',
             'children': [dict(DS, type='action', xpath='/root/' + table, iconUrl=ICONS + ticon + '.svg') for table, ticon in tables]}
            for icon, en, fr, tables in SECTIONS] + [demo_section()]


if __name__ == '__main__':
    print(json.dumps(items(), ensure_ascii=False))
