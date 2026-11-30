#!/usr/bin/env python3
"""KycCompliance: the KYC (LCB-FT) domain of the demo, the second business domain registered in ebx-privacy.

`python3 kyc_model.py` prints (`--labels`: the set_default_label calls) the `apply_data_model_patch` operations of the model (same generator and conventions as the
PrivacyGovernance model, ../model/model.py). Every table is historized, so every string has a maxLength (no osd:text).
A KYC file belongs to a B2C customer (customerNumber = the B2C person id) and holds the vigilance data, the identity
documents checked, and the screening alerts against the asset-freeze lists.
"""
import json, os, sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'model'))
from model import ops, s, fk, enum, assoc, pk_auto, INT, BOOL, DATE, DT  # noqa: E402

TABLES = [
    ('KycFile', 'Kyc', ('KYC files', 'Dossiers KYC'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('customerNumber', s(40), ('Customer number', 'Numéro client'), True),
        ('lastName', s(80), ('Last name', 'Nom'), True),
        ('firstName', s(80), ('First name', 'Prénom')),
        ('birthDate', DATE, ('Birth date', 'Date de naissance')),
        ('birthPlace', s(100), ('Birth place', 'Lieu de naissance')),
        ('nationality', s(2), ('Nationality', 'Nationalité')),
        ('residenceCountry', s(2), ('Country of residence', 'Pays de résidence')),
        ('occupation', s(100), ('Occupation', 'Profession')),
        ('fundsOrigin', s(500), ('Origin of the funds', 'Origine des fonds')),
        ('pep', BOOL, ('Politically exposed person', 'Personne politiquement exposée')),
        ('riskLevel', enum(10, 'LOW', 'MEDIUM', 'HIGH'), ('Risk level', 'Niveau de risque')),
        ('status', enum(20, 'IN_PROGRESS', 'VALIDATED', 'CLOSED'), ('Status', 'Statut'), True),
        ('openedAt', DATE, ('Opened on', 'Ouvert le')),
        ('lastReview', DATE, ('Last review', 'Dernière revue')),
        ('nextReview', DATE, ('Next review', 'Prochaine revue')),
        ('relationEnd', DATE, ('End of relation', 'Fin de relation')),
        ('documents', assoc('IdentityDocument', 'kycFile'), ('Identity documents', "Pièces d'identité")),
        ('alerts', assoc('ScreeningAlert', 'kycFile'), ('Screening alerts', 'Alertes de criblage')),
    ]),
    ('IdentityDocument', 'Kyc', ('Identity documents', "Pièces d'identité"), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('kycFile', fk('KycFile', 20), ('KYC file', 'Dossier KYC'), True),
        ('documentType', enum(20, 'ID_CARD', 'PASSPORT', 'RESIDENCE_PERMIT'), ('Type', 'Type'), True),
        ('documentNumber', s(40), ('Number', 'Numéro'), True),
        ('issuingCountry', s(2), ('Issuing country', 'Pays de délivrance')),
        ('expiryDate', DATE, ('Expiry date', "Date d'expiration")),
        ('verifiedAt', DT, ('Verified at', 'Vérifiée le')),
        ('verificationMethod', enum(20, 'IN_BRANCH', 'VIDEO', 'REMOTE_PROVIDER'), ('Verified by', 'Vérifiée par')),
        ('scanReference', s(200), ('Scan', 'Copie numérisée')),
    ]),
    ('ScreeningAlert', 'Kyc', ('Screening alerts', 'Alertes de criblage'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('kycFile', fk('KycFile', 20), ('KYC file', 'Dossier KYC'), True),
        ('screenedAt', DT, ('Screened at', 'Criblé le'), True),
        ('listName', s(100), ('List', 'Liste')),
        ('registryId', s(40), ('Entry in the list', 'Entrée de la liste')),
        ('matchedName', s(200), ('Name in the list', 'Nom dans la liste')),
        ('score', INT, ('Score (%)', 'Score (%)')),
        ('status', enum(20, 'OPEN', 'FALSE_POSITIVE', 'CONFIRMED'), ('Status', 'Statut'), True),
        ('decidedBy', s(100), ('Decided by', 'Décidé par')),
        ('note', s(1000), ('Note', 'Note')),
    ]),
]
LABELS = {'KycFile': '${./lastName} ${./firstName} (${./customerNumber})', 'IdentityDocument': '${./documentType} ${./documentNumber}',
          'ScreeningAlert': '${./matchedName} ${./status}'}

if __name__ == '__main__':
    if '--labels' in sys.argv:
        for table, label in LABELS.items():
            print(json.dumps({'data_model_name': 'KycCompliance', 'operation': 'set_default_label',
                              'arguments_json': json.dumps({'element_path': '/root/' + table, 'label': label})}, ensure_ascii=False))
        sys.exit(0)
    o = ops(tables=TABLES)
    json.dump(o, sys.stdout, ensure_ascii=False)
    print(f'\n{len(o)} ops, {len(TABLES)} tables', file=sys.stderr)
