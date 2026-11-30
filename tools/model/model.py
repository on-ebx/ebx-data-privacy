#!/usr/bin/env python3
"""PrivacyGovernance data model, as data: tables in nine blocks (see the design doc).

`python3 model.py` prints the `apply_data_model_patch` operations (JSON array) for a fresh model.
Field spec: (name, type, options). Types: pk_auto, pk_str(n), str(n), text, int, bool, date, dt, uri,
fk(T), fkm(T) (multi-valued foreign key), enum(n, values), assoc(T, fk_field). Options: mandatory, multi.
Labels are (en, fr). Every string has a maxLength; no table is historized (principle 1 of the design).
"""
import json, sys

def pk_auto(): return ('pk_auto',)
def pk_str(n): return ('pk_str', n)
def s(n): return ('str', n)
def fk(t, n=40): return ('fk', t, n)
def fkm(t, n=40): return ('fkm', t, n)
def enum(n, *values): return ('enum', n, values)
def assoc(t, fk_field): return ('assoc', t, fk_field)
TEXT, INT, BOOL, DATE, DT, URI = ('text',), ('int',), ('bool',), ('date',), ('dt',), ('uri',)

RIGHTS = ('ACCESS', 'RECTIFICATION', 'ERASURE', 'RESTRICTION', 'PORTABILITY', 'OBJECTION', 'CONSENT_WITHDRAWAL',
          'OPT_OUT_SALE', 'LIMIT_SENSITIVE', 'AUTOMATED_DECISION')
UNITS = ('DAYS', 'BUSINESS_DAYS', 'MONTHS', 'UNSPECIFIED')
# what a field tells about who the person is, for the automatic identification of an incoming request
IDENTIFIER_ROLES = ('LAST_NAME', 'FIRST_NAME', 'FULL_NAME', 'EMAIL', 'PHONE', 'BIRTH_DATE', 'CUSTOMER_ID', 'COUNTRY')

# (table, block, (label en, label fr), [fields]) ; field = (name, type, (en, fr), mandatory?)
TABLES = [
    ('Regulation', 'Reference', ('Regulations', 'Réglementations'), [
        ('code', pk_str(30), ('Code', 'Code')),
        ('name', s(200), ('Name', 'Nom'), True),
        ('zone', s(100), ('Zone', 'Zone')),
        ('inForceSince', DATE, ('In force since', 'En vigueur depuis')),
        ('authority', fk('SupervisoryAuthority'), ('Main authority', 'Autorité principale')),
        ('breachDeadlineHours', INT, ('Breach notice to the authority (hours)', "Notification d'une violation à l'autorité (heures)")),
        ('breachAuthorityRule', s(500), ('Breach notice rule (authority)', "Règle de notification (autorité)")),
        ('breachSubjectsRule', s(500), ('Breach notice rule (persons)', 'Règle de notification (personnes)')),
        ('breachAuthority', fk('SupervisoryAuthority'), ('Authority notified of a breach', "Autorité notifiée d'une violation")),
        ('breachDeadlineBusinessDays', INT, ('Breach notice to the authority (business days)', "Notification d'une violation à l'autorité (jours ouvrés)")),
        ('breachAuthorityThreshold', INT, ('Authority notified from (persons)', "Autorité notifiée à partir de (personnes)")),
        ('breachAuthorityRisk', enum(20, 'ALWAYS', 'RISK', 'HIGH_RISK'), ('Authority notified when the risk is', "Autorité notifiée quand le risque est")),
        ('breachSubjectsRisk', enum(20, 'ALWAYS', 'RISK', 'HIGH_RISK', 'NEVER'), ('Persons informed when the risk is', 'Personnes informées quand le risque est')),
        ('breachSubjectsDays', INT, ('Persons informed within (days)', 'Personnes informées sous (jours)')),
        ('parentalConsentAge', INT, ('Parental consent below (age)', 'Consentement parental en dessous de (âge)')),
        ('consentModel', enum(10, 'OPT_IN', 'OPT_OUT'), ('Marketing consent model', 'Régime du consentement marketing')),
        ('restrictsTransfers', BOOL, ('Restricts transfers abroad', "Encadre les transferts à l'étranger")),
        ('notes', TEXT, ('Notes', 'Notes')),
        ('rights', assoc('RegulationRight', 'regulation'), ('Rights', 'Droits')),
        ('articles', assoc('RegulationArticle', 'regulation'), ('Articles', 'Articles')),
    ]),
    ('RegulationRight', 'Reference', ('Rights by regulation', 'Droits par réglementation'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('regulation', fk('Regulation', 30), ('Regulation', 'Réglementation'), True),
        ('rightType', enum(30, *RIGHTS), ('Right', 'Droit'), True),
        ('deadlineValue', INT, ('Deadline', 'Délai')),
        ('deadlineUnit', enum(20, *UNITS), ('Deadline unit', 'Unité du délai')),
        ('clockStart', enum(30, 'RECEIPT', 'IDENTITY_VERIFIED', 'LATEST_OF_RECEIPT_IDENTITY_FEE'), ('Clock starts at', 'Le délai court depuis')),
        ('clockCanBePaused', BOOL, ('Clock can be paused', 'Délai suspendable')),
        ('extensionValue', INT, ('Extension', 'Prolongation')),
        ('extensionUnit', enum(20, *UNITS), ('Extension unit', 'Unité de la prolongation')),
        ('article', fk('RegulationArticle', 20), ('Article', 'Article')),
    ]),
    ('RegulationArticle', 'Reference', ('Articles', 'Articles'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('regulation', fk('Regulation', 30), ('Regulation', 'Réglementation'), True),
        ('code', s(50), ('Code', 'Code'), True),
        ('label', s(300), ('Title', 'Titre')),
        ('text', TEXT, ('Text', 'Texte')),
        ('parent', fk('RegulationArticle', 20), ('Parent', 'Parent')),
        ('sortOrder', INT, ('Order', 'Ordre')),
        ('sourceUrl', URI, ('Source', 'Source')),
    ]),
    ('LegalBasis', 'Reference', ('Legal bases', 'Bases légales'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('regulation', fk('Regulation', 30), ('Regulation', 'Réglementation'), True),
        ('code', s(40), ('Code', 'Code'), True),
        ('label', s(200), ('Label', 'Libellé')),
        ('article', fk('RegulationArticle', 20), ('Article', 'Article')),
    ]),
    ('PersonalDataCategory', 'Reference', ('Personal data categories', 'Catégories de données personnelles'), [
        ('code', pk_str(40), ('Code', 'Code')),
        ('label', s(200), ('Label', 'Libellé'), True),
        ('sensitive', BOOL, ('Sensitive (special category)', 'Sensible (catégorie particulière)')),
        ('criminal', BOOL, ('Criminal offences', 'Infractions pénales')),
        ('description', TEXT, ('Description', 'Description')),
        ('catalogTags', ('strm', 40), ('Data catalog tags', 'Étiquettes du catalogue')),
    ]),
    ('DataSubjectCategory', 'Reference', ('Data subject categories', 'Catégories de personnes'), [
        ('code', pk_str(40), ('Code', 'Code')),
        ('label', s(200), ('Label', 'Libellé'), True),
        ('minor', BOOL, ('Minors', 'Mineurs')),
    ]),
    ('Country', 'Reference', ('Countries and regions', 'Pays et régions'), [
        ('code', pk_str(6), ('ISO code', 'Code ISO')),
        ('name', s(200), ('Name', 'Nom'), True),
        ('parent', fk('Country', 6), ('Country (for a region)', "Pays (pour une région)")),
        ('eea', BOOL, ('EEA member', "Membre de l'EEE")),
        ('regulations', assoc('CountryRegulation', 'country'), ('Regulations', 'Réglementations')),
    ]),
    ('CountryRegulation', 'Reference', ('Regulations by country', 'Réglementations par pays'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('country', fk('Country', 6), ('Country or region', 'Pays ou région'), True),
        ('regulation', fk('Regulation', 30), ('Regulation', 'Réglementation'), True),
        ('appliesOnResidence', BOOL, ('Applies to residents', "S'applique aux résidents")),
        ('adequacy', BOOL, ('Transfers allowed without safeguard', 'Transferts permis sans garantie')),
        ('transferNote', s(500), ('Transfer note', 'Note sur les transferts')),
    ]),
    ('SupervisoryAuthority', 'Reference', ('Supervisory authorities', 'Autorités de contrôle'), [
        ('code', pk_str(40), ('Code', 'Code')),
        ('name', s(200), ('Name', 'Nom'), True),
        ('country', fk('Country', 6), ('Country', 'Pays')),
        ('website', URI, ('Website', 'Site')),
        ('notificationUrl', URI, ('Breach notification page', 'Page de notification des violations')),
    ]),
    ('TransferSafeguard', 'Reference', ('Transfer safeguards', 'Garanties de transfert'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('regulation', fk('Regulation', 30), ('Regulation', 'Réglementation'), True),
        ('code', s(40), ('Code', 'Code'), True),
        ('label', s(200), ('Label', 'Libellé')),
        ('article', fk('RegulationArticle', 20), ('Article', 'Article')),
    ]),
    ('RegisteredDomain', 'Registration', ('Registered domains', 'Domaines enregistrés'), [
        ('code', pk_str(40), ('Code', 'Code')),
        ('label', s(200), ('Label', 'Libellé'), True),
        ('dataspace', s(100), ('Dataspace', 'Espace de données'), True),
        ('dataset', s(100), ('Dataset', 'Jeu de données'), True),
        ('dataModel', s(300), ('Data model (URN)', 'Modèle de données (URN)'), True),
        ('subjectTable', s(200), ('Table of the person', 'Table de la personne'), True),
        ('residenceCountryPath', s(300), ('Residence country field', 'Champ du pays de résidence')),
        ('relationEndPath', s(300), ('End of relation field', 'Champ de fin de relation')),
        ('lastContactPath', s(300), ('Last contact field', 'Champ du dernier contact')),
        ('defaultCategory', fk('DataSubjectCategory'), ('Default person category', 'Catégorie de personne par défaut')),
        ('active', BOOL, ('Active', 'Actif')),
        ('tables', assoc('RegisteredTable', 'domain'), ('Tables', 'Tables')),
    ]),
    ('RegisteredTable', 'Registration', ('Registered tables', 'Tables enregistrées'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('domain', fk('RegisteredDomain'), ('Domain', 'Domaine'), True),
        ('tablePath', s(300), ('Table', 'Table'), True),
        ('pathToSubject', s(300), ('Path to the person', "Chemin jusqu'à la personne")),
        ('historized', BOOL, ('Historized', 'Historisée')),
        ('onErasure', enum(20, 'ANONYMIZE', 'DELETE'), ('On erasure', "À l'effacement")),
        ('fields', assoc('PersonalDataField', 'registeredTable'), ('Personal data fields', 'Champs personnels')),
    ]),
    ('ExternalSystem', 'Registration', ('External systems', 'Systèmes externes'), [
        ('code', pk_str(100), ('Code', 'Code')),
        ('label', s(200), ('Label', 'Libellé'), True),
        ('description', TEXT, ('Description', 'Description')),
        ('channel', enum(20, 'KAFKA', 'REST', 'MANUAL'), ('How it receives the orders', 'Comment il reçoit les ordres'), True),
        ('orderFlow', s(200), ('Connectors flow of the orders', 'Flux Connectors des ordres')),
        ('owner', s(200), ('Owner', 'Responsable')),
        ('active', BOOL, ('Active', 'Actif')),
    ]),
    ('ProcessingActivity', 'Register', ('Processing activities', 'Activités de traitement'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('name', s(200), ('Name', 'Nom'), True),
        ('description', TEXT, ('Description', 'Description')),
        ('controllerRole', enum(20, 'CONTROLLER', 'JOINT_CONTROLLER', 'PROCESSOR'), ('Our role', 'Notre rôle')),
        ('internalOwner', s(100), ('Internal owner', 'Responsable interne')),
        ('domain', fk('RegisteredDomain'), ('Domain', 'Domaine')),
        ('subjectCategories', fkm('DataSubjectCategory'), ('Data subject categories', 'Catégories de personnes')),
        ('dataCategories', fkm('PersonalDataCategory'), ('Personal data categories', 'Catégories de données')),
        ('securityMeasures', TEXT, ('Security measures', 'Mesures de sécurité')),
        ('highRisk', BOOL, ('High risk', 'Risque élevé')),
        ('dpiaRequired', BOOL, ('Impact assessment required', "Analyse d'impact requise")),
        ('dpiaDone', BOOL, ('Impact assessment done', "Analyse d'impact faite")),
        ('dpiaDate', DATE, ('Impact assessment date', "Date de l'analyse d'impact")),
        ('status', enum(20, 'DRAFT', 'ACTIVE', 'RETIRED'), ('Status', 'Statut')),
        ('purposes', assoc('Purpose', 'activity'), ('Purposes', 'Finalités')),
        ('transfers', assoc('Transfer', 'activity'), ('Recipients and transfers', 'Destinataires et transferts')),
    ]),
    ('Purpose', 'Register', ('Purposes', 'Finalités'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('activity', fk('ProcessingActivity', 20), ('Processing activity', 'Activité de traitement'), True),
        ('label', s(200), ('Label', 'Libellé'), True),
        ('legalBasis', fk('LegalBasis', 20), ('Legal basis', 'Base légale')),
        ('retentionMonths', INT, ('Retention (months)', 'Conservation (mois)')),
        ('retentionStart', enum(30, 'END_OF_RELATION', 'LAST_CONTACT', 'COLLECTION', 'END_OF_CONTRACT'), ('Retention starts at', 'La conservation court depuis')),
        ('consentRequired', BOOL, ('Consent required', 'Consentement requis')),
        ('saleOrSharing', BOOL, ('Sale or sharing (CCPA)', 'Vente ou partage (CCPA)')),
        ('usesSensitiveData', BOOL, ('Uses sensitive data (CCPA)', 'Utilise des données sensibles (CCPA)')),
    ]),
    ('Transfer', 'Register', ('Recipients and transfers', 'Destinataires et transferts'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('activity', fk('ProcessingActivity', 20), ('Processing activity', 'Activité de traitement'), True),
        ('recipient', s(200), ('Recipient', 'Destinataire'), True),
        ('country', fk('Country', 6), ('Country', 'Pays')),
        ('safeguard', fk('TransferSafeguard', 20), ('Safeguard', 'Garantie')),
        ('note', s(500), ('Note', 'Note')),
        ('bases', assoc('TransferBasis', 'transfer'), ('Safeguard per regulation', 'Garantie par réglementation')),
    ]),
    ('TransferBasis', 'Register', ('Safeguards per regulation', 'Garanties par réglementation'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('transfer', fk('Transfer', 20), ('Transfer', 'Transfert'), True),
        ('regulation', fk('Regulation', 30), ('Regulation', 'Réglementation'), True),
        ('safeguard', fk('TransferSafeguard', 20), ('Safeguard', 'Garantie')),
        ('note', s(500), ('Note', 'Note')),
    ]),
    ('PersonalDataField', 'Inventory', ('Personal data fields', 'Champs personnels'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('registeredTable', fk('RegisteredTable', 20), ('Table', 'Table'), True),
        ('fieldPath', s(300), ('Field', 'Champ'), True),
        ('category', fk('PersonalDataCategory'), ('Category', 'Catégorie')),
        ('purposes', fkm('Purpose', 20), ('Purposes', 'Finalités')),
        ('anonymizationRule', enum(20, 'EMPTY', 'MASK', 'YEAR_ONLY', 'FIXED', 'UNIQUE_TOKEN', 'KEEP'), ('Anonymization rule', "Règle d'anonymisation")),
        ('fixedValue', s(200), ('Fixed value', 'Valeur fixe')),
        ('catalogColumn', s(300), ('Catalog column', 'Colonne du catalogue')),
        ('identifierRole', enum(20, *IDENTIFIER_ROLES), ('Used to identify a person as', "Sert à identifier une personne comme")),
        ('status', enum(20, 'PROPOSED', 'VALIDATED', 'UNCLASSIFIED'), ('Status', 'Statut')),
    ]),
    ('DataSubject', 'Persons', ('Persons', 'Personnes'), [
        ('id', pk_str(36), ('Id', 'Id')),
        ('domain', fk('RegisteredDomain'), ('Domain', 'Domaine'), True),
        ('goldenKey', s(200), ('Golden record key', 'Clé du golden record'), True),
        ('category', fk('DataSubjectCategory'), ('Category', 'Catégorie')),
        ('residenceCountry', fk('Country', 6), ('Country of residence', 'Pays de résidence')),
        ('applicableRegulations', fkm('Regulation', 30), ('Applicable regulations', 'Réglementations applicables')),
        ('status', enum(30, 'ACTIVE', 'RESTRICTED', 'PARTIALLY_ANONYMIZED', 'ANONYMIZED', 'ERASED'), ('Status', 'Statut')),
        ('relationEnd', DATE, ('End of relation', 'Fin de relation')),
        ('lastContact', DATE, ('Last contact', 'Dernier contact')),
        ('language', s(5), ('Language', 'Langue')),
        ('references', assoc('SystemReference', 'subject'), ('In the systems', 'Dans les systèmes')),
        ('consents', assoc('Consent', 'subject'), ('Consents', 'Consentements')),
        ('requests', assoc('DataSubjectRequest', 'subject'), ('Requests', 'Demandes')),
        ('holds', assoc('LegalHold', 'subject'), ('Legal holds', 'Gels légaux')),
        ('presences', assoc('SubjectPresence', 'subject'), ('Present in the domains', 'Présente dans les domaines')),
    ]),
    ('SubjectPresence', 'Persons', ('Presence in the domains', 'Présence dans les domaines'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('subject', fk('DataSubject', 36), ('Person', 'Personne'), True),
        ('domain', fk('RegisteredDomain'), ('Domain', 'Domaine'), True),
        ('recordKey', s(200), ('Key in the domain', 'Clé dans le domaine'), True),
        ('confidence', enum(20, 'CERTAIN', 'CONFIRMED'), ('Linked as', 'Rattachée comme')),
        ('evidence', s(500), ('Matched on', 'Rapprochée sur')),
        ('linkedAt', DT, ('Linked at', 'Rattachée le')),
    ]),
    ('SystemReference', 'Persons', ('References in the systems', 'Références dans les systèmes'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('subject', fk('DataSubject', 36), ('Person', 'Personne'), True),
        ('system', s(100), ('System', 'Système'), True),
        ('objectName', s(200), ('Object', 'Objet')),
        ('externalKey', s(200), ('Key in the system', 'Clé dans le système'), True),
        ('status', enum(20, 'AVAILABLE', 'RESTRICTED', 'ANONYMIZED', 'DELETED', 'UNREACHABLE'), ('Status', 'Statut')),
        ('lastSeen', DT, ('Last seen', 'Vu le')),
    ]),
    ('ConsentText', 'Consents', ('Consent texts', 'Textes de consentement'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('purpose', fk('Purpose', 20), ('Purpose', 'Finalité'), True),
        ('version', s(20), ('Version', 'Version'), True),
        ('locale', s(10), ('Language', 'Langue')),
        ('text', TEXT, ('Text', 'Texte')),
        ('validFrom', DATE, ('Valid from', 'Valable du')),
    ]),
    ('Consent', 'Consents', ('Consents', 'Consentements'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('subject', fk('DataSubject', 36), ('Person', 'Personne'), True),
        ('purpose', fk('Purpose', 20), ('Purpose', 'Finalité'), True),
        ('consentText', fk('ConsentText', 20), ('Text accepted', 'Texte accepté')),
        ('domain', fk('RegisteredDomain'), ('Domain that recorded it', "Domaine qui l'a enregistré")),
        ('recordKey', s(200), ('Key in that domain', 'Clé dans ce domaine')),
        ('status', enum(20, 'GRANTED', 'REFUSED', 'WITHDRAWN', 'SUPERSEDED'), ('Status', 'Statut'), True),
        ('givenAt', DT, ('Given at', 'Donné le')),
        ('channel', s(50), ('Channel', 'Canal')),
        ('proofReference', s(300), ('Proof', 'Preuve')),
        ('withdrawnAt', DT, ('Withdrawn at', 'Retiré le')),
        ('parentalConsent', BOOL, ('Given by a parent', 'Donné par un parent')),
        ('parentReference', s(200), ('Parent', 'Parent')),
    ]),
    ('DataSubjectRequest', 'Requests', ('Requests', 'Demandes'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('requestType', enum(30, *RIGHTS), ('Type', 'Type'), True),
        ('subject', fk('DataSubject', 36), ('Person', 'Personne')),
        ('regulations', fkm('Regulation', 30), ('Applicable regulations', 'Réglementations applicables')),
        ('receivedAt', DT, ('Received at', 'Reçue le'), True),
        ('channel', s(50), ('Channel', 'Canal')),
        ('identityVerifiedAt', DT, ('Identity verified at', 'Identité vérifiée le')),
        ('identityVerifiedHow', s(300), ('Identity verified how', 'Identité vérifiée comment')),
        ('dueDate', DATE, ('Due date', 'Échéance')),
        ('extended', BOOL, ('Extended', 'Prolongée')),
        ('extensionReason', s(500), ('Reason for the extension', 'Motif de la prolongation')),
        ('extendedDueDate', DATE, ('Extended due date', 'Échéance prolongée')),
        ('status', enum(20, 'RECEIVED', 'IDENTITY_PENDING', 'IN_PROGRESS', 'EXTENDED', 'ANSWERED', 'CLOSED', 'REJECTED'), ('Status', 'Statut')),
        ('decision', enum(20, 'FULL', 'PARTIAL', 'REFUSED'), ('Decision', 'Décision')),
        ('refusalArticle', fk('RegulationArticle', 20), ('Article of the refusal', 'Article du refus')),
        ('internalNotes', TEXT, ('Internal notes', 'Notes internes')),
        ('responseToSubject', TEXT, ('Answer to the person', 'Réponse à la personne')),
        ('respondedAt', DT, ('Answered at', 'Répondu le')),
        ('responseChannel', s(300), ('Answer channel', 'Canal de réponse')),
        ('executions', assoc('RequestExecution', 'request'), ('Execution by system', 'Exécution par système')),
        ('requesterLastName', s(80), ('Last name given', 'Nom donné')),
        ('requesterFirstName', s(80), ('First name given', 'Prénom donné')),
        ('requesterEmail', s(200), ('E-mail given', 'E-mail donné')),
        ('requesterPhone', s(50), ('Phone given', 'Téléphone donné')),
        ('requesterBirthDate', DATE, ('Birth date given', 'Date de naissance donnée')),
        ('requesterCustomerId', s(100), ('Customer number given', 'Numéro client donné')),
        ('requesterCountry', fk('Country', 6), ('Country given', 'Pays donné')),
        ('language', s(5), ('Language of the answer', 'Langue de la réponse')),
        ('submittedBy', s(100), ('Submitted by', 'Déposée par')),
        ('identificationStatus', enum(20, 'PENDING', 'AUTO', 'CONFIRMED', 'NOT_FOUND', 'AMBIGUOUS'), ('Identification', 'Identification')),
        ('identificationNote', s(1000), ('Identification note', "Note d'identification")),
        ('candidates', assoc('MatchCandidate', 'request'), ('Candidates found', 'Candidats trouvés')),
        ('identityChecks', assoc('IdentityCheck', 'request'), ('Identity checks', "Contrôles d'identité")),
    ]),
    ('IdentityCheck', 'Requests', ('Identity checks', "Contrôles d'identité"), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('request', fk('DataSubjectRequest', 20), ('Request', 'Demande'), True),
        ('method', enum(20, 'EMAIL_CODE'), ('Method', 'Méthode')),
        ('status', enum(20, 'TO_SEND', 'SENT', 'VERIFIED', 'EXPIRED', 'LOCKED', 'FAILED'), ('Status', 'Statut')),
        ('sentToMasked', s(200), ('Sent to', 'Envoyé à')),
        ('domain', s(40), ('Domain of the address', "Domaine de l'adresse")),
        ('recipient', s(200), ('Recipient (until sent)', "Destinataire (jusqu'à l'envoi)")),
        ('code', s(10), ('Code (until sent)', "Code (jusqu'à l'envoi)")),
        ('codeHash', s(100), ('Code hash', 'Empreinte du code')),
        ('salt', s(40), ('Salt', 'Sel')),
        ('language', s(5), ('Language', 'Langue')),
        ('createdAt', DT, ('Created at', 'Créé le')),
        ('sentAt', DT, ('Sent at', 'Envoyé le')),
        ('expiresAt', DT, ('Expires at', 'Expire le')),
        ('attempts', INT, ('Failed attempts', 'Essais manqués')),
        ('verifiedAt', DT, ('Verified at', 'Vérifié le')),
        ('message', s(500), ('Message', 'Message')),
    ]),
    ('MatchCandidate', 'Requests', ('Candidates found', 'Candidats trouvés'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('request', fk('DataSubjectRequest', 20), ('Request', 'Demande'), True),
        ('domain', fk('RegisteredDomain'), ('Domain', 'Domaine'), True),
        ('recordKey', s(200), ('Key in the domain', 'Clé dans le domaine'), True),
        ('recordLabel', s(300), ('Record', 'Enregistrement')),
        ('confidence', enum(20, 'CERTAIN', 'PROBABLE', 'WEAK'), ('Confidence', 'Confiance')),
        ('matched', s(500), ('Matched on', 'Concordent')),
        ('conflicts', s(500), ('Differ on', 'Diffèrent')),
        ('chosen', BOOL, ('Chosen', 'Retenu')),
    ]),
    ('RequestExecution', 'Requests', ('Executions by system', 'Exécutions par système'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('request', fk('DataSubjectRequest', 20), ('Request', 'Demande'), True),
        ('systemReference', fk('SystemReference', 20), ('Reference in the system', 'Référence dans le système')),
        ('action', enum(20, 'EXPORT', 'RECTIFY', 'ANONYMIZE', 'DELETE', 'RESTRICT', 'NONE_LEGAL_HOLD'), ('Action', 'Action')),
        ('status', enum(20, 'TO_SEND', 'SENT', 'IN_PROGRESS', 'DONE', 'BLOCKED_BY_HOLD', 'FAILED'), ('Status', 'Statut')),
        ('executedAt', DT, ('Executed at', 'Exécutée le')),
        ('recordsTouched', INT, ('Records changed', 'Enregistrements modifiés')),
        ('historyRows', INT, ('History rows anonymized', "Lignes d'historique anonymisées")),
        ('message', s(1000), ('Message', 'Message')),
        ('system', s(100), ('System', 'Système')),
        ('objectName', s(200), ('Object in the system', 'Objet dans le système')),
        ('externalKey', s(200), ('Key in the system', 'Clé dans le système')),
        ('attempts', INT, ('Attempts', 'Tentatives')),
        ('sentAt', DT, ('Sent at', 'Envoyé le')),
        ('acknowledgedAt', DT, ('Acknowledged at', 'Accusé reçu le')),
    ]),
    ('LegalHold', 'Holds', ('Legal holds', 'Gels légaux'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('subject', fk('DataSubject', 36), ('Person', 'Personne'), True),
        ('reason', enum(20, 'AML_KYC', 'LITIGATION', 'TAX', 'ACCOUNTING'), ('Reason', 'Motif'), True),
        ('country', fk('Country', 6), ('Country', 'Pays')),
        ('legalReference', s(300), ('Legal reference', 'Référence légale')),
        ('categories', fkm('PersonalDataCategory'), ('Categories kept', 'Catégories conservées')),
        ('startDate', DATE, ('Start', 'Début')),
        ('durationMonths', INT, ('Duration after the end of relation (months)', 'Durée après la fin de relation (mois)')),
        ('endDate', DATE, ('End', 'Fin')),
        ('status', enum(20, 'ACTIVE', 'ENDED', 'RELEASED'), ('Status', 'Statut')),
        ('originDomain', fk('RegisteredDomain'), ('Origin domain', "Domaine d'origine")),
        ('appliesTo', enum(20, 'ALL_DOMAINS', 'ORIGIN_DOMAIN'), ('Applies to', "S'applique à")),
    ]),
    ('DataBreach', 'Breaches', ('Data breaches', 'Violations de données'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('title', s(200), ('Title', 'Intitulé')),
        ('discoveredAt', DT, ('Discovered at', 'Découverte le'), True),
        ('breachType', enum(20, 'CONFIDENTIALITY', 'INTEGRITY', 'AVAILABILITY'), ('Type', 'Type')),
        ('description', TEXT, ('Description', 'Description')),
        ('systems', s(500), ('Systems', 'Systèmes')),
        ('subjectCount', INT, ('Persons affected', 'Personnes touchées')),
        ('categories', fkm('PersonalDataCategory'), ('Data categories', 'Catégories de données')),
        ('countries', fkm('Country', 6), ('Countries of the persons', 'Pays des personnes')),
        ('riskLevel', enum(20, 'NONE', 'RISK', 'HIGH_RISK'), ('Risk', 'Risque')),
        ('measures', TEXT, ('Measures', 'Mesures')),
        ('closedAt', DT, ('Closed at', 'Close le')),
        ('notifications', assoc('BreachNotification', 'breach'), ('Notifications', 'Notifications')),
        ('scope', assoc('BreachScope', 'breach'), ('Persons affected per country', 'Personnes touchées par pays')),
    ]),
    ('BreachScope', 'Breaches', ('Persons affected per country', 'Personnes touchées par pays'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('breach', fk('DataBreach', 20), ('Breach', 'Violation'), True),
        ('country', fk('Country', 6), ('Country', 'Pays'), True),
        ('persons', INT, ('Persons', 'Personnes'), True),
    ]),
    ('BreachNotification', 'Breaches', ('Breach notifications', 'Notifications de violation'), [
        ('id', pk_auto(), ('Id', 'Id')),
        ('breach', fk('DataBreach', 20), ('Breach', 'Violation'), True),
        ('regulation', fk('Regulation', 30), ('Regulation', 'Réglementation'), True),
        ('authority', fk('SupervisoryAuthority'), ('Authority', 'Autorité')),
        ('notificationType', enum(20, 'INITIAL', 'SUPPLEMENTARY', 'FINAL'), ('Notification', 'Notification')),
        ('dueAt', DT, ('Due at', 'Échéance')),
        ('notifiedAt', DT, ('Notified at', 'Notifiée le')),
        ('lateReason', s(500), ('Reason for the delay', 'Motif du retard')),
        ('subjectsInformedAt', DT, ('Persons informed at', 'Personnes informées le')),
        ('status', enum(20, 'TO_NOTIFY', 'NOTIFIED', 'NOTIFIED_LATE', 'OVERDUE', 'NOT_REQUIRED'), ('Status', 'Statut')),
        ('persons', INT, ('Persons concerned', 'Personnes concernées')),
        ('countries', s(200), ('Countries', 'Pays')),
        ('rule', s(500), ('Rule applied', 'Règle appliquée')),
        ('reference', s(200), ("Authority's reference", "Référence de l'autorité")),
        ('subjectsRequired', BOOL, ('Persons to inform', 'Personnes à informer')),
        ('subjectsDueAt', DT, ('Persons informed by', 'Personnes à informer avant le')),
    ]),
]

# a pause in the clock of a request (UK GDPR art. 12A): a repeated group inside DataSubjectRequest
PAUSES = ('DataSubjectRequest', 'pauses', ('Clock pauses', 'Suspensions du délai'),
          [('pausedFrom', DT, ('From', 'Du')), ('pausedTo', DT, ('To', 'Au')), ('reason', s(200), ('Reason', 'Motif'))])

# reference texts are written in French; each of these has an English twin '<field>En', read by the screens and
# answers when the session is not French (seeded by tools/seed/english.py)
TRANSLATED = {
    'Regulation': ('name', 'zone', 'breachAuthorityRule', 'breachSubjectsRule', 'notes'),
    'LegalBasis': ('label',), 'PersonalDataCategory': ('label', 'description'), 'DataSubjectCategory': ('label',),
    'Country': ('name',), 'CountryRegulation': ('transferNote',), 'SupervisoryAuthority': ('name',),
    'TransferSafeguard': ('label',), 'RegisteredDomain': ('label',), 'ExternalSystem': ('label', 'description', 'owner'),
    'ProcessingActivity': ('name', 'description', 'internalOwner', 'securityMeasures'), 'Purpose': ('label',),
    'Transfer': ('recipient', 'note'), 'TransferBasis': ('note',),
    # article texts: French in the field (EUR-Lex for the GDPR, Fedlex for the FADP), English in the twin; the UK GDPR
    # exists in English only and holds it in both (tools/seed/articles_bilingual.py)
    'RegulationArticle': ('label', 'text', 'sourceUrl'),
}


def _with_twins():
    for table, _block, _labels, fields in TABLES:
        for name in reversed(TRANSLATED.get(table, ())):
            i = next(i for i, f in enumerate(fields) if f[0] == name)
            fields.insert(i + 1, (name + 'En', fields[i][1], (fields[i][2][0] + ' (English)', fields[i][2][1] + ' (anglais)')))


_with_twins()


def ops(select=None, tables=None):
    """All the operations of a fresh model; with select ({table: None for a new table, or a set of new field names}),
    only those that add them to the published model."""
    out = []
    def op(name, **args): out.append({'op': name, 'arguments': args})
    def doc(path, labels):
        for locale, label in zip(('en-US', 'fr-FR'), labels):
            op('set_element_documentation', element_path=path, label=label, locale=locale)
    def prop(path, p, v): op('set_element_property', element_path=path, property=p, value=v)

    deferred = []   # foreign keys and associations, once every table and key exists
    for table, _block, labels, fields in (tables or TABLES):
        tpath = '/root/' + table
        if select is not None and table not in select:
            continue
        new_table = select is None or select[table] is None
        if new_table:
            op('create_table', table_path=tpath)
            doc(tpath, labels)
        for f in fields:
            name, ftype, flabels = f[0], f[1], f[2]
            if not new_table and name not in select[table]:
                continue
            mandatory = len(f) > 3 and f[3]
            path = f'{tpath}/{name}'
            kind = ftype[0]
            if kind == 'assoc':
                op('create_field', field_path=path, field_type='string')
                deferred.append(('assoc', path, ftype))
            elif kind == 'pk_auto':
                op('create_field', field_path=path, field_type='int', is_primary_key=True)
                prop(path, 'autoIncrementStart', '1')
            elif kind == 'pk_str':
                op('create_field', field_path=path, field_type='string', is_primary_key=True)
                prop(path, 'maxLength', str(ftype[1]))
            elif kind == 'strm':
                op('create_field', field_path=path, field_type='string')
                prop(path, 'maxLength', str(ftype[1]))
                prop(path, 'maxOccurs', 'unbounded')
            elif kind in ('str', 'enum', 'fk', 'fkm'):
                op('create_field', field_path=path, field_type='string')
                prop(path, 'maxLength', str(ftype[2] if kind in ('fk', 'fkm') else ftype[1]))
                if kind == 'enum':
                    prop(path, 'enumeration', ','.join(ftype[2]))
                if kind == 'fkm':
                    prop(path, 'maxOccurs', 'unbounded')
                if kind in ('fk', 'fkm'):
                    deferred.append(('fk', path, ftype))
            else:
                op('create_field', field_path=path, field_type={'text': 'text', 'int': 'int', 'bool': 'boolean',
                                                                 'date': 'date', 'dt': 'dateTime', 'uri': 'anyURI'}[kind])
            if mandatory and kind not in ('pk_auto', 'pk_str'):
                prop(path, 'minOccurs', '1')
                prop(path, 'mandatory', 'true')
            doc(path, flabels)
        if table == PAUSES[0] and new_table:
            gpath = f'{tpath}/{PAUSES[1]}'
            op('create_group', table_path=tpath, group_name=PAUSES[1])
            prop(gpath, 'maxOccurs', 'unbounded')
            doc(gpath, PAUSES[2])
            for name, ftype, flabels in PAUSES[3]:
                path = f'{gpath}/{name}'
                op('create_field', field_path=path, field_type='dateTime' if ftype == DT else 'string')
                if ftype != DT:
                    prop(path, 'maxLength', str(ftype[1]))
                doc(path, flabels)
    for kind, path, ftype in deferred:
        if kind == 'fk':
            op('add_foreign_key', field_path=path, target_table_path='/root/' + ftype[1])
    for kind, path, ftype in deferred:
        if kind == 'assoc':
            op('set_association', field_path=path, mode='tableRefInverse', fk_field_path=f'/root/{ftype[1]}/{ftype[2]}')
    return out


if __name__ == '__main__':
    # --add Table (new table) or Table.field,Table.field2 (new fields of a published table)
    select = None
    if '--add' in sys.argv:
        select = {}
        for item in sys.argv[sys.argv.index('--add') + 1].split(','):
            table, _, field = item.partition('.')
            if field:
                select.setdefault(table, set()).add(field)
            else:
                select[table] = None
    o = ops(select)
    json.dump(o, sys.stdout, ensure_ascii=False)
    print(f'\n{len(o)} ops, {len(TABLES)} tables', file=sys.stderr)
