#!/usr/bin/env python3
"""Sample register of processing for the B2C domain BTOC_CUSTOMERS (demo data, idempotent by name).

  EBX_AUTHORIZATION='Basic …' sample_register.py

Four activities a B2C retailer with a payment account keeps, each with its purposes, legal basis and retention, a
consent text where the basis is consent, and two recipients. Retention figures follow common French practice (CNIL
commercial reference framework: prospects 3 years after the last contact; accounting 10 years; AML/CFT 5 years after
the end of the relation, CMF L561-12) and are meant to be reviewed by the DPO.
"""
import json, os, sys, urllib.error, urllib.parse, urllib.request

BASE = os.environ.get('EBX_URL', 'http://localhost:8080') + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/'
AUTH = os.environ['EBX_AUTHORIZATION']
DOMAIN = 'BTOC_CUSTOMERS'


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


def find(table, predicate):
    rows = call('GET', BASE + table + '?pageSize=100&filter=' + urllib.parse.quote(predicate))['rows']
    return rows[0]['content'] if rows else None


def ensure(table, predicate, content):
    """Creates the row if no row matches the predicate; answers its id."""
    row = find(table, predicate)
    if row is None:
        call('POST', BASE + table, {'rows': [{'content': {k: wrap(v) for k, v in content.items() if v is not None}}]})
        row = find(table, predicate)
        print(f'{table}: created {predicate}')
    return row['id']['content']


def wrap(v):
    return {'content': [{'content': x} for x in v]} if isinstance(v, list) else {'content': v}


def basis(code):
    return str(find('LegalBasis', f"./regulation='GDPR' and ./code='{code}'")['id']['content'])


def q(text):
    return text.replace("'", "''")


ACTIVITIES = [
    {'name': 'Gestion de la relation client et facturation',
     'description': "Ouverture et tenue du compte client, commandes, livraisons, service après-vente et facturation.",
     'controllerRole': 'CONTROLLER', 'internalOwner': 'Direction de la relation client', 'status': 'ACTIVE',
     'subjectCategories': ['CUSTOMER'], 'dataCategories': ['IDENTITY', 'CONTACT', 'FINANCIAL'],
     'securityMeasures': "Accès par profil, journalisation, chiffrement des sauvegardes, IBAN masqué à l'affichage.",
     'highRisk': False, 'dpiaRequired': False,
     'purposes': [('Exécution du contrat (compte, commandes, service client)', 'CONTRACT', 60, 'END_OF_RELATION', False),
                  ('Facturation et pièces comptables', 'LEGAL_OBLIGATION', 120, 'END_OF_CONTRACT', False)],
     'transfers': [('Hébergeur du CRM (Salesforce Inc.)', 'US', 'SCC',
                    "Clauses types de la Commission en plus de l'inscription au Data Privacy Framework."),
                   ("Routage des e-mails transactionnels (prestataire en Irlande)", 'IE', None, None)]},
    {'name': 'Prospection commerciale par voie électronique',
     'description': "Envoi de la lettre d'information et d'offres personnalisées par e-mail et SMS.",
     'controllerRole': 'CONTROLLER', 'internalOwner': 'Direction marketing', 'status': 'ACTIVE',
     'subjectCategories': ['CUSTOMER', 'PROSPECT'], 'dataCategories': ['IDENTITY', 'CONTACT', 'BEHAVIOUR'],
     'securityMeasures': "Lien de désinscription dans chaque envoi, liste d'opposition consultée avant chaque campagne.",
     'highRisk': False, 'dpiaRequired': False,
     'purposes': [("Lettre d'information et offres (prospects)", 'CONSENT', 36, 'LAST_CONTACT', True),
                  ('Offres sur des produits analogues (clients)', 'LEGITIMATE_INTERESTS', 36, 'LAST_CONTACT', False)],
     'transfers': []},
    {'name': 'Lutte contre le blanchiment et le financement du terrorisme (KYC)',
     'description': "Identification et vérification d'identité à l'ouverture du compte de paiement, criblage sur les listes de gel des avoirs, vigilance constante.",
     'controllerRole': 'CONTROLLER', 'internalOwner': 'Conformité LCB-FT', 'status': 'ACTIVE',
     'subjectCategories': ['CUSTOMER'], 'dataCategories': ['IDENTITY', 'ID_DOCUMENT', 'FINANCIAL', 'KYC'],
     'securityMeasures': "Accès réservé à la conformité, pièces d'identité chiffrées, journalisation renforcée.",
     'highRisk': True, 'dpiaRequired': True, 'dpiaDone': True, 'dpiaDate': '2026-09-15',
     'purposes': [('Vigilance LCB-FT (identification, criblage, revue périodique)', 'LEGAL_OBLIGATION', 60, 'END_OF_RELATION', False)],
     'transfers': []},
    {'name': 'Segmentation et statistiques clients',
     'description': "Segmentation par fidélité et panier moyen pour piloter l'offre ; résultats agrégés.",
     'controllerRole': 'CONTROLLER', 'internalOwner': 'Direction marketing', 'status': 'ACTIVE',
     'subjectCategories': ['CUSTOMER'], 'dataCategories': ['BEHAVIOUR'],
     'securityMeasures': "Données pseudonymisées dans l'entrepôt, résultats publiés agrégés uniquement.",
     'highRisk': False, 'dpiaRequired': False,
     'purposes': [('Segmentation et statistiques', 'LEGITIMATE_INTERESTS', 24, 'COLLECTION', False)],
     'transfers': []},
]

CONSENT_TEXT = ("J'accepte de recevoir la lettre d'information et des offres personnalisées par e-mail et SMS. "
                "Je peux retirer mon consentement à tout moment par le lien présent dans chaque message.")

for activity in ACTIVITIES:
    content = {k: v for k, v in activity.items() if k not in ('purposes', 'transfers')}
    content['domain'] = DOMAIN
    activity_id = ensure('ProcessingActivity', f"./name='{q(activity['name'])}'", content)
    for label, code, months, start, with_text in activity['purposes']:
        purpose_id = ensure('Purpose', f"./activity='{activity_id}' and ./label='{q(label)}'",
                            {'activity': str(activity_id), 'label': label, 'legalBasis': basis(code),
                             'retentionMonths': months, 'retentionStart': start, 'consentRequired': code == 'CONSENT'})
        if with_text:
            ensure('ConsentText', f"./purpose='{purpose_id}' and ./version='1'",
                   {'purpose': str(purpose_id), 'version': '1', 'locale': 'fr-FR', 'text': CONSENT_TEXT, 'validFrom': '2026-01-01'})
    for recipient, country, safeguard, note in activity['transfers']:
        sid = str(find('TransferSafeguard', f"./regulation='GDPR' and ./code='{safeguard}'")['id']['content']) if safeguard else None
        ensure('Transfer', f"./activity='{activity_id}' and ./recipient='{q(recipient)}'",
               {'activity': str(activity_id), 'recipient': recipient, 'country': country, 'safeguard': sid, 'note': note})
# the systems outside EBX that know the B2C customers, and how each receives an erasure order (lot 6)
SYSTEMS = [
    {'code': 'Salesforce', 'label': 'CRM Salesforce', 'channel': 'KAFKA', 'orderFlow': 'Privacy: erasure orders -> Kafka', 'owner': 'Direction de la relation client',
     'description': "Contacts et historique du service client. Reçoit les ordres sur le topic privacy.erasure.orders et répond sur privacy.erasure.acks."},
    {'code': 'DataWarehouse', 'label': 'Entrepôt de données', 'channel': 'REST', 'owner': 'Direction des données',
     'description': "Tables pseudonymisées de l'entrepôt. Son traitement de purge rend compte par l'opération erasure.acknowledge du contrat."},
    {'code': 'PaperArchive', 'label': 'Archives papier', 'channel': 'MANUAL', 'owner': 'Service des archives',
     'description': "Dossiers papier : l'archiviste confirme la destruction à la main dans l'exécution de la demande."},
]
for system in SYSTEMS:
    if not find('ExternalSystem', f"./code='{system['code']}'"):
        call('POST', BASE + 'ExternalSystem', {'rows': [{'content': {k: wrap(v) for k, v in {**system, 'active': True}.items()}}]})
print('sample register in place for', DOMAIN)
