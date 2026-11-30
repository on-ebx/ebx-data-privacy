#!/usr/bin/env python3
"""Writes the English and French label and description of every step of the PrivacyRequest workflow model.

  EBX_AUTHORIZATION='Basic …' step_labels.py

The workflow MCP tools take one string per step label (CLAUDE.md §7), so the model imported from PrivacyRequest.json
carries English only; this writes both locales over Data Services (ebx-workflow-definitions / PrivacyRequest /
definition/pnode). Republish the model afterwards (workflow_publication_publish, mode UPDATE): a publication is a snapshot.
"""
import json, os, sys, urllib.error, urllib.request

BASE = (os.environ.get('EBX_URL', 'http://localhost:8080')
        + '/ebx-dataservices/rest/data/v1/Bebx-workflow-definitions/PrivacyRequest/root/definition/pnode/')

# step id: ((label en, description en), (label fr, description fr))
STEPS = {
    '1': (('Start the instruction', 'Sets the request IN_PROGRESS; the due dates are recomputed.'),
          ("Démarrer l'instruction", 'Passe la demande au statut En cours ; les échéances sont recalculées.')),
    '2': (('Access or portability?', None), ('Accès ou portabilité ?', None)),
    '3': (('Put together the access dossier', None), ("Constituer le dossier d'accès", None)),
    '4': (('Handle the request', 'Carry out the request on the record (answer, decision, executions), then send the answer or refuse it with a reason.'),
          ('Traiter la demande', "Exécuter la demande sur la fiche (réponse, décision, exécutions), puis envoyer la réponse ou la refuser en motivant le refus.")),
    '5': (('Answer sent?', None), ('Réponse envoyée ?', None)),
    '6': (('Mark as answered', 'Status ANSWERED and answer date.'), ('Marquer comme répondue', 'Statut Répondue et date de réponse.')),
    '7': (('Mark as refused', 'Status REJECTED, decision REFUSED unless one was taken.'),
          ('Marquer comme refusée', 'Statut Rejetée, décision Refusée sauf si une décision a déjà été prise.')),
    '8': (('Erasure?', None), ('Effacement ?', None)),
    '9': (('Erase the person', 'Check the erasure plan (legal holds, history, systems to notify), run it, then send the answer (or refuse with a reason).'),
          ('Effacer la personne', "Vérifier le plan d'effacement (gels légaux, historique, systèmes à prévenir), l'exécuter, puis envoyer la réponse (ou refuser en motivant).")),
    '10': (('Person identified?', None), ('Personne identifiée ?', None)),
    '11': (('Identify the person', 'The automatic search found no one, or was not sure: link the right record(s), or confirm that no data is held.'),
           ('Identifier la personne', "La recherche automatique n'a trouvé personne, ou n'était pas sûre : rattacher la ou les bonnes fiches, ou confirmer qu'aucune donnée n'est détenue.")),
    '12': (('Identification done?', None), ('Identification faite ?', None)),
}


def call(method, url, body=None):
    request = urllib.request.Request(url, data=json.dumps(body).encode() if body is not None else None, method=method)
    request.add_header('Authorization', os.environ['EBX_AUTHORIZATION'])
    request.add_header('Accept', 'application/json')
    if body is not None:
        request.add_header('Content-Type', 'application/json')
    try:
        with urllib.request.urlopen(request, timeout=120) as response:
            text = response.read().decode()
            return response.status, (json.loads(text) if text.strip() else None)
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()[:300]


def main():
    for step, locales in STEPS.items():
        code, row = call('GET', BASE + step + '?includeSelector=false')
        if code != 200:
            print(f'step {step}: HTTP {code} {row}'); sys.exit(1)
        # the description of step 3 is long and kept as it is in English; French gets the same meaning
        current = {d['content']['locale']['content']: d['content'] for d in
                   (((row['content'].get('documentation') or {}).get('content') or {}).get('localizedDocumentations') or {}).get('content') or []}
        docs = []
        for locale, (label, description) in zip(('en-US', 'fr-FR'), locales):
            if description is None and locale in current:
                description = current[locale]['description']['content']
            docs.append({'content': {'locale': {'content': locale}, 'label': {'content': label}, 'description': {'content': description}}})
        if step == '3' and docs[1]['content']['description']['content'] is None:
            docs[1]['content']['description']['content'] = (
                "Vérifier le dossier construit depuis le registre, l'enregistrer dans la réponse, puis l'envoyer "
                "(ou refuser la demande en motivant le refus).")
        code, answer = call('PUT', BASE + step, {'content': {'documentation': {'content': {'localizedDocumentations': {'content': docs}}}}})
        print(f'step {step}: HTTP {code}' + ('' if code in (200, 204) else f' {answer}'))
        if code not in (200, 204):
            sys.exit(1)


if __name__ == '__main__':
    main()
