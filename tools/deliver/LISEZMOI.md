# ON EBX Privacy — paquet d'installation

Le module de gouvernance de la protection des données (ebx-privacy) et tout ce qu'il lui faut sur une instance ON EBX 6.3 :
modèle, données de référence en français et en anglais, rôles, scripts, workflow, flux Connectors, formulaires, perspective,
tâche planifiée. Fabriqué par `tools/deliver/package.py` à partir de l'instance de référence. English: `README.md`.

## Contenu

| Élément | Contenu |
|---|---|
| `module/ebx-privacy.war` | Le module, compilé en Java 17 contre les jars ON EBX 6.3. |
| `instance/privacy-staging.zip` | Archive EBX Staging : les cinq rôles (PrivacyOffice, PrivacyLegal, PrivacyAgent, PrivacyAuditor, PrivacyIntake), le modèle PrivacyGovernance et sa publication (scripts de contrôle et déclencheurs, règles, permissions, libellés), l'espace de données et le jeu de données Privacy et leurs permissions, les tables de référence (réglementations, droits et délais, 2 324 articles en français et en anglais, bases légales, catégories, pays, autorités, garanties), les deux bibliothèques et le script de workflow. |
| `instance/PrivacyRequest.json` | Le modèle de workflow de traitement des demandes (EBX Staging ne sait pas le transporter). |
| `instance/connectors-privacy.json` | Le connecteur `Kafka` et les quatre flux Privacy (décisions de consentement, ordres d'effacement, accusés, codes d'identité). Aucun secret. |
| `instance/tools/` | Les scripts que lance l'installation (libellés des étapes, formulaires, perspective, tâche planifiée) et les formulaires du Layout Designer. |
| `install.py` | L'installation, étape par étape. |

Ne sont pas livrés : demandes, personnes, consentements, violations, ni le registre d'exemple (domaines, activités, transferts),
qui décrit les domaines de démonstration FastTrack (`package.py --with-register` l'ajoute à l'archive).

## Prérequis sur l'instance cible

- ON EBX **6.3** (rejoué de bout en bout sur un dépôt 6.3.0-rc4 vide le 2026-10-24 : toutes les étapes et tous les contrôles passent, 21 s), langues `fr-FR` et `en-US` actives, un compte administrateur, Python 3.
- Modules déployés : **ebx-connectors** (flux, contrat) et **ebx-layout-designer** (le modèle déclare ses formulaires :
  sans lui, la publication du modèle est refusée). **ebx-perspective-admin** est facultatif (sans lui, la perspective est à
  créer à la main).
- Serveurs MCP `data-model` et `workflow-modeling` ouverts aux administrateurs (Administration → MCP servers).
- Un courtier Kafka joignable par Connectors, si les flux doivent tourner.

## Installation

1. Copier `module/ebx-privacy.war` dans `webapps` de Tomcat (déploiement à chaud ; sinon redémarrer).
2. Depuis ce dossier :

   ```bash
   python3 install.py --url http://localhost:8080 --user admin check
   python3 install.py --url http://localhost:8080 --user admin
   ```

   Le mot de passe est demandé (ou lu dans `EBX_PASSWORD`), jamais écrit. Les étapes, dans l'ordre : `check`, `archive`,
   `workflow`, `flows`, `layouts`, `perspective`, `scheduler`, `verify`. Chacune peut être relancée seule. Sur une
   instance vide, l'archive passe en deux fois (la première importe la publication avant ce dont elle dépend) : l'étape le fait seule.
3. Dans les écrans Connectors, mettre l'adresse du courtier Kafka du site sur le connecteur `Kafka`.
4. Créer les comptes et les rattacher aux rôles (annuaire du site), La perspective « Protection des données » est déjà
   réservée aux administrateurs et aux quatre rôles métier (étape `perspective`).

Sur une instance où le planificateur a été mis en pause globale (dépôt migré), la tâche reste en pause tant que
l'administrateur ne la relance pas (Administration → Planificateur).

## Vérifié sur une instance vierge

Rejoué sur un dépôt 6.3.0-rc4 vide le 2026-10-24 (wars du cœur, ebx-connectors, ebx-layout-designer, ebx-perspective-admin, aucun
add-on), puis la suite de tests passée dessus avec les comptes de `tools/security/test_users.py` : échéances, personnes, contrôles
et violations passent ; le workflow des demandes passe 12 sur 13 (le dossier d'accès est vide sans domaine métier enregistré). Les
autres tests demandent les domaines de démonstration FastTrack (BtoCCustomers, le modèle KYC) ou le registre d'exemple, absents
d'une instance vierge par construction.
