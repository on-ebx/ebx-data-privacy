#!/usr/bin/env python3
"""XPath validation rules of PrivacyGovernance (lot 2), as `apply_data_model_patch` operations.

A DMA validation-rule predicate states what MUST be true. EBX XPath is three-valued: `not(./b = 'true')` is
FALSE when b is empty, so every rule tests the empty case first (osd:is-null). Messages are written in French (fr-FR) then
in English (en-US, `--english`: set_validation_rule_message on each rule found by its predicate) and cite the article they
enforce: a rule's message exists only in the locales written (CLAUDE.md §6), a reader in any other language gets an empty one.
"""
import json, sys

RULES = [   # table, predicate, severity, message
    ('ProcessingActivity', "osd:is-null(./dpiaRequired) or ./dpiaRequired = 'false' or ./dpiaDone = 'true'", 'error',
     "Analyse d'impact requise mais pas faite (RGPD art. 35)."),
    ('ProcessingActivity', "osd:is-null(./highRisk) or ./highRisk = 'false' or ./dpiaRequired = 'true'", 'error',
     "Traitement à risque élevé : une analyse d'impact est requise (RGPD art. 35(1))."),
    ('ProcessingActivity', "osd:is-null(./dpiaDone) or ./dpiaDone = 'false' or osd:is-not-null(./dpiaDate)", 'warning',
     "Analyse d'impact faite : indiquer sa date."),
    ('Purpose', "osd:is-null(./retentionMonths) or osd:is-not-null(./retentionStart)", 'error',
     "Durée de conservation sans point de départ (RGPD art. 5(1)(e))."),
    ('PersonalDataField', "osd:is-null(./anonymizationRule) or not(./anonymizationRule = 'FIXED') or osd:is-not-null(./fixedValue)", 'error',
     "Règle « valeur fixe » sans valeur."),
    ('DataSubjectRequest', "osd:is-null(./extended) or ./extended = 'false' or osd:is-not-null(./extensionReason)", 'error',
     "Prolongation à motiver et à annoncer dans le premier mois (RGPD art. 12(3))."),
    ('Consent', "osd:is-null(./status) or not(./status = 'WITHDRAWN') or osd:is-not-null(./withdrawnAt)", 'error',
     "Consentement retiré : indiquer la date du retrait (RGPD art. 7(3))."),
]


ENGLISH = {   # French message -> English message
    "Analyse d'impact requise mais pas faite (RGPD art. 35).": 'Impact assessment required but not done (GDPR art. 35).',
    "Traitement à risque élevé : une analyse d'impact est requise (RGPD art. 35(1)).": 'High-risk processing: an impact assessment is required (GDPR art. 35(1)).',
    "Analyse d'impact faite : indiquer sa date.": 'Impact assessment done: give its date.',
    "Durée de conservation sans point de départ (RGPD art. 5(1)(e)).": 'Retention period without a starting point (GDPR art. 5(1)(e)).',
    "Règle « valeur fixe » sans valeur.": 'Rule "fixed value" without a value.',
    "Prolongation à motiver et à annoncer dans le premier mois (RGPD art. 12(3)).": 'An extension must be justified and announced within the first month (GDPR art. 12(3)).',
    "Consentement retiré : indiquer la date du retrait (RGPD art. 7(3)).": 'Consent withdrawn: give the date of the withdrawal (GDPR art. 7(3)).',
}



def _missing_english():
    """One warning per translated field (model.py TRANSLATED): a French text without its English twin. Reference texts are
    seeded by tools/seed/english.py; a row added later in French only is flagged here instead of showing an empty label."""
    import os
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    import model
    labels = {(t, f[0]): f[2] for t, _, _, fields in model.TABLES for f in fields}
    for table, fields in model.TRANSLATED.items():
        for field in fields:
            if field == 'sourceUrl':
                continue
            en, fr = labels[(table, field)]
            french = f"Texte anglais manquant pour « {fr} » : le compléter dans « {fr} (anglais) »."
            RULES.append((table, f"osd:is-null(./{field}) or osd:is-not-null(./{field}En)", 'warning', french))
            ENGLISH[french] = f'English text missing for "{en}": fill in "{en} (English)".'


_missing_english()
TABLES = sorted({t for t, *_ in RULES})


def existing_uuids():
    """uuids of the rules already on the tables (get_constraints through the data-model MCP server)."""
    import os, subprocess
    out = []
    for t in TABLES:
        answer = subprocess.run([sys.executable, '-I', os.path.join(os.path.dirname(os.path.abspath(__file__)), 'mcp_call.py'),
                                 'data-model', 'get_constraints',
                                 json.dumps({'data_model_name': 'PrivacyGovernance', 'element_path': '/root/' + t})],
                                capture_output=True, text=True, check=True).stdout
        out += [(t, r['uuid']) for r in ((json.loads(answer)['constraints'] or {}).get('validationRules') or [])]
    return out


def ops(uuids=()):
    # replace: drop the rules already there (all of them are ours), then write the current list
    return [{'op': 'unset_element_property', 'arguments': {'element_path': '/root/' + t, 'property': 'validationRules', 'item': u}}
            for t, u in uuids] + [{'op': 'set_element_property', 'arguments': {
        'element_path': '/root/' + table, 'property': 'validationRules',
        'value': json.dumps({'predicate': predicate, 'message': message, 'severity': severity, 'locale': 'fr-FR'},
                            ensure_ascii=False)}} for table, predicate, severity, message in RULES]


def english():
    """Writes the English message of every rule, found by its predicate (run after the patch, once the rules exist)."""
    import os, subprocess
    here = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'mcp_call.py')
    done = 0
    for t in TABLES:
        answer = subprocess.run([sys.executable, '-I', here, 'data-model', 'get_constraints',
                                 json.dumps({'data_model_name': 'PrivacyGovernance', 'element_path': '/root/' + t})], capture_output=True, text=True, check=True).stdout
        for rule in (json.loads(answer)['constraints'] or {}).get('validationRules') or []:
            french = next((m for table, predicate, _, m in RULES if table == t and predicate == rule['predicate']), None)
            if french is None:
                continue
            subprocess.run([sys.executable, '-I', here, 'data-model', 'execute_operation', json.dumps({'data_model_name': 'PrivacyGovernance',
                'operation': 'set_validation_rule_message', 'arguments_json': json.dumps({'element_path': '/root/' + t, 'uuid': rule['uuid'],
                'message': ENGLISH[french], 'locale': 'en-US'}, ensure_ascii=False)}, ensure_ascii=False)], capture_output=True, text=True, check=True)
            done += 1
    print(done, 'rule messages written in English')


if __name__ == '__main__':
    if '--english' in sys.argv:
        english()
        sys.exit(0)
    print(json.dumps({'data_model_name': 'PrivacyGovernance', 'operations_json': json.dumps(ops(existing_uuids()), ensure_ascii=False)},
                     ensure_ascii=False))
