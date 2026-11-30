#!/usr/bin/env python3
"""Writes the English twin ('<field>En') of every French reference text of PrivacyGovernance, over Data Services.

  EBX_AUTHORIZATION='Basic …' english.py [--check]

Reference and demo texts are written in French (the field itself); the screens and answers read '<field>En' when the
session is not French. Translations are keyed by the French text, not by the record key (auto-increment keys differ
from one instance to the next), so the script can be replayed after any load or demo preparation. A twin already equal
to its translation is left alone. --check writes nothing and lists the French texts with no translation.
"""
import json, os, sys, urllib.error, urllib.request

BASE = os.environ.get('EBX_URL', 'http://localhost:8080') + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/'
AUTH = os.environ['EBX_AUTHORIZATION']

SAME = object()   # the text is already English (a proper name, an English title)

REGULATION = {
    'name': {
        'Act on the Protection of Personal Information': SAME,
        'Privacy Act 1988 (Notifiable Data Breaches)': SAME,
        'California Consumer Privacy Act (modifié par le CPRA) et règlement CPPA':
            'California Consumer Privacy Act (as amended by the CPRA) and CPPA regulations',
        'Loi fédérale sur la protection des données (nLPD) et OPDo':
            'Federal Act on Data Protection (FADP) and Data Protection Ordinance (DPO)',
        'Digital Personal Data Protection Act 2023 et règles 2025': 'Digital Personal Data Protection Act 2023 and 2025 Rules',
        'Règlement (UE) 2016/679 (RGPD)': 'Regulation (EU) 2016/679 (GDPR)',
        'Lei Geral de Proteção de Dados (Lei 13.709/2018)': 'Lei Geral de Proteção de Dados (Law 13.709/2018)',
        'Personal Information Protection Act': SAME,
        'Personal Information Protection and Electronic Documents Act': SAME,
        'Personal Information Protection Law': SAME,
        'Loi sur la protection des renseignements personnels dans le secteur privé (Loi 25)':
            'Act respecting the protection of personal information in the private sector (Law 25)',
        'Personal Data Protection Act 2012': SAME,
        'UK GDPR et Data Protection Act 2018 (modifiés par le Data (Use and Access) Act 2025)':
            'UK GDPR and Data Protection Act 2018 (as amended by the Data (Use and Access) Act 2025)',
    },
    'zone': {
        'Japon': 'Japan', 'Australie': 'Australia', 'Californie': 'California', 'Suisse': 'Switzerland', 'Inde': 'India',
        'UE et EEE': 'EU and EEA', 'Brésil': 'Brazil', 'Corée du Sud': 'South Korea', 'Canada (fédéral)': 'Canada (federal)',
        'Chine': 'China', 'Québec': 'Quebec', 'Singapour': 'Singapore', 'Royaume-Uni': 'United Kingdom',
    },
    'breachAuthorityRule': {
        'Rapport rapide, rapport final sous 30 jours (60 en cas de malveillance) (règles art. 8)':
            'Prompt report, final report within 30 days (60 for a malicious act) (Rules art. 8)',
        'Évaluation sous 30 jours (s. 26WH), puis dès que possible si risque de préjudice grave':
            'Assessment within 30 days (s. 26WH), then as soon as practicable if serious harm is likely',
        "Exemplaire de la notification à l'Attorney General si plus de 500 résidents touchés (Civ. Code 1798.82)":
            'Copy of the notice to the Attorney General if more than 500 residents are affected (Civ. Code 1798.82)',
        'Dans les meilleurs délais si risque élevé (art. 24 al. 1)': 'As soon as possible if the risk is high (art. 24 para. 1)',
        'Sans délai, rapport détaillé au Board sous 72 h (règle 7)': 'Without delay, detailed report to the Board within 72 h (rule 7)',
        'Sans retard injustifié, au plus tard 72 h après en avoir pris connaissance, sauf risque improbable (art. 33)':
            'Without undue delay, no later than 72 h after becoming aware of it, unless a risk is unlikely (art. 33)',
        "3 jours ouvrés après avoir su que l'incident touche des données personnelles (résolution ANPD 15/2024, art. 6)":
            '3 business days after learning that the incident affects personal data (ANPD Resolution 15/2024, art. 6)',
        '72 h si 1 000 personnes ou plus, données sensibles ou piratage (décret art. 40)':
            '72 h for 1,000 persons or more, sensitive data or hacking (Decree art. 40)',
        'Dès que possible si risque réel de préjudice grave (s. 10.1)': 'As soon as feasible if there is a real risk of significant harm (s. 10.1)',
        'Immédiatement (art. 57)': 'Immediately (art. 57)',
        'Si risque de préjudice sérieux, à la CAI (délai à confirmer) ; registre des incidents obligatoire':
            'If there is a risk of serious injury, to the CAI (deadline to be confirmed); an incident register is mandatory',
        'Dès que possible, au plus tard 3 jours après avoir jugé la violation notifiable (s. 26D)':
            'As soon as practicable, no later than 3 days after assessing the breach as notifiable (s. 26D)',
        'Sans retard injustifié, 72 h au plus (art. 33)': 'Without undue delay, 72 h at most (art. 33)',
    },
    'breachSubjectsRule': {
        'Oui (art. 26(2))': 'Yes (art. 26(2))',
        'Même condition': 'Same condition',
        '30 jours depuis la découverte, depuis le 1er janvier 2026 (SB 446, à confirmer sur le texte)':
            '30 days from discovery, since 1 January 2026 (SB 446, to be confirmed against the text)',
        'Si nécessaire à leur protection ou sur demande du PFPDT (art. 24 al. 4)':
            'If needed for their protection or if the FDPIC requests it (art. 24 para. 4)',
        'Sans délai (règle 7)': 'Without delay (rule 7)',
        'Sans retard injustifié si risque élevé (art. 34)': 'Without undue delay if the risk is high (art. 34)',
        '3 jours ouvrés (résolution ANPD 15/2024, art. 9)': '3 business days (ANPD Resolution 15/2024, art. 9)',
        '72 h (décret art. 39)': '72 h (Decree art. 39)',
        'Immédiatement (art. 57)': 'Immediately (art. 57)',
        "Après l'autorité (s. 26D)": 'After the authority (s. 26D)',
    },
    'notes': {
        'Communication « sans délai » (art. 33(2)).': 'Disclosure "without delay" (art. 33(2)).',
        "Accès : délai raisonnable, 30 jours en pratique selon l'OAIC. Capacité présumée à partir de 15 ans.":
            'Access: a reasonable period, 30 days in practice according to the OAIC. Capacity presumed from age 15.',
        "Vente ou partage des moins de 16 ans sur accord exprès ; du parent en dessous de 13 ans (1798.120(c)).":
            'Sale or sharing of data of persons under 16 only with their express consent; of a parent below 13 (1798.120(c)).',
        "Accès : 30 jours (art. 25 al. 7, OPDo art. 18). Pas d'âge de consentement dans la loi.":
            'Access: 30 days (art. 25 para. 7, DPO art. 18). No age of consent in the Act.',
        "Réclamations traitées en 90 jours au plus (règle 14(3)). L'essentiel des règles s'applique vers mai 2027.":
            'Grievances handled within 90 days at most (rule 14(3)). Most of the Rules apply from around May 2027.',
        "Âge du consentement : 16 ans, chaque État peut descendre jusqu'à 13 (art. 8) ; France : 15 ans (loi Informatique et Libertés, art. 45). "
        "Autorité : celle de l'État membre (guichet unique). Adéquation reconnue aussi pour l'Organisation européenne des brevets (2025-07-15).":
            'Age of consent: 16, each Member State may lower it to 13 (art. 8); France: 15 (Loi Informatique et Libertés, art. 45). '
            "Authority: the Member State's (one-stop shop). Adequacy also recognised for the European Patent Organisation (2025-07-15).",
        "Accès : immédiat en format simplifié, ou 15 jours pour une déclaration complète (art. 19). Âge de 12 ans à confirmer (ECA).":
            'Access: immediately in a simplified format, or 15 days for a complete statement (art. 19). Age of 12 to be confirmed (ECA).',
        "Accès : 10 jours (décret art. 41(4)). Source : reproduction privée du décret (Prighter).":
            'Access: 10 days (Decree art. 41(4)). Source: a private copy of the Decree (Prighter).',
        "Accès : 30 jours, prolongeables de 30 (s. 8). Pas de droit à l'effacement ni à la portabilité en vigueur.":
            'Access: 30 days, extendable by 30 (s. 8). No right to erasure or to portability in force.',
        "Réponse « en temps utile », sans délai chiffré (art. 45-46). Transfert : évaluation de sécurité, certification ou contrat type de la CAC (art. 38).":
            'Answer "in a timely manner", with no figure given (art. 45-46). Transfer: CAC security assessment, certification or standard contract (art. 38).',
        "Accès et rectification : 30 jours, le silence vaut refus. Analyse d'impact avant toute communication hors du Québec.":
            'Access and rectification: 30 days, silence counts as refusal. Impact assessment before any disclosure outside Quebec.',
        "Accès : 30 jours, sinon informer par écrit du délai (règlement 2021, reg. 5). Âge : lignes directrices PDPC 2024.":
            'Access: 30 days, otherwise tell the person in writing when (2021 Regulations, reg. 5). Age: PDPC 2024 guidelines.',
        "Délai : un mois depuis le plus tardif de la réception, de l'identité reçue ou des frais payés ; suspendu pendant une demande de précision "
        "pour un accès (art. 12A, en vigueur le 5 février 2026).":
            'Deadline: one month from the latest of receipt, identity received or fee paid; paused while clarification of an access request is '
            'sought (art. 12A, in force on 5 February 2026).',
    },
}

LEGAL_BASIS = {'label': {
    'Consentement': 'Consent', "Exécution d'un contrat": 'Performance of a contract', 'Obligation légale': 'Legal obligation',
    'Intérêts vitaux': 'Vital interests', "Mission d'intérêt public": 'Task in the public interest', 'Intérêts légitimes': 'Legitimate interests',
    'Politiques publiques': 'Public policies', 'Études par un organisme de recherche': 'Studies by a research body',
    'Exercice de droits en justice': 'Exercise of rights in legal proceedings', 'Protection de la vie': 'Protection of life',
    'Protection de la santé': 'Protection of health', 'Protection du crédit': 'Credit protection',
}}

PERSONAL_DATA_CATEGORY = {'label': {
    'Habitudes et préférences': 'Habits and preferences', "Données biométriques d'identification": 'Biometric data for identification',
    'Coordonnées': 'Contact details', 'Condamnations et infractions pénales': 'Criminal convictions and offences',
    'Situation familiale': 'Family situation', 'Données bancaires et financières': 'Bank and financial data',
    'Données génétiques': 'Genetic data', 'Santé': 'Health', 'Identité (nom, prénom, date de naissance)': 'Identity (name, first name, date of birth)',
    "Pièce d'identité et identifiant national": 'Identity document and national identifier', 'Image et voix': 'Image and voice',
    'Dossier KYC (vigilance, criblage, personne exposée)': 'KYC file (due diligence, screening, politically exposed person)',
    'Localisation': 'Location', 'Identifiants en ligne': 'Online identifiers', 'Opinions politiques': 'Political opinions',
    'Vie professionnelle': 'Professional life', 'Origine raciale ou ethnique': 'Racial or ethnic origin',
    'Convictions religieuses ou philosophiques': 'Religious or philosophical beliefs',
    'Vie sexuelle ou orientation sexuelle': 'Sex life or sexual orientation', 'Appartenance syndicale': 'Trade union membership',
}}

DATA_SUBJECT_CATEGORY = {'label': {
    'Client': 'Customer', 'Salarié': 'Employee', 'Mineur': 'Minor', 'Prospect': 'Prospect',
    "Contact d'un fournisseur": 'Supplier contact',
}}

COUNTRY = {'name': {
    'Andorre': 'Andorra', 'Argentine': 'Argentina', 'Autriche': 'Austria', 'Australie': 'Australia', 'Belgique': 'Belgium',
    'Bulgarie': 'Bulgaria', 'Brésil': 'Brazil', 'Canada': 'Canada', 'Québec': 'Quebec', 'Suisse': 'Switzerland', 'Chine': 'China',
    'Chypre': 'Cyprus', 'Tchéquie': 'Czechia', 'Allemagne': 'Germany', 'Danemark': 'Denmark', 'Estonie': 'Estonia',
    'Espagne': 'Spain', 'Finlande': 'Finland', 'Îles Féroé': 'Faroe Islands', 'France': 'France', 'Royaume-Uni': 'United Kingdom',
    'Guernesey': 'Guernsey', 'Grèce': 'Greece', 'Croatie': 'Croatia', 'Hongrie': 'Hungary', 'Irlande': 'Ireland',
    'Israël': 'Israel', 'Île de Man': 'Isle of Man', 'Inde': 'India', 'Islande': 'Iceland', 'Italie': 'Italy', 'Jersey': 'Jersey',
    'Japon': 'Japan', 'Corée du Sud': 'South Korea', 'Liechtenstein': 'Liechtenstein', 'Lituanie': 'Lithuania',
    'Luxembourg': 'Luxembourg', 'Lettonie': 'Latvia', 'Malte': 'Malta', 'Pays-Bas': 'Netherlands', 'Norvège': 'Norway',
    'Nouvelle-Zélande': 'New Zealand', 'Pologne': 'Poland', 'Portugal': 'Portugal', 'Roumanie': 'Romania', 'Suède': 'Sweden',
    'Singapour': 'Singapore', 'Slovénie': 'Slovenia', 'Slovaquie': 'Slovakia', 'États-Unis': 'United States',
    'Californie': 'California', 'Uruguay': 'Uruguay',
}}

COUNTRY_REGULATION = {'transferNote': {
    'Décision du 2026-01-26': 'Decision of 2026-01-26', 'Organisations commerciales (PIPEDA)': 'Commercial organisations (PIPEDA)',
    'Modifiée en décembre 2025': 'Amended in December 2025',
    'Organisations inscrites au Data Privacy Framework': 'Organisations listed under the Data Privacy Framework',
}}

# official names in English where the authority publishes one; a name already in English stays as it is
SUPERVISORY_AUTHORITY = {'name': {
    'Österreichische Datenschutzbehörde': 'Austrian Data Protection Authority (Datenschutzbehörde)',
    'Autorité de protection des données / Gegevensbeschermingsautoriteit': 'Belgian Data Protection Authority',
    'Autoridade Nacional de Proteção de Dados': 'National Data Protection Authority of Brazil (ANPD)',
    'Commissariat à la protection de la vie privée du Canada': 'Office of the Privacy Commissioner of Canada',
    "Commission d'accès à l'information du Québec": "Quebec's Commission d'accès à l'information (CAI)",
    'Préposé fédéral à la protection des données et à la transparence': 'Federal Data Protection and Information Commissioner (FDPIC)',
    "Commission nationale de l'informatique et des libertés": 'French Data Protection Authority (CNIL)',
    'Úřad pro ochranu osobních údajů': 'Office for Personal Data Protection (Czech Republic)',
    'Der Bundesbeauftragte für den Datenschutz und die Informationsfreiheit (BfDI)':
        'Federal Commissioner for Data Protection and Freedom of Information (BfDI)',
    'Datatilsynet': SAME,
    'Andmekaitse Inspektsioon': 'Estonian Data Protection Inspectorate',
    'Agencia Española de Protección de Datos': 'Spanish Data Protection Agency (AEPD)',
    'Tietosuojavaltuutetun toimisto': 'Office of the Data Protection Ombudsman (Finland)',
    'Hellenic Data Protection Authority (Αρχή Προστασίας Δεδομένων Προσωπικού Χαρακτήρα)': 'Hellenic Data Protection Authority',
    'Commission for Personal Data Protection (Комисия за защита на личните данни)': 'Commission for Personal Data Protection',
    'Agencija za zaštitu osobnih podataka': 'Croatian Personal Data Protection Agency (AZOP)',
    'Nemzeti Adatvédelmi és Információszabadság Hatóság': 'Hungarian National Authority for Data Protection and Freedom of Information',
    'Persónuvernd': 'Icelandic Data Protection Authority (Persónuvernd)',
    'Garante per la protezione dei dati personali': 'Italian Data Protection Authority (Garante)',
    'Datenschutzstelle Liechtenstein': 'Data Protection Authority of Liechtenstein',
    'Valstybinė duomenų apsaugos inspekcija': 'State Data Protection Inspectorate (Lithuania)',
    'Commission nationale pour la protection des données': 'National Commission for Data Protection (Luxembourg)',
    'Datu valsts inspekcija': 'Data State Inspectorate (Latvia)',
    'Autoriteit Persoonsgegevens': 'Dutch Data Protection Authority (Autoriteit Persoonsgegevens)',
    'Urząd Ochrony Danych Osobowych': 'Personal Data Protection Office (Poland)',
    'Comissão Nacional de Proteção de Dados': 'National Data Protection Commission (Portugal)',
    'Autoritatea Națională de Supraveghere a Prelucrării Datelor cu Caracter Personal':
        'National Supervisory Authority for Personal Data Processing (Romania)',
    'Integritetsskyddsmyndigheten': 'Swedish Authority for Privacy Protection (IMY)',
    'Informacijski pooblaščenec': 'Information Commissioner of the Republic of Slovenia',
    'Úrad na ochranu osobných údajov Slovenskej republiky': 'Office for Personal Data Protection of the Slovak Republic',
    'Office of the Australian Information Commissioner': SAME, 'Cyberspace Administration of China': SAME,
    'Commissioner for Personal Data Protection': SAME, 'Data Protection Commission': SAME, 'Data Protection Board of India': SAME,
    'Personal Information Protection Commission': SAME, 'Information and Data Protection Commissioner': SAME,
    'Personal Data Protection Commission': SAME, 'Information Commission': SAME, 'California Attorney General': SAME,
    'California Privacy Protection Agency': SAME,
}}

TRANSFER_SAFEGUARD = {'label': {
    "Décision d'adéquation": 'Adequacy decision',
    'Instrument juridiquement contraignant entre autorités publiques': 'Legally binding instrument between public authorities',
    "Règles d'entreprise contraignantes": 'Binding corporate rules', 'Clauses types de la Commission': 'Standard contractual clauses of the Commission',
    "Clauses types d'une autorité de contrôle": 'Standard clauses of a supervisory authority', 'Code de conduite approuvé': 'Approved code of conduct',
    'Mécanisme de certification approuvé': 'Approved certification mechanism', 'Clauses contractuelles autorisées': 'Authorised contractual clauses',
    'Dérogation pour une situation particulière': 'Derogation for a specific situation',
    'Règlement de transfert (test de protection)': 'Transfer regulations (data protection test)',
    'International Data Transfer Agreement ou Addendum aux clauses UE': 'International Data Transfer Agreement or Addendum to the EU clauses',
    'Constat du Conseil fédéral': 'Finding of the Federal Council',
    'Traité, clauses de protection, garanties spécifiques, clauses types ou règles contraignantes':
        'Treaty, data protection clauses, specific safeguards, standard clauses or binding rules',
    'Dérogation': 'Derogation',
    "Règlement d'adéquation britannique (pont de données, dont l'extension britannique du Data Privacy Framework)":
        'UK adequacy regulations (data bridge, including the UK Extension to the Data Privacy Framework)',
    "Pays reconnu adéquat par l'ANPD (art. 33, I)": 'Country recognised as adequate by the ANPD (art. 33, I)',
    "Clauses contractuelles types de l'ANPD (Résolution CD/ANPD n° 19/2024)": 'ANPD standard contractual clauses (Resolution CD/ANPD No. 19/2024)',
    'Contrat type de la CAC pour les transferts sortants (art. 38)': 'CAC standard contract for outbound transfers (art. 38)',
    'Évaluation de sécurité par la CAC (art. 40)': 'Security assessment by the CAC (art. 40)',
    'Certification de protection des informations personnelles (art. 38)': 'Personal information protection certification (art. 38)',
    'Consentement séparé de la personne au transfert (art. 28-8)': "The person's separate consent to the transfer (art. 28-8)",
    'Certification ISMS-P du destinataire (art. 28-8)': "The recipient's ISMS-P certification (art. 28-8)",
}}

REGISTERED_DOMAIN = {'label': {
    'Clients B2C (FastTrack BtoCCustomers)': 'B2C customers (FastTrack BtoCCustomers)', 'Dossiers KYC (LCB-FT)': 'KYC files (AML/CFT)',
}}

EXTERNAL_SYSTEM = {
    'label': {'Entrepôt de données': 'Data warehouse', 'ERP historique (test)': 'Legacy ERP (test)', 'Archives papier': 'Paper archives',
              'CRM Salesforce': 'Salesforce CRM'},
    'description': {
        "Tables pseudonymisées de l'entrepôt. Son traitement de purge rend compte par l'opération erasure.acknowledge du contrat.":
            "Pseudonymised tables of the warehouse. Its purge job reports back through the contract's erasure.acknowledge operation.",
        "Dossiers papier : l'archiviste confirme la destruction à la main dans l'exécution de la demande.":
            'Paper files: the archivist confirms the destruction by hand in the execution of the request.',
        'Contacts et historique du service client. Reçoit les ordres sur le topic privacy.erasure.orders et répond sur privacy.erasure.acks.':
            'Contacts and customer service history. Receives the orders on the topic privacy.erasure.orders and answers on privacy.erasure.acks.',
    },
    'owner': {'Direction des données': 'Data department', 'Équipe ERP': 'ERP team', 'Service des archives': 'Records office',
              'Direction de la relation client': 'Customer relations department'},
}

PROCESSING_ACTIVITY = {
    'name': {
        'Gestion de la relation client et facturation': 'Customer relationship management and invoicing',
        'Prospection commerciale par voie électronique': 'Electronic direct marketing',
        'Lutte contre le blanchiment et le financement du terrorisme (KYC)': 'Anti-money laundering and counter-terrorist financing (KYC)',
        'Segmentation et statistiques clients': 'Customer segmentation and statistics',
    },
    'description': {
        'Ouverture et tenue du compte client, commandes, livraisons, service après-vente et facturation.':
            'Opening and keeping the customer account, orders, deliveries, after-sales service and invoicing.',
        "Envoi de la lettre d'information et d'offres personnalisées par e-mail et SMS.":
            'Sending the newsletter and personalised offers by e-mail and text message.',
        "Identification et vérification d'identité à l'ouverture du compte de paiement, criblage sur les listes de gel des avoirs, vigilance constante.":
            'Identification and identity verification when the payment account is opened, screening against asset-freeze lists, ongoing due diligence.',
        "Segmentation par fidélité et panier moyen pour piloter l'offre ; résultats agrégés.":
            'Segmentation by loyalty and average basket to steer the offer; aggregated results.',
    },
    'internalOwner': {'Direction de la relation client': 'Customer relations department', 'Direction marketing': 'Marketing department',
                      'Conformité LCB-FT': 'AML/CFT compliance'},
    'securityMeasures': {
        "Accès par profil, journalisation, chiffrement des sauvegardes, IBAN masqué à l'affichage.":
            'Access by profile, logging, encrypted backups, IBAN masked on screen.',
        'Lien de désinscription dans chaque envoi, liste d\'opposition consultée avant chaque campagne.':
            'Unsubscribe link in every message, objection list checked before every campaign.',
        "Accès réservé à la conformité, pièces d'identité chiffrées, journalisation renforcée.":
            'Access restricted to compliance, encrypted identity documents, enhanced logging.',
        "Données pseudonymisées dans l'entrepôt, résultats publiés agrégés uniquement.":
            'Pseudonymised data in the warehouse, only aggregated results published.',
    },
}

PURPOSE = {'label': {
    'Exécution du contrat (compte, commandes, service client)': 'Performance of the contract (account, orders, customer service)',
    'Facturation et pièces comptables': 'Invoicing and accounting records',
    "Lettre d'information et offres (prospects)": 'Newsletter and offers (prospects)',
    'Offres sur des produits analogues (clients)': 'Offers on similar products (customers)',
    'Vigilance LCB-FT (identification, criblage, revue périodique)': 'AML/CFT due diligence (identification, screening, periodic review)',
    'Segmentation et statistiques': 'Segmentation and statistics',
    'Partage avec des partenaires publicitaires': 'Sharing with advertising partners',
    'Offres géolocalisées (localisation précise)': 'Location-based offers (precise location)',
}}

TRANSFER = {
    'recipient': {'Hébergeur du CRM (Salesforce Inc.)': 'CRM host (Salesforce Inc.)',
                  'Routage des e-mails transactionnels (prestataire en Irlande)': 'Transactional e-mail delivery (provider in Ireland)'},
    'note': {"Clauses types de la Commission en plus de l'inscription au Data Privacy Framework.":
             'Standard contractual clauses of the Commission on top of the Data Privacy Framework listing.'},
}

TRANSFER_BASIS = {'note': {
    'Inscrit au Data Privacy Framework': 'Listed under the Data Privacy Framework',
    'Extension britannique du Data Privacy Framework': 'UK Extension to the Data Privacy Framework',
    'Swiss-U.S. Data Privacy Framework (annexe 1 OPDo)': 'Swiss-U.S. Data Privacy Framework (annex 1 DPO)',
    "Clauses de l'ANPD annexées au contrat d'hébergement": 'ANPD clauses annexed to the hosting contract',
    'Consentement recueilli à la création du compte': 'Consent collected when the account was created',
    "L'EEE est couvert par les règlements d'adéquation britanniques": 'The EEA is covered by the UK adequacy regulations',
    "L'EEE figure à l'annexe 1 de l'OPDo": 'The EEA is listed in annex 1 of the DPO',
    "Clauses de l'ANPD annexées au contrat de routage": 'ANPD clauses annexed to the e-mail delivery contract',
}}

TABLES = {
    'Regulation': REGULATION, 'LegalBasis': LEGAL_BASIS, 'PersonalDataCategory': PERSONAL_DATA_CATEGORY,
    'DataSubjectCategory': DATA_SUBJECT_CATEGORY, 'Country': COUNTRY, 'CountryRegulation': COUNTRY_REGULATION,
    'SupervisoryAuthority': SUPERVISORY_AUTHORITY, 'TransferSafeguard': TRANSFER_SAFEGUARD, 'RegisteredDomain': REGISTERED_DOMAIN,
    'ExternalSystem': EXTERNAL_SYSTEM, 'ProcessingActivity': PROCESSING_ACTIVITY, 'Purpose': PURPOSE, 'Transfer': TRANSFER,
    'TransferBasis': TRANSFER_BASIS,
}


def call(method, url, body=None):
    request = urllib.request.Request(url, data=json.dumps(body).encode() if body is not None else None, method=method)
    request.add_header('Authorization', AUTH)
    request.add_header('Accept', 'application/json')
    if body is not None:
        request.add_header('Content-Type', 'application/json')
    try:
        with urllib.request.urlopen(request, timeout=600) as response:
            text = response.read().decode('utf-8')
            return response.status, (json.loads(text) if text.strip() else None)
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode('utf-8', 'replace')[:300]


def rows(table):
    url, out = BASE + table + '?pageSize=1000&includeSelector=false', []
    while url:
        _, page = call('GET', url)
        out += page.get('rows', [])
        url = (page.get('pagination') or {}).get('nextPage')
    return out


def value(row, field):
    node = row['content'].get(field)
    return node.get('content') if isinstance(node, dict) else None


def main():
    check = '--check' in sys.argv
    written, kept, missing = 0, 0, []
    for table, fields in TABLES.items():
        for row in rows(table):
            changes = {}
            for field, translations in fields.items():
                french = value(row, field)
                if not french:
                    continue
                english = translations.get(french)
                if english is None:
                    missing.append(f'{table}.{field}: {french}')
                    continue
                english = french if english is SAME else english
                if value(row, field + 'En') == english:
                    kept += 1
                else:
                    changes[field + 'En'] = {'content': english}
            if changes and not check:
                code, answer = call('PUT', row['details'], {'content': changes})
                if code not in (200, 204):
                    print(f'{table} {row["details"]}: HTTP {code} {answer}', file=sys.stderr)
                    sys.exit(1)
            written += len(changes)
    print(f'{"to write" if check else "written"}: {written}, already right: {kept}, untranslated: {len(missing)}')
    for line in missing:
        print('  missing ' + line)
    sys.exit(1 if missing else 0)


if __name__ == '__main__':
    main()
