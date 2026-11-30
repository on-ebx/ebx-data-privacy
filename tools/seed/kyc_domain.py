#!/usr/bin/env python3
"""Registers the KYC domain (dataspace/dataset Kyc, publication KycCompliance) in ebx-privacy (idempotent).

  EBX_AUTHORIZATION='Basic …' kyc_domain.py

The domain, its three historized tables (the KYC file is the person's record, documents and alerts hang from it by
./kycFile), every personal field with its category, its anonymization rule and, where it identifies the person, its
role for the automatic identification. The register's AML/CFT activity is moved onto this domain. The legal hold that
keeps these data is opened by the KYC channel itself (contract legalHold.put, appliesTo ORIGIN_DOMAIN): see
tools/test/kyc_test.py.
"""
import os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from sample_register import call, find, ensure, wrap, BASE  # noqa: E402  (the module runs its own seed at import: idempotent)

DOMAIN = 'KYC_FILES'
TABLES = {
    '/root/KycFile': (None, [
        ('./customerNumber', 'IDENTITY', 'UNIQUE_TOKEN', 'CUSTOMER_ID'),
        ('./lastName', 'IDENTITY', 'EMPTY', 'LAST_NAME'),
        ('./firstName', 'IDENTITY', 'EMPTY', 'FIRST_NAME'),
        ('./birthDate', 'IDENTITY', 'YEAR_ONLY', 'BIRTH_DATE'),
        ('./birthPlace', 'IDENTITY', 'EMPTY', None),
        ('./nationality', 'IDENTITY', 'EMPTY', None),
        ('./residenceCountry', 'LOCATION', 'KEEP', 'COUNTRY'),
        ('./occupation', 'PROFESSIONAL', 'EMPTY', None),
        ('./fundsOrigin', 'FINANCIAL', 'EMPTY', None),
        ('./pep', 'KYC', 'EMPTY', None),
    ]),
    '/root/IdentityDocument': ('./kycFile', [
        ('./documentNumber', 'ID_DOCUMENT', 'UNIQUE_TOKEN', None),
        ('./issuingCountry', 'ID_DOCUMENT', 'EMPTY', None),
        ('./expiryDate', 'ID_DOCUMENT', 'EMPTY', None),
        ('./scanReference', 'ID_DOCUMENT', 'EMPTY', None),
    ]),
    '/root/ScreeningAlert': ('./kycFile', [
        ('./matchedName', 'KYC', 'EMPTY', None),
        ('./registryId', 'KYC', 'EMPTY', None),
        ('./note', 'KYC', 'EMPTY', None),
    ]),
}

if not find('RegisteredDomain', f"./code='{DOMAIN}'"):
    call('POST', BASE + 'RegisteredDomain', {'rows': [{'content': {k: wrap(v) for k, v in {
        'code': DOMAIN, 'label': 'Dossiers KYC (LCB-FT)', 'dataspace': 'Kyc', 'dataset': 'Kyc',
        'dataModel': 'urn:ebx:publication:KycCompliance', 'subjectTable': '/root/KycFile', 'residenceCountryPath': './residenceCountry',
        'relationEndPath': './relationEnd', 'defaultCategory': 'CUSTOMER', 'active': True}.items()}}]})
    print('RegisteredDomain: created', DOMAIN)
for path, (to_subject, fields) in TABLES.items():
    table_id = ensure('RegisteredTable', f"./domain='{DOMAIN}' and ./tablePath='{path}'",
                      {'domain': DOMAIN, 'tablePath': path, 'pathToSubject': to_subject, 'historized': True, 'onErasure': 'ANONYMIZE'})
    for field, category, rule, role in fields:
        ensure('PersonalDataField', f"./registeredTable='{table_id}' and ./fieldPath='{field}'",
               {'registeredTable': str(table_id), 'fieldPath': field, 'category': category, 'anonymizationRule': rule,
                'identifierRole': role, 'status': 'VALIDATED'})
activity = find('ProcessingActivity', "starts-with(./name,'Lutte contre le blanchiment')")
if activity and (activity.get('domain') or {}).get('content') != DOMAIN:
    call('PUT', BASE + f"ProcessingActivity/{activity['id']['content']}", {'content': {'domain': {'content': DOMAIN}}})
    print('ProcessingActivity: AML/CFT moved onto', DOMAIN)
print('KYC domain registered:', DOMAIN)
