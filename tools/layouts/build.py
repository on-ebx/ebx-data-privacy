#!/usr/bin/env python3
"""Record form layouts (Layout Designer, ebx-form-layout/1) of the PrivacyGovernance tables, as data.

`python3 build.py` writes one <Table>.json per table next to this file; `apply.py` checks and saves them.
Rules followed: field panels always full width (measured 2026-10-20 at 1440 px with the perspective menu open: the wide
column of a "21" row is 577 px, EBX's field rows need ~700 px and overflow); display blocks (facts, linked, validity,
chart, recordInfo, checklist, completeness, timeline) side by side in a row of their own ABOVE the panels; association grids in their own tab (lazy).
Display widgets (relativeDate, badgeMap, tags, country, boolIcon, masked) make a field read only on an existing record:
they sit in a read-only \"Summary\" panel at the top, the editable field stays in its panel below.
"""
import json, os

HERE = os.path.dirname(os.path.abspath(__file__))
MODEL = 'urn:ebx:publication:PrivacyGovernance'


def t(en, fr):
    return {'en-US': en, 'fr-FR': fr}


def f(p, **k):
    return dict(p=p, **k)


def panel(id, title, fields, **k):
    return dict(type='panel', id=id, title=title, fields=[x if isinstance(x, dict) else f(x) for x in fields], **k)


def row(*cols, ratio=None, section=None):
    r = {'columns': len(cols), 'blocks': [list(c) for c in cols]}
    if len(cols) == 2:
        r['ratio'] = ratio or '21'
    if section:
        r['section'] = section
    return r


def tab(id, label, rows, count=()):
    return {'id': id, 'label': label, 'count': list(count), 'rows': rows}


def grid_tab(id, label, a, add=None):
    g = {'type': 'grid', 'id': 'g_' + id, 'a': a, 'style': 'native', 'lazy': True}
    return tab(id, label, [row([g])], count=[a])


def validation():
    return {'type': 'validation', 'id': 'val', 'title': t('To review', 'À traiter'),
            'sev': {'error': True, 'warning': True, 'info': False}, 'group': 'severity', 'max': 5, 'links': True, 'hideEmpty': True}


def info():
    return {'type': 'recordInfo', 'id': 'info', 'title': t('Record', 'Enregistrement'), 'style': 'grid', 'relative': True}


REQ_STATUS = {'RECEIVED': 'info', 'IDENTITY_PENDING': 'warn', 'IN_PROGRESS': 'accent', 'EXTENDED': 'warn',
              'ANSWERED': 'ok', 'CLOSED': 'muted', 'REJECTED': 'bad'}
DECISION = {'FULL': 'ok', 'PARTIAL': 'warn', 'REFUSED': 'bad'}
SUBJECT_STATUS = {'ACTIVE': 'info', 'RESTRICTED': 'warn', 'PARTIALLY_ANONYMIZED': 'warn', 'ANONYMIZED': 'muted', 'ERASED': 'muted'}
CONSENT = {'GRANTED': 'ok', 'REFUSED': 'bad', 'WITHDRAWN': 'warn', 'SUPERSEDED': 'muted'}
ACTIVITY = {'DRAFT': 'muted', 'ACTIVE': 'ok', 'RETIRED': 'muted'}
RISK = {'NONE': 'ok', 'RISK': 'warn', 'HIGH_RISK': 'bad'}
YES_NO = {'true': t('Yes', 'Oui'), 'false': t('No', 'Non')}


def glance(id, fields, title=None):
    """A read-only summary panel carrying the display widgets (a display widget makes its field read only on an existing
    record, so the editable copy of each field stays in its own panel below). Full width, hidden on creation."""
    return panel(id, title or t('Summary', 'Synthèse'), fields, ro=True, hideCreate=True, tone='info')


def layout(table, name, tabs):
    return {'format': 'ebx-form-layout/1', 'name': name, 'model': MODEL, 'table': '/root/' + table,
            'locales': ['en-US', 'fr-FR'], 'tabs': tabs}


L = {}

# ---------------------------------------------------------------- requests
L['DataSubjectRequest'] = layout('DataSubjectRequest', 'Demande de personne', [
    tab('req', t('Request', 'Demande'), [
        row([{'type': 'hero', 'id': 'hero', 'title': '/subject', 'sub': ['/requestType', '/receivedAt'],
              'chips': ['/regulations'], 'status': '/status'}]),
        row([{'type': 'stepper', 'id': 'steps', 'title': t('Progress', 'Avancement'), 'field': '/status',
              'steps': ['RECEIVED', 'IDENTITY_PENDING', 'IN_PROGRESS', 'EXTENDED', 'ANSWERED', 'CLOSED'], 'exits': ['REJECTED']}]),
        row([glance('g_req', [
                f('/dueDate', w='relativeDate', warnDays=5), f('/extendedDueDate', w='relativeDate', warnDays=5),
                f('/status', w='badgeMap', colors=REQ_STATUS), f('/decision', w='badgeMap', colors=DECISION),
                f('/regulations', w='tags'), f('/respondedAt', w='relativeDate')])],
            [{'type': 'checklist', 'id': 'ready', 'title': t('Before answering', 'Avant de répondre'), 'items': [
                {'label': t('Person identified', 'Personne identifiée'), 'when': {'filled': '/subject'}, 'go': '/subject'},
                {'label': t('Identity verified', 'Identité vérifiée'), 'when': {'filled': '/identityVerifiedAt'}, 'go': '/identityVerifiedAt'},
                {'label': t('Regulations known', 'Réglementations connues'), 'when': {'filled': '/regulations'}, 'go': '/regulations'},
                {'label': t('Extension justified', 'Prolongation motivée'),
                 'when': {'xpath': "osd:is-null(./extended) or ./extended = 'false' or osd:is-not-null(./extensionReason)"}, 'go': '/extensionReason'},
                {'label': t('Decision taken', 'Décision prise'), 'when': {'filled': '/decision'}, 'go': '/decision'},
                {'label': t('Refusal grounded on an article', "Refus fondé sur un article"),
                 # three-valued XPath: a test on an empty decision is not false, so the empty case is tested first
                 'when': {'xpath': "osd:is-null(./decision) or ./decision = 'FULL' or osd:is-not-null(./refusalArticle)"}, 'go': '/refusalArticle'},
                {'label': t('Answer written', 'Réponse rédigée'), 'when': {'filled': '/responseToSubject'}, 'go': '/responseToSubject'}],
              'hideCreate': True}]),
        row([validation()]),
        row([panel('p_req', t('Request', 'Demande'), [
                f('/requestType'), f('/subject', w='nocreate'), '/regulations', '/receivedAt', '/channel',
                f('/identityVerifiedAt', ro=True), f('/identityVerifiedHow', ro=True)])],
            [{'type': 'linked', 'id': 'person', 'title': t('Person', 'Personne'), 'fk': '/subject',
              'fields': ['/goldenKey', '/domain', '/residenceCountry', '/applicableRegulations', '/status'], 'open': True}]),
        row([panel('p_time', t('Deadline', 'Délai'), [
                f('/dueDate', ro=True), '/extended',
                f('/extensionReason', showIf={'field': '/extended', 'in': ['true']}, mandatoryIf={'field': '/extended', 'in': ['true']}),
                f('/extendedDueDate', ro=True, showIf={'field': '/extended', 'in': ['true']}), f('/pauses', wide=True)],
                note=t('Due dates are computed from the regulations, the identity check and the pauses.',
                       "Les échéances sont calculées depuis les réglementations, la vérification d'identité et les suspensions."))],
            section={'on': True, 'title': t('Deadline, extension and pauses', 'Délai, prolongation et suspensions'), 'collapsed': False}),
        row([panel('p_ans', t('Decision and answer', 'Décision et réponse'), [
                '/status', '/decision',
                f('/refusalArticle', showIf={'field': '/decision', 'in': ['REFUSED', 'PARTIAL']}),
                f('/responseToSubject', w='area', wide=True), '/respondedAt', '/responseChannel'])]),
        row([panel('p_notes', t('Internal notes', 'Notes internes'), [f('/internalNotes', w='area', wide=True)])],
            section={'on': True, 'title': t('Internal notes', 'Notes internes'), 'collapsed': True}),
    ]),
    grid_tab('exec', t('Execution by system', 'Exécution par système'), '/executions'),
    grid_tab('idc', t('Identity checks', "Contrôles d'identité"), '/identityChecks'),
    tab('follow', t('Follow-up', 'Suivi'), [
        row([{'type': 'workflowTasks', 'id': 'wf', 'title': t('Workflow in progress', 'Workflow en cours'), 'variables': 'requestId,requestXPath'}],
            [info()]),
    ]),
])

# ---------------------------------------------------------------- persons
L['DataSubject'] = layout('DataSubject', 'Personne', [
    tab('gen', t('Person', 'Personne'), [
        row([{'type': 'hero', 'id': 'hero', 'title': '/id', 'sub': ['/goldenKey', '/domain'],
              'chips': ['/applicableRegulations'], 'status': '/status'}]),
        row([glance('g_subj', [
                f('/status', w='badgeMap', colors=SUBJECT_STATUS), f('/residenceCountry', w='country'),
                f('/applicableRegulations', w='tags'), f('/lastContact', w='relativeDate'), f('/relationEnd', w='relativeDate')])]),
        row([validation()]),
        row([panel('p_id', t('Identification', 'Identification'), ['/id', f('/domain', w='nocreate'),
                f('/goldenKey', w='masked', visible=4, revealRoles=['PrivacyOffice']), '/category']),
             panel('p_reg', t('Residence and regulations', 'Résidence et réglementations'), [
                 '/residenceCountry', '/applicableRegulations'],
                 note=t('Computed from the country of residence when it changes; may be completed by hand.',
                        'Calculées depuis le pays de résidence quand il change ; complétables à la main.'))],
            [{'type': 'facts', 'id': 'facts', 'title': t('At a glance', "En un coup d'œil"), 'items': ['/status', '/relationEnd', '/lastContact'],
              'count': '/requests'},
             info()]),
        row([panel('p_life', t('Status and relation', 'Statut et relation'), ['/status', '/relationEnd', '/lastContact'])]),
    ]),
    tab('data', t('Their data', 'Ses données'), [
        row([{'type': 'custom', 'id': 'pdata', 'cls': 'privacy.personalData',
              'title': t('Where their data is (read live)', 'Où sont ses données (lu en direct)')}]),
        row([{'type': 'custom', 'id': 'eplan', 'cls': 'privacy.erasurePlan',
              'title': t('If they asked for erasure today', "S'il demandait l'effacement aujourd'hui")}]),
    ]),
    tab('chrono', t('Chronology', 'Chronologie'), [
        row([{'type': 'timeline', 'id': 'tl_req', 'title': t('Requests', 'Demandes'), 'a': '/requests', 'date': '/receivedAt',
              'titleField': '/requestType', 'detail': '/decision', 'color': {'field': '/status', 'map': REQ_STATUS}, 'max': 10}],
            [{'type': 'timeline', 'id': 'tl_cons', 'title': t('Consents', 'Consentements'), 'a': '/consents', 'date': '/givenAt',
              'titleField': '/purpose', 'detail': '/channel', 'color': {'field': '/status', 'map': CONSENT}, 'max': 10}], ratio='11'),
    ]),
    grid_tab('refs', t('In the systems', 'Dans les systèmes'), '/references'),
    grid_tab('consents', t('Consents', 'Consentements'), '/consents'),
    grid_tab('requests', t('Requests', 'Demandes'), '/requests'),
    grid_tab('holds', t('Legal holds', 'Gels légaux'), '/holds'),
])

# ---------------------------------------------------------------- register
L['ProcessingActivity'] = layout('ProcessingActivity', 'Activité de traitement', [
    tab('gen', t('Activity', 'Activité'), [
        row([{'type': 'hero', 'id': 'hero', 'title': '/name', 'sub': ['/controllerRole', '/internalOwner'],
              'chips': ['/dataCategories'], 'status': '/status'}]),
        row([glance('g_act', [
                f('/status', w='badgeMap', colors=ACTIVITY), f('/highRisk', w='boolIcon', labels=YES_NO),
                f('/dpiaRequired', w='boolIcon', labels=YES_NO), f('/dpiaDone', w='boolIcon', labels=YES_NO),
                f('/dataCategories', w='tags'), f('/subjectCategories', w='tags')])],
            [{'type': 'completeness', 'id': 'art30', 'title': t('Register entry (GDPR art. 30)', 'Fiche du registre (RGPD art. 30)'),
              'fields': [{'p': '/name', 'weight': 2}, {'p': '/description', 'weight': 2}, {'p': '/controllerRole', 'weight': 1},
                         {'p': '/internalOwner', 'weight': 1}, {'p': '/subjectCategories', 'weight': 2}, {'p': '/dataCategories', 'weight': 2},
                         {'p': '/securityMeasures', 'weight': 2}, {'p': '/domain', 'weight': 1}, {'p': '/status', 'weight': 1}],
              'threshold': 80, 'listMissing': True}]),
        row([validation()]),
        row([panel('p_act', t('Activity', 'Activité'), [
                '/name', f('/description', w='area', wide=True), f('/controllerRole', w='radio'), '/internalOwner',
                f('/domain', w='nocreate'), '/status'])],
            [info()]),
        row([panel('p_data', t('Persons and data', 'Personnes et données'), [
                '/subjectCategories', '/dataCategories', f('/securityMeasures', w='area', wide=True)])]),
        row([panel('p_dpia', t('Impact assessment', "Analyse d'impact"), [
                f('/highRisk', w='yesno'), f('/dpiaRequired', w='yesno'), f('/dpiaDone', w='yesno'),
                f('/dpiaDate', showIf={'field': '/dpiaDone', 'in': ['true']})],
                toneIf={'if': "./dpiaRequired = 'true' and (osd:is-null(./dpiaDone) or ./dpiaDone = 'false')", 'then': 'warn'})]),
    ]),
    grid_tab('purposes', t('Purposes', 'Finalités'), '/purposes'),
    grid_tab('transfers', t('Recipients and transfers', 'Destinataires et transferts'), '/transfers'),
])

L['Purpose'] = layout('Purpose', 'Finalité', [
    tab('gen', t('Purpose', 'Finalité'), [
        row([validation()]),
        row([panel('p_pur', t('Purpose', 'Finalité'), [
                f('/activity', w='nocreate'), '/label', '/legalBasis', f('/consentRequired', w='yesno'), f('/saleOrSharing', w='yesno'), f('/usesSensitiveData', w='yesno')])],
            [{'type': 'linked', 'id': 'act', 'title': t('Processing activity', 'Activité de traitement'), 'fk': '/activity',
              'fields': ['/controllerRole', '/status', '/domain'], 'open': True}]),
        row([panel('p_ret', t('Retention', 'Conservation'), [f('/retentionMonths', label=t('Retention (months)', 'Conservation (mois)')),
                                                             '/retentionStart'])]),
    ]),
])

L['Transfer'] = layout('Transfer', 'Destinataire et transfert', [
    tab('gen', t('Recipient', 'Destinataire'), [
        row([validation()]),
        row([panel('p_tr', t('Recipient and transfer', 'Destinataire et transfert'), [
                f('/activity', w='nocreate'), '/recipient', '/country', '/safeguard', f('/note', w='area', wide=True)],
                note=t('Safeguard: the GDPR one; the other regulations have theirs in the tab "Safeguard per regulation".',
                       'Garantie : celle du RGPD ; les autres réglementations ont la leur dans l\'onglet « Garantie par réglementation ».'))],
            [{'type': 'linked', 'id': 'act', 'title': t('Processing activity', 'Activité de traitement'), 'fk': '/activity',
              'fields': ['/controllerRole', '/status'], 'open': True}]),
    ]),
    grid_tab('bases', t('Safeguard per regulation', 'Garantie par réglementation'), '/bases'),
])

L['Consent'] = layout('Consent', 'Consentement', [
    tab('gen', t('Consent', 'Consentement'), [
        row([validation()]),
        row([glance('g_c', [f('/status', w='badgeMap', colors=CONSENT), f('/givenAt', w='relativeDate'), f('/withdrawnAt', w='relativeDate')])]),
        row([panel('p_c', t('Consent', 'Consentement'), [
                f('/subject', w='nocreate'), f('/purpose', w='nocreate'), '/consentText', f('/status', w='radio'),
                '/givenAt', '/channel', '/proofReference',
                f('/withdrawnAt', showIf={'field': '/status', 'in': ['WITHDRAWN']})])],
            [{'type': 'linked', 'id': 'pur', 'title': t('Purpose', 'Finalité'), 'fk': '/purpose',
              'fields': ['/legalBasis', '/retentionMonths', '/activity'], 'open': True},
             info()]),
        row([panel('p_par', t('Parental consent', 'Consentement parental'), [
                f('/parentalConsent', w='yesno'), f('/parentReference', showIf={'field': '/parentalConsent', 'in': ['true']})])],
            section={'on': True, 'title': t('Parental consent', 'Consentement parental'), 'collapsed': True}),
    ]),
])

L['LegalHold'] = layout('LegalHold', 'Gel légal', [
    tab('gen', t('Legal hold', 'Gel légal'), [
        row([validation()]),
        row([glance('g_h', [f('/status', w='badgeMap', colors={'ACTIVE': 'warn', 'ENDED': 'muted', 'RELEASED': 'ok'}),
                            f('/endDate', w='relativeDate', warnDays=60), f('/categories', w='tags')])]),
        row([panel('p_h', t('Legal hold', 'Gel légal'), [
                f('/subject', w='nocreate'), f('/reason', w='radio'), '/country', '/legalReference', '/categories',
                f('/originDomain', w='nocreate'), f('/appliesTo', w='radio')])],
            [{'type': 'validity', 'id': 'val_period', 'title': t('Period', 'Période'), 'from': '/startDate', 'to': '/endDate', 'warnDays': 60},
             {'type': 'linked', 'id': 'person', 'title': t('Person', 'Personne'), 'fk': '/subject',
              'fields': ['/goldenKey', '/status', '/relationEnd'], 'open': True}]),
        row([panel('p_d', t('Duration', 'Durée'), ['/startDate', '/durationMonths', '/endDate', f('/status', w='radio')],
                   note=t('While a hold is ACTIVE, the categories it keeps are not erased.',
                          "Tant qu'un gel est ACTIVE, les catégories qu'il conserve ne sont pas effacées."))]),
    ]),
])

L['DataBreach'] = layout('DataBreach', 'Violation de données', [
    tab('gen', t('Breach', 'Violation'), [
        row([{'type': 'hero', 'id': 'hero', 'title': '/title', 'sub': ['/discoveredAt', '/breachType'],
              'chips': ['/categories'], 'status': '/riskLevel'}]),
        row([glance('g_br', [f('/riskLevel', w='badgeMap', colors=RISK), f('/countries', w='tags'), f('/categories', w='tags'),
                             f('/discoveredAt', w='relativeDate')])]),
        row([validation()]),
        row([panel('p_b', t('Breach', 'Violation'), [
                '/title', '/discoveredAt', f('/breachType', w='radio'), f('/description', w='area', wide=True), '/systems'],
                note=t('Fill the persons affected per country (tab "Scope"), then Actions › Notification calendar.',
                       'Renseignez les personnes touchées par pays (onglet « Périmètre »), puis Actions › Calendrier de notification.'))],
            [{'type': 'facts', 'id': 'facts', 'title': t('At a glance', "En un coup d'œil"),
              'items': ['/riskLevel', '/subjectCount', '/closedAt'], 'count': '/notifications'}]),
        row([panel('p_scope', t('Scope and risk', 'Étendue et risque'), [
                '/subjectCount', '/categories', '/countries', f('/riskLevel', w='radio'), f('/measures', w='area', wide=True), '/closedAt'],
                toneIf={'if': "./riskLevel = 'HIGH_RISK'", 'then': 'bad'})]),
    ]),
    grid_tab('scope', t('Scope', 'Périmètre'), '/scope'),
    grid_tab('notif', t('Notifications', 'Notifications'), '/notifications'),
])

L['BreachNotification'] = layout('BreachNotification', 'Notification de violation', [
    tab('gen', t('Notification', 'Notification'), [
        row([{'type': 'hero', 'id': 'hero', 'title': '/authority', 'sub': ['/regulation', '/countries'], 'chips': ['/notificationType'],
              'status': '/status'}]),
        row([glance('g_n', [f('/status', w='badgeMap', colors={'TO_NOTIFY': 'warn', 'NOTIFIED': 'ok', 'NOTIFIED_LATE': 'warn',
                                                                 'OVERDUE': 'bad', 'NOT_REQUIRED': 'muted'}),
                            f('/dueAt', w='relativeDate', warnDays=1), f('/subjectsDueAt', w='relativeDate', warnDays=3),
                            f('/subjectsRequired', w='boolIcon')])]),
        row([validation()]),
        row([panel('p_n', t('To the authority', "À l'autorité"), [
                f('/breach', w='nocreate'), f('/regulation', ro=True), f('/authority', ro=True), f('/notificationType', w='radio'),
                f('/persons', ro=True), f('/countries', ro=True), f('/dueAt', ro=True), '/notifiedAt', '/reference',
                f('/lateReason', w='area', wide=True)],
                note=t('Enter the date of the notification and the authority\'s reference; after the deadline, the reasons for the delay are required.',
                       "Saisissez la date de la notification et la référence de l'autorité ; après l'échéance, les motifs du retard sont requis."))],
            [{'type': 'linked', 'id': 'br', 'title': t('Breach', 'Violation'), 'fk': '/breach',
              'fields': ['/title', '/discoveredAt', '/riskLevel'], 'open': True}]),
        row([panel('p_s', t('To the persons', 'Aux personnes'), [f('/subjectsRequired', ro=True), f('/subjectsDueAt', ro=True), '/subjectsInformedAt'])]),
        row([panel('p_r', t('Rule applied', 'Règle appliquée'), [f('/rule', w='area', wide=True, ro=True), f('/status', ro=True)])],
            section={'on': True, 'title': t('Rule applied', 'Règle appliquée'), 'collapsed': True}),
    ]),
])

# ---------------------------------------------------------------- registration
L['RegisteredDomain'] = layout('RegisteredDomain', 'Domaine enregistré', [
    tab('gen', t('Domain', 'Domaine'), [
        row([validation()]),
        row([panel('p_dom', t('Domain', 'Domaine'), ['/code', '/label', f('/active', w='yesno'), '/defaultCategory'])],
            [{'type': 'facts', 'id': 'facts', 'title': t('At a glance', "En un coup d'œil"), 'items': ['/active', '/subjectTable'],
              'count': '/tables'}, info()]),
        row([panel('p_where', t('Where the data lives', 'Où sont les données'), [
                '/dataspace', '/dataset', f('/dataModel', w='mono'), f('/subjectTable', w='mono')])]),
        row([panel('p_paths', t('Fields read for retention', 'Champs lus pour la conservation'), [
                f('/residenceCountryPath', w='mono'), f('/relationEndPath', w='mono'), f('/lastContactPath', w='mono')])]),
    ]),
    grid_tab('tables', t('Registered tables', 'Tables enregistrées'), '/tables'),
])

L['RegisteredTable'] = layout('RegisteredTable', 'Table enregistrée', [
    tab('gen', t('Table', 'Table'), [
        row([validation()]),
        row([panel('p_t', t('Table', 'Table'), [
                f('/domain', w='nocreate'), f('/tablePath', w='mono'), f('/pathToSubject', w='mono'), f('/historized', w='yesno'),
                f('/onErasure', w='radio')])],
            [{'type': 'chart', 'id': 'cat', 'title': t('Fields by category', 'Champs par catégorie'), 'a': '/fields',
              'by': '/category', 'measure': {'fn': 'count'}, 'shape': 'donut', 'top': 6}]),
    ]),
    grid_tab('fields', t('Personal data fields', 'Champs personnels'), '/fields'),
])

L['PersonalDataField'] = layout('PersonalDataField', 'Champ personnel', [
    tab('gen', t('Field', 'Champ'), [
        row([validation()]),
        row([panel('p_f', t('Field', 'Champ'), [
                f('/registeredTable', w='nocreate'), f('/fieldPath', w='mono'), '/category', f('/status', w='radio'), '/purposes'])],
            [{'type': 'linked', 'id': 'tbl', 'title': t('Registered table', 'Table enregistrée'), 'fk': '/registeredTable',
              'fields': ['/domain', '/tablePath', '/historized'], 'open': True}]),
        row([panel('p_anon', t('On erasure', "À l'effacement"), [
                f('/anonymizationRule', w='radio'),
                f('/fixedValue', showIf={'field': '/anonymizationRule', 'in': ['FIXED']}, mandatoryIf={'field': '/anonymizationRule', 'in': ['FIXED']}),
                f('/catalogColumn', w='mono', ro=True)])]),
    ]),
])

# ---------------------------------------------------------------- reference
L['Regulation'] = layout('Regulation', 'Réglementation', [
    tab('gen', t('Regulation', 'Réglementation'), [
        row([{'type': 'hero', 'id': 'hero', 'title': '/name', 'sub': ['/code', '/zone'], 'chips': ['/inForceSince'], 'status': '/authority'}]),
        row([panel('p_r', t('Regulation', 'Réglementation'), [
                '/code', '/name', '/zone', '/inForceSince', f('/authority', w='nocreate'), '/parentalConsentAge'])],
            [{'type': 'facts', 'id': 'facts', 'title': t('Content', 'Contenu'), 'items': ['/inForceSince', '/breachDeadlineHours'],
              'count': '/articles'}]),
        row([panel('p_br', t('Breach notification', 'Notification des violations'), [
                f('/breachAuthority', w='nocreate'),
                f('/breachDeadlineHours', label=t('Notice to the authority (hours)', "Notification à l'autorité (heures)")),
                '/breachDeadlineBusinessDays', '/breachAuthorityThreshold', f('/breachAuthorityRisk', w='radio'),
                f('/breachSubjectsRisk', w='radio'), '/breachSubjectsDays',
                f('/breachAuthorityRule', w='area', wide=True), f('/breachSubjectsRule', w='area', wide=True)],
                note=t('The figures drive the notification calendar of a breach; the texts are the reference shown to the DPO.',
                       "Les chiffres calculent le calendrier de notification d'une violation ; les textes sont la référence montrée au DPO."))]),
        row([panel('p_cm', t('Consent and transfers', 'Consentement et transferts'), [f('/consentModel', w='radio'), f('/restrictsTransfers', w='yesno')])]),
        row([panel('p_n', t('Notes', 'Notes'), [f('/notes', w='area', wide=True)])],
            section={'on': True, 'title': t('Notes', 'Notes'), 'collapsed': True}),
    ]),
    grid_tab('rights', t('Rights', 'Droits'), '/rights'),
    grid_tab('articles', t('Articles', 'Articles'), '/articles'),
])

L['ExternalSystem'] = layout('ExternalSystem', 'Système externe', [
    tab('gen', t('System', 'Système'), [
        row([glance('g_s', [f('/channel', w='badgeMap', colors={'KAFKA': 'info', 'REST': 'accent', 'MANUAL': 'warn'}), f('/active', w='boolIcon')])]),
        row([validation()]),
        row([panel('p_s', t('External system', 'Système externe'), [
                '/code', '/label', f('/channel', w='radio'),
                f('/orderFlow', w='mono', showIf={'field': '/channel', 'in': ['KAFKA']}, mandatoryIf={'field': '/channel', 'in': ['KAFKA']}),
                '/owner', f('/active', w='yesno'), f('/description', w='area', wide=True)],
                note=t('KAFKA: the order is published by this Connectors flow, the answer read on privacy.erasure.acks; REST: the system reports through the contract; MANUAL: the owner sets the order DONE.',
                       "KAFKA : l'ordre part par ce flux Connectors, la réponse est lue sur privacy.erasure.acks ; REST : le système rend compte par le contrat ; MANUEL : le responsable passe l'ordre à « Faite »."))]),
    ]),
])

L['RequestExecution'] = layout('RequestExecution', 'Exécution de demande', [
    tab('gen', t('Execution', 'Exécution'), [
        row([{'type': 'hero', 'id': 'hero', 'title': '/action', 'sub': ['/system', '/externalKey'], 'chips': ['/request'], 'status': '/status'}]),
        row([glance('g_e', [f('/status', w='badgeMap', colors={'TO_SEND': 'warn', 'SENT': 'info', 'IN_PROGRESS': 'accent', 'DONE': 'ok',
                                                                 'BLOCKED_BY_HOLD': 'muted', 'FAILED': 'bad'}),
                            f('/sentAt', w='relativeDate'), f('/acknowledgedAt', w='relativeDate')])]),
        row([validation()]),
        row([panel('p_e', t('Execution', 'Exécution'), [
                f('/request', w='nocreate'), f('/action', w='radio'), f('/status', w='radio'), f('/message', w='area', wide=True),
                '/executedAt', '/recordsTouched', '/historyRows'])],
            [{'type': 'linked', 'id': 'req', 'title': t('Request', 'Demande'), 'fk': '/request',
              'fields': ['/requestType', '/subject', '/status', '/decision'], 'open': True}]),
        row([panel('p_x', t('Order to an external system', 'Ordre à un système externe'), [
                f('/systemReference', w='nocreate'), f('/system', ro=True), f('/objectName', ro=True), f('/externalKey', ro=True),
                f('/attempts', ro=True), f('/sentAt', ro=True), '/acknowledgedAt'],
                note=t('For a manual system: set the status to DONE once the erasure is done; the reference in the system follows.',
                       "Pour un système manuel : passez le statut à « Faite » une fois l'effacement fait ; la référence dans le système suit."))],
            section={'on': True, 'title': t('Order to an external system', 'Ordre à un système externe'), 'collapsed': False}),
    ]),
])


def flatten(doc):
    """A row written as [panels] + [display blocks] becomes a row of the display blocks (two per row) then the panels, full width."""
    for tb in doc['tabs']:
        rows = []
        for r in tb['rows']:
            left, right = (r['blocks'] + [[]])[:2] if r['columns'] == 2 else (r['blocks'][0], [])
            if r['columns'] == 2 and any(b['type'] == 'panel' and not b.get('ro') for b in left):
                for i in range(0, len(right), 2):
                    pair = right[i:i + 2]
                    rows.append({'columns': len(pair), 'ratio': '11', 'blocks': [[b] for b in pair]} if len(pair) == 2
                                else {'columns': 1, 'blocks': [pair]})
                for b in left:
                    rows.append({'columns': 1, 'blocks': [[b]]})
            else:
                rows.append(r)
        tb['rows'] = rows
    return doc


if __name__ == '__main__':
    for doc in L.values():
        flatten(doc)
    for name, doc in L.items():
        with open(os.path.join(HERE, name + '.json'), 'w', encoding='utf-8') as out:
            json.dump(doc, out, ensure_ascii=False, indent=1)
    print(len(L), 'layouts written')
