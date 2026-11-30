"""Reference data of PrivacyGovernance, curated by hand.

Deadlines and rights: checked on 2026-10-15 against the texts or the authorities' sites (sources in the design doc,
section "Réglementations couvertes"); anything not confirmed there is left empty (deadline UNSPECIFIED) or flagged
in `notes`. EU adequacy list: European Commission page, read 2026-10-20 (17 decisions, Brazil 2026-01-26).
Article references use the codes produced by legislation_gov_uk.py / fedlex.py ('Art.12(3)').
"""

EEA = [('AT', 'Autriche'), ('BE', 'Belgique'), ('BG', 'Bulgarie'), ('CY', 'Chypre'), ('CZ', 'Tchéquie'), ('DE', 'Allemagne'),
       ('DK', 'Danemark'), ('EE', 'Estonie'), ('ES', 'Espagne'), ('FI', 'Finlande'), ('FR', 'France'), ('GR', 'Grèce'),
       ('HR', 'Croatie'), ('HU', 'Hongrie'), ('IE', 'Irlande'), ('IT', 'Italie'), ('LT', 'Lituanie'), ('LU', 'Luxembourg'),
       ('LV', 'Lettonie'), ('MT', 'Malte'), ('NL', 'Pays-Bas'), ('PL', 'Pologne'), ('PT', 'Portugal'), ('RO', 'Roumanie'),
       ('SE', 'Suède'), ('SI', 'Slovénie'), ('SK', 'Slovaquie'), ('IS', 'Islande'), ('LI', 'Liechtenstein'), ('NO', 'Norvège')]
OTHER_COUNTRIES = [('GB', 'Royaume-Uni'), ('CH', 'Suisse'), ('US', 'États-Unis'), ('CA', 'Canada'), ('BR', 'Brésil'),
                   ('CN', 'Chine'), ('IN', 'Inde'), ('JP', 'Japon'), ('KR', 'Corée du Sud'), ('AU', 'Australie'),
                   ('SG', 'Singapour'), ('AD', 'Andorre'), ('AR', 'Argentine'), ('FO', 'Îles Féroé'), ('GG', 'Guernesey'),
                   ('IL', 'Israël'), ('IM', 'Île de Man'), ('JE', 'Jersey'), ('NZ', 'Nouvelle-Zélande'), ('UY', 'Uruguay')]
REGIONS = [('US-CA', 'Californie', 'US'), ('CA-QC', 'Québec', 'CA')]

AUTHORITIES = [   # code, name, country, website
    ('CNIL', "Commission nationale de l'informatique et des libertés", 'FR', 'https://www.cnil.fr'),
    ('UK_IC', 'Information Commission', 'GB', 'https://ico.org.uk'),
    ('CH_PFPDT', 'Préposé fédéral à la protection des données et à la transparence', 'CH', 'https://www.edoeb.admin.ch'),
    ('US_CA_CPPA', 'California Privacy Protection Agency', 'US-CA', 'https://cppa.ca.gov'),
    ('US_CA_AG', 'California Attorney General', 'US-CA', 'https://oag.ca.gov/privacy'),
    ('BR_ANPD', 'Autoridade Nacional de Proteção de Dados', 'BR', None),
    ('CA_QC_CAI', "Commission d'accès à l'information du Québec", 'CA-QC', 'https://www.cai.gouv.qc.ca'),
    ('CA_OPC', 'Commissariat à la protection de la vie privée du Canada', 'CA', 'https://www.priv.gc.ca'),
    ('CN_CAC', 'Cyberspace Administration of China', 'CN', None),
    ('IN_DPB', 'Data Protection Board of India', 'IN', None),
    ('JP_PPC', 'Personal Information Protection Commission', 'JP', 'https://www.ppc.go.jp'),
    ('KR_PIPC', 'Personal Information Protection Commission', 'KR', None),
    ('AU_OAIC', 'Office of the Australian Information Commissioner', 'AU', 'https://www.oaic.gov.au'),
    ('SG_PDPC', 'Personal Data Protection Commission', 'SG', 'https://www.pdpc.gov.sg'),
]

# code, name, zone, in force since, authority, breach hours, breach rule (authority), breach rule (persons), parental age, notes
REGULATIONS = [
    ('GDPR', 'Règlement (UE) 2016/679 (RGPD)', 'UE et EEE', '2018-05-25', None, 72,
     "Sans retard injustifié, au plus tard 72 h après en avoir pris connaissance, sauf risque improbable (art. 33)",
     "Sans retard injustifié si risque élevé (art. 34)", 16,
     "Âge du consentement : 16 ans, chaque État peut descendre jusqu'à 13 (art. 8) ; France : 15 ans (loi Informatique et Libertés, art. 45). "
     "Autorité : celle de l'État membre (guichet unique). Adéquation reconnue aussi pour l'Organisation européenne des brevets (2025-07-15)."),
    ('UK_GDPR', 'UK GDPR et Data Protection Act 2018 (modifiés par le Data (Use and Access) Act 2025)', 'Royaume-Uni', '2021-01-01', 'UK_IC', 72,
     'Sans retard injustifié, 72 h au plus (art. 33)', 'Sans retard injustifié si risque élevé (art. 34)', 13,
     "Délai : un mois depuis le plus tardif de la réception, de l'identité reçue ou des frais payés ; suspendu pendant une demande de précision "
     "pour un accès (art. 12A, en vigueur le 5 février 2026)."),
    ('CH_FADP', 'Loi fédérale sur la protection des données (nLPD) et OPDo', 'Suisse', '2023-09-01', 'CH_PFPDT', None,
     "Dans les meilleurs délais si risque élevé (art. 24 al. 1)", "Si nécessaire à leur protection ou sur demande du PFPDT (art. 24 al. 4)", None,
     "Accès : 30 jours (art. 25 al. 7, OPDo art. 18). Pas d'âge de consentement dans la loi."),
    ('CCPA', 'California Consumer Privacy Act (modifié par le CPRA) et règlement CPPA', 'Californie', '2020-01-01', 'US_CA_CPPA', None,
     "Exemplaire de la notification à l'Attorney General si plus de 500 résidents touchés (Civ. Code 1798.82)",
     "30 jours depuis la découverte, depuis le 1er janvier 2026 (SB 446, à confirmer sur le texte)", 16,
     "Vente ou partage des moins de 16 ans sur accord exprès ; du parent en dessous de 13 ans (1798.120(c))."),
    ('LGPD', 'Lei Geral de Proteção de Dados (Lei 13.709/2018)', 'Brésil', '2020-09-18', 'BR_ANPD', None,
     "3 jours ouvrés après avoir su que l'incident touche des données personnelles (résolution ANPD 15/2024, art. 6)",
     "3 jours ouvrés (résolution ANPD 15/2024, art. 9)", 12,
     "Accès : immédiat en format simplifié, ou 15 jours pour une déclaration complète (art. 19). Âge de 12 ans à confirmer (ECA)."),
    ('QC_LAW25', "Loi sur la protection des renseignements personnels dans le secteur privé (Loi 25)", 'Québec', None, 'CA_QC_CAI', None,
     "Si risque de préjudice sérieux, à la CAI (délai à confirmer) ; registre des incidents obligatoire", "Même condition", 14,
     "Accès et rectification : 30 jours, le silence vaut refus. Analyse d'impact avant toute communication hors du Québec."),
    ('PIPEDA', 'Personal Information Protection and Electronic Documents Act', 'Canada (fédéral)', None, 'CA_OPC', None,
     "Dès que possible si risque réel de préjudice grave (s. 10.1)", "Même condition", None,
     "Accès : 30 jours, prolongeables de 30 (s. 8). Pas de droit à l'effacement ni à la portabilité en vigueur."),
    ('PIPL', 'Personal Information Protection Law', 'Chine', '2021-11-01', 'CN_CAC', None,
     'Immédiatement (art. 57)', 'Immédiatement (art. 57)', 14,
     "Réponse « en temps utile », sans délai chiffré (art. 45-46). Transfert : évaluation de sécurité, certification ou contrat type de la CAC (art. 38)."),
    ('DPDP', 'Digital Personal Data Protection Act 2023 et règles 2025', 'Inde', None, 'IN_DPB', 72,
     'Sans délai, rapport détaillé au Board sous 72 h (règle 7)', 'Sans délai (règle 7)', 18,
     "Réclamations traitées en 90 jours au plus (règle 14(3)). L'essentiel des règles s'applique vers mai 2027."),
    ('APPI', 'Act on the Protection of Personal Information', 'Japon', None, 'JP_PPC', None,
     'Rapport rapide, rapport final sous 30 jours (60 en cas de malveillance) (règles art. 8)', 'Oui (art. 26(2))', None,
     "Communication « sans délai » (art. 33(2))."),
    ('PIPA', 'Personal Information Protection Act', 'Corée du Sud', None, 'KR_PIPC', 72,
     "72 h si 1 000 personnes ou plus, données sensibles ou piratage (décret art. 40)", '72 h (décret art. 39)', 14,
     "Accès : 10 jours (décret art. 41(4)). Source : reproduction privée du décret (Prighter)."),
    ('AU_PRIVACY', 'Privacy Act 1988 (Notifiable Data Breaches)', 'Australie', None, 'AU_OAIC', None,
     "Évaluation sous 30 jours (s. 26WH), puis dès que possible si risque de préjudice grave", 'Même condition', None,
     "Accès : délai raisonnable, 30 jours en pratique selon l'OAIC. Capacité présumée à partir de 15 ans."),
    ('SG_PDPA', 'Personal Data Protection Act 2012', 'Singapour', None, 'SG_PDPC', 72,
     "Dès que possible, au plus tard 3 jours après avoir jugé la violation notifiable (s. 26D)", "Après l'autorité (s. 26D)", 13,
     "Accès : 30 jours, sinon informer par écrit du délai (règlement 2021, reg. 5). Âge : lignes directrices PDPC 2024."),
]

# regulation, right, deadline, unit, clock start, pausable, extension, extension unit, article
_GDPR_ART = 'Art.12(3)'
RIGHTS = (
    [('GDPR', r, 1, 'MONTHS', 'RECEIPT', False, 2, 'MONTHS', _GDPR_ART)
     for r in ('ACCESS', 'RECTIFICATION', 'ERASURE', 'RESTRICTION', 'PORTABILITY', 'OBJECTION', 'AUTOMATED_DECISION')]
    + [('GDPR', 'CONSENT_WITHDRAWAL', None, 'UNSPECIFIED', None, False, None, None, 'Art.7(3)')]
    + [('UK_GDPR', r, 1, 'MONTHS', 'LATEST_OF_RECEIPT_IDENTITY_FEE', r == 'ACCESS', 2, 'MONTHS', 'Art.12A(1)')
       for r in ('ACCESS', 'RECTIFICATION', 'ERASURE', 'RESTRICTION', 'PORTABILITY', 'OBJECTION', 'AUTOMATED_DECISION')]
    + [('UK_GDPR', 'CONSENT_WITHDRAWAL', None, 'UNSPECIFIED', None, False, None, None, 'Art.7(3)')]
    + [('CH_FADP', 'ACCESS', 30, 'DAYS', 'RECEIPT', False, None, None, 'Art.25(7)')]
    + [('CH_FADP', r, None, 'UNSPECIFIED', None, False, None, None, a)
       for r, a in (('PORTABILITY', 'Art.28'), ('RECTIFICATION', 'Art.32'), ('ERASURE', 'Art.32'), ('OBJECTION', 'Art.32'),
                    ('AUTOMATED_DECISION', 'Art.21'))]
    + [('CCPA', r, 45, 'DAYS', 'RECEIPT', False, 45, 'DAYS', None) for r in ('ACCESS', 'ERASURE', 'RECTIFICATION')]
    + [('CCPA', r, 15, 'BUSINESS_DAYS', 'RECEIPT', False, None, None, None) for r in ('OPT_OUT_SALE', 'LIMIT_SENSITIVE')]
    + [('CCPA', 'AUTOMATED_DECISION', 45, 'DAYS', 'RECEIPT', False, 45, 'DAYS', None)]
    + [('LGPD', 'ACCESS', 15, 'DAYS', 'RECEIPT', False, None, None, None)]
    + [('LGPD', r, None, 'UNSPECIFIED', None, False, None, None, None)
       for r in ('RECTIFICATION', 'ERASURE', 'PORTABILITY', 'OBJECTION', 'CONSENT_WITHDRAWAL', 'AUTOMATED_DECISION')]
    + [('QC_LAW25', r, 30, 'DAYS', 'RECEIPT', False, None, None, None) for r in ('ACCESS', 'RECTIFICATION', 'PORTABILITY')]
    + [('QC_LAW25', r, None, 'UNSPECIFIED', None, False, None, None, None) for r in ('OBJECTION', 'AUTOMATED_DECISION')]
    + [('PIPEDA', 'ACCESS', 30, 'DAYS', 'RECEIPT', False, 30, 'DAYS', None)]
    + [('PIPEDA', r, None, 'UNSPECIFIED', None, False, None, None, None) for r in ('RECTIFICATION', 'CONSENT_WITHDRAWAL')]
    + [('PIPL', r, None, 'UNSPECIFIED', None, False, None, None, None)
       for r in ('ACCESS', 'PORTABILITY', 'RECTIFICATION', 'ERASURE', 'RESTRICTION', 'AUTOMATED_DECISION', 'CONSENT_WITHDRAWAL')]
    + [('DPDP', r, 90, 'DAYS', 'RECEIPT', False, None, None, None)
       for r in ('ACCESS', 'RECTIFICATION', 'ERASURE', 'CONSENT_WITHDRAWAL')]
    + [('APPI', r, None, 'UNSPECIFIED', None, False, None, None, None) for r in ('ACCESS', 'RECTIFICATION', 'ERASURE')]
    + [('PIPA', 'ACCESS', 10, 'DAYS', 'RECEIPT', False, None, None, None)]
    + [('PIPA', r, None, 'UNSPECIFIED', None, False, None, None, None)
       for r in ('PORTABILITY', 'RECTIFICATION', 'ERASURE', 'RESTRICTION', 'AUTOMATED_DECISION', 'CONSENT_WITHDRAWAL')]
    + [('AU_PRIVACY', 'ACCESS', 30, 'DAYS', 'RECEIPT', False, None, None, None),
       ('AU_PRIVACY', 'RECTIFICATION', None, 'UNSPECIFIED', None, False, None, None, None)]
    + [('SG_PDPA', 'ACCESS', 30, 'DAYS', 'RECEIPT', False, None, None, None)]
    + [('SG_PDPA', r, None, 'UNSPECIFIED', None, False, None, None, None) for r in ('RECTIFICATION', 'CONSENT_WITHDRAWAL')]
)

_SIX = [('CONSENT', 'Consentement', '(a)'), ('CONTRACT', 'Exécution d\'un contrat', '(b)'),
        ('LEGAL_OBLIGATION', 'Obligation légale', '(c)'), ('VITAL_INTERESTS', 'Intérêts vitaux', '(d)'),
        ('PUBLIC_TASK', "Mission d'intérêt public", '(e)'), ('LEGITIMATE_INTERESTS', 'Intérêts légitimes', '(f)')]
LEGAL_BASES = ([('GDPR', c, l, 'Art.6(1)' + p) for c, l, p in _SIX] + [('UK_GDPR', c, l, 'Art.6(1)' + p) for c, l, p in _SIX]
               + [('LGPD', c, l, None) for c, l in (
                   ('CONSENT', 'Consentement'), ('LEGAL_OBLIGATION', 'Obligation légale'), ('PUBLIC_POLICY', 'Politiques publiques'),
                   ('RESEARCH', 'Études par un organisme de recherche'), ('CONTRACT', "Exécution d'un contrat"),
                   ('LEGAL_PROCEEDINGS', "Exercice de droits en justice"), ('LIFE_PROTECTION', 'Protection de la vie'),
                   ('HEALTH_PROTECTION', 'Protection de la santé'), ('LEGITIMATE_INTERESTS', 'Intérêts légitimes'),
                   ('CREDIT_PROTECTION', 'Protection du crédit'))])

SAFEGUARDS = [
    ('GDPR', 'ADEQUACY', "Décision d'adéquation", 'Art.45(1)'),
    ('GDPR', 'PUBLIC_INSTRUMENT', 'Instrument juridiquement contraignant entre autorités publiques', 'Art.46(2)(a)'),
    ('GDPR', 'BCR', "Règles d'entreprise contraignantes", 'Art.46(2)(b)'),
    ('GDPR', 'SCC', 'Clauses types de la Commission', 'Art.46(2)(c)'),
    ('GDPR', 'SA_SCC', "Clauses types d'une autorité de contrôle", 'Art.46(2)(d)'),
    ('GDPR', 'CODE_OF_CONDUCT', 'Code de conduite approuvé', 'Art.46(2)(e)'),
    ('GDPR', 'CERTIFICATION', 'Mécanisme de certification approuvé', 'Art.46(2)(f)'),
    ('GDPR', 'AUTHORISED_CLAUSES', 'Clauses contractuelles autorisées', 'Art.46(3)(a)'),
    ('GDPR', 'DEROGATION', 'Dérogation pour une situation particulière', 'Art.49(1)'),
    ('UK_GDPR', 'DATA_PROTECTION_TEST', 'Règlement de transfert (test de protection)', 'Art.45A(1)'),
    ('UK_GDPR', 'IDTA', 'International Data Transfer Agreement ou Addendum aux clauses UE', 'Art.46(1)'),
    ('UK_GDPR', 'BCR', "Règles d'entreprise contraignantes", 'Art.47(1)'),
    ('UK_GDPR', 'DEROGATION', 'Dérogation pour une situation particulière', 'Art.49(1)'),
    ('CH_FADP', 'ADEQUACY', 'Constat du Conseil fédéral', 'Art.16(1)'),
    ('CH_FADP', 'GUARANTEES', 'Traité, clauses de protection, garanties spécifiques, clauses types ou règles contraignantes', 'Art.16(2)'),
    ('CH_FADP', 'DEROGATION', 'Dérogation', 'Art.17(1)'),
]

DATA_CATEGORIES = [   # code, label, sensitive, criminal
    ('IDENTITY', 'Identité (nom, prénom, date de naissance)', False, False), ('CONTACT', 'Coordonnées', False, False),
    ('ID_DOCUMENT', "Pièce d'identité et identifiant national", False, False), ('FINANCIAL', 'Données bancaires et financières', False, False),
    ('LOCATION', 'Localisation', False, False), ('ONLINE_ID', 'Identifiants en ligne', False, False),
    ('PROFESSIONAL', 'Vie professionnelle', False, False), ('FAMILY', 'Situation familiale', False, False),
    ('BEHAVIOUR', 'Habitudes et préférences', False, False), ('IMAGE', 'Image et voix', False, False),
    ('KYC', 'Dossier KYC (vigilance, criblage, personne exposée)', False, False),
    ('RACIAL_ETHNIC', 'Origine raciale ou ethnique', True, False), ('POLITICAL', 'Opinions politiques', True, False),
    ('RELIGIOUS', 'Convictions religieuses ou philosophiques', True, False), ('TRADE_UNION', 'Appartenance syndicale', True, False),
    ('GENETIC', 'Données génétiques', True, False), ('BIOMETRIC', "Données biométriques d'identification", True, False),
    ('HEALTH', 'Santé', True, False), ('SEX_LIFE', 'Vie sexuelle ou orientation sexuelle', True, False),
    ('CRIMINAL', 'Condamnations et infractions pénales', False, True),
]
SUBJECT_CATEGORIES = [('CUSTOMER', 'Client', False), ('PROSPECT', 'Prospect', False), ('MINOR', 'Mineur', True),
                      ('EMPLOYEE', 'Salarié', False), ('SUPPLIER_CONTACT', "Contact d'un fournisseur", False)]

# where each regulation applies to residents, and the EU adequacy decisions (no other regulation's transfer list is loaded yet)
RESIDENCE = ([(c, 'GDPR') for c, _ in EEA] + [('GB', 'UK_GDPR'), ('CH', 'CH_FADP'), ('US-CA', 'CCPA'), ('BR', 'LGPD'),
             ('CA-QC', 'QC_LAW25'), ('CA', 'PIPEDA'), ('CN', 'PIPL'), ('IN', 'DPDP'), ('JP', 'APPI'), ('KR', 'PIPA'),
             ('AU', 'AU_PRIVACY'), ('SG', 'SG_PDPA')])
GDPR_ADEQUACY = [('AD', None), ('AR', None), ('BR', 'Décision du 2026-01-26'), ('CA', 'Organisations commerciales (PIPEDA)'),
                 ('FO', None), ('GG', None), ('IL', None), ('IM', None), ('JP', None), ('JE', None), ('NZ', None), ('KR', None),
                 ('CH', None), ('GB', 'Modifiée en décembre 2025'), ('US', 'Organisations inscrites au Data Privacy Framework'),
                 ('UY', None)]

# data catalog tags (ebx-data-catalog, table Tag, family PERSONAL_DATA / PAYMENT) behind each category: the domain analysis
# proposes a field with the category whose tags it carries. CHILD_DATA and PERSONAL_DATA name no category on their own.
CATEGORY_TAGS = {
    'IDENTITY': ['PERSON_NAME', 'DATE_OF_BIRTH', 'GENDER', 'NATIONALITY', 'PERSON_IDENTIFIER'],
    'CONTACT': ['EMAIL', 'PHONE', 'POSTAL_ADDRESS'],
    'ID_DOCUMENT': ['NATIONAL_ID', 'PASSPORT_NUMBER', 'DRIVING_LICENCE', 'NIR', 'PERSONAL_TAX_ID'],
    'FINANCIAL': ['IBAN', 'BANK_ACCOUNT', 'CARD_NUMBER', 'CARD_EXPIRY', 'CARD_SECURITY_CODE', 'SALARY'],
    'LOCATION': ['GEOLOCATION'], 'ONLINE_ID': ['IP_ADDRESS', 'ONLINE_IDENTIFIER'],
    'RACIAL_ETHNIC': ['ETHNIC_ORIGIN'], 'POLITICAL': ['POLITICAL_OPINION'], 'RELIGIOUS': ['RELIGIOUS_BELIEF'],
    'TRADE_UNION': ['TRADE_UNION'], 'GENETIC': ['GENETIC'], 'BIOMETRIC': ['BIOMETRIC'], 'HEALTH': ['HEALTH'],
    'SEX_LIFE': ['SEX_LIFE_ORIENTATION'], 'CRIMINAL': ['CRIMINAL_RECORD'],
}
