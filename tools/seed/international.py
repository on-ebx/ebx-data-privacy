#!/usr/bin/env python3
"""International settings of the register (lot 5 ter, idempotent).

  EBX_AUTHORIZATION='Basic …' international.py

- Regulation.consentModel: OPT_OUT for the CCPA (marketing and "sale or sharing" are allowed until the person opts
  out), OPT_IN elsewhere (e-mail marketing needs consent: ePrivacy in the EU, PECR in the UK, UWG in Switzerland…).
- Regulation.restrictsTransfers: the regulations that frame a transfer abroad (adequacy, contract clauses, consent).
- Transfer safeguards the reference data lacked (UK data bridge, ANPD clauses, PIPL standard contract, PIPA consent).
- TransferBasis of the two transfers of the CRM activity, regulation by regulation. PIPL is left without one on purpose:
  the transfer check must show the gap for a person living in China.
To be reviewed by the DPO: legal qualifications are a starting point, not advice.
"""
import os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from sample_register import call, find, ensure, BASE  # noqa: E402

RESTRICTS = {'GDPR', 'UK_GDPR', 'CH_FADP', 'LGPD', 'PIPL', 'PIPA', 'APPI', 'QC_LAW25', 'SG_PDPA', 'AU_PRIVACY'}
for row in call('GET', BASE + 'Regulation?pageSize=100')['rows']:
    code = row['content']['code']['content']
    call('PUT', BASE + f'Regulation/{code}', {'content': {'consentModel': {'content': 'OPT_OUT' if code == 'CCPA' else 'OPT_IN'},
                                                         'restrictsTransfers': {'content': code in RESTRICTS}}})
print('regulations: consent model and transfer rule set')

SAFEGUARDS = [
    ('UK_GDPR', 'ADEQUACY', "Règlement d'adéquation britannique (pont de données, dont l'extension britannique du Data Privacy Framework)"),
    ('LGPD', 'ADEQUACY', "Pays reconnu adéquat par l'ANPD (art. 33, I)"),
    ('LGPD', 'SCC_ANPD', 'Clauses contractuelles types de l\'ANPD (Résolution CD/ANPD n° 19/2024)'),
    ('PIPL', 'STANDARD_CONTRACT', 'Contrat type de la CAC pour les transferts sortants (art. 38)'),
    ('PIPL', 'SECURITY_ASSESSMENT', 'Évaluation de sécurité par la CAC (art. 40)'),
    ('PIPL', 'CERTIFICATION', 'Certification de protection des informations personnelles (art. 38)'),
    ('PIPA', 'CONSENT', 'Consentement séparé de la personne au transfert (art. 28-8)'),
    ('PIPA', 'CERTIFICATION', 'Certification ISMS-P du destinataire (art. 28-8)'),
]
for regulation, code, label in SAFEGUARDS:
    ensure('TransferSafeguard', f"./regulation='{regulation}' and ./code='{code}'", {'regulation': regulation, 'code': code, 'label': label})


def safeguard(regulation, code):
    return str(find('TransferSafeguard', f"./regulation='{regulation}' and ./code='{code}'")['id']['content'])


BASES = {
    "Hébergeur du CRM (Salesforce Inc.)": [
        ('GDPR', 'ADEQUACY', 'Inscrit au Data Privacy Framework'),
        ('UK_GDPR', 'ADEQUACY', 'Extension britannique du Data Privacy Framework'),
        ('CH_FADP', 'ADEQUACY', 'Swiss-U.S. Data Privacy Framework (annexe 1 OPDo)'),
        ('LGPD', 'SCC_ANPD', "Clauses de l'ANPD annexées au contrat d'hébergement"),
        ('PIPA', 'CONSENT', 'Consentement recueilli à la création du compte'),
    ],
    'Routage des e-mails transactionnels (prestataire en Irlande)': [
        ('UK_GDPR', 'ADEQUACY', "L'EEE est couvert par les règlements d'adéquation britanniques"),
        ('CH_FADP', 'ADEQUACY', "L'EEE figure à l'annexe 1 de l'OPDo"),
        ('LGPD', 'SCC_ANPD', "Clauses de l'ANPD annexées au contrat de routage"),
        ('PIPA', 'CONSENT', 'Consentement recueilli à la création du compte'),
    ],
}
for recipient, bases in BASES.items():
    transfer = find('Transfer', f"./recipient='{recipient.replace(chr(39), chr(39) * 2)}'")
    if not transfer:
        print('transfer not found:', recipient)
        continue
    for regulation, code, note in bases:
        ensure('TransferBasis', f"./transfer='{transfer['id']['content']}' and ./regulation='{regulation}'",
               {'transfer': str(transfer['id']['content']), 'regulation': regulation, 'safeguard': safeguard(regulation, code), 'note': note})

# a purpose of "sale or sharing" in the CCPA sense: the advertising partners' audience
activity = find('ProcessingActivity', "./name='Prospection commerciale par voie électronique'")
share = ensure('Purpose', f"./activity='{activity['id']['content']}' and ./label='Partage avec des partenaires publicitaires'",
       {'activity': str(activity['id']['content']), 'label': 'Partage avec des partenaires publicitaires',
        'legalBasis': str(find('LegalBasis', "./regulation='GDPR' and ./code='CONSENT'")['id']['content']),
        'retentionMonths': 13, 'retentionStart': 'COLLECTION', 'consentRequired': True, 'saleOrSharing': True})
ensure('ConsentText', f"./purpose='{share}' and ./version='1'", {'purpose': str(share), 'version': '1', 'locale': 'fr-FR', 'validFrom': '2026-10-22',
       'text': "J'accepte que mes coordonnées et mes centres d'intérêt soient partagés avec les partenaires publicitaires de la marque "
               "pour me proposer des offres personnalisées. Je peux retirer mon consentement à tout moment depuis mon espace client."})
# a purpose using sensitive personal information in the CCPA sense (precise geolocation): what LIMIT_SENSITIVE restricts
geo = ensure('Purpose', f"./activity='{activity['id']['content']}' and ./label='Offres géolocalisées (localisation précise)'",
             {'activity': str(activity['id']['content']), 'label': 'Offres géolocalisées (localisation précise)',
              'legalBasis': str(find('LegalBasis', "./regulation='GDPR' and ./code='CONSENT'")['id']['content']),
              'retentionMonths': 6, 'retentionStart': 'COLLECTION', 'consentRequired': True, 'usesSensitiveData': True})
ensure('ConsentText', f"./purpose='{geo}' and ./version='1'", {'purpose': str(geo), 'version': '1', 'locale': 'fr-FR', 'validFrom': '2026-10-22',
       'text': "J'accepte que ma position précise soit utilisée pour me proposer les offres des magasins proches. Je peux retirer mon consentement "
               "à tout moment dans les réglages de l'application."})
print('international settings in place')
