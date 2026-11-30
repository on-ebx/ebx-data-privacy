# ON EBX Privacy — installation package

The data-protection governance module (ebx-privacy) and everything it needs on an ON EBX 6.3 instance: model, reference data
in French and English, roles, scripts, workflow, Connectors flows, record forms, perspective, scheduled task. Built by
`tools/deliver/package.py` from the reference instance. En français : `LISEZMOI.md`.

## Content

| Item | Content |
|---|---|
| `module/ebx-privacy.war` | The module, compiled for Java 17 against the ON EBX 6.3 jars. |
| `instance/privacy-staging.zip` | EBX Staging archive: the five roles (PrivacyOffice, PrivacyLegal, PrivacyAgent, PrivacyAuditor, PrivacyIntake), the PrivacyGovernance model and its publication (control scripts and triggers, rules, permissions, labels), the Privacy dataspace and dataset and their permissions, the reference tables (regulations, rights and deadlines, 2,324 articles in French and English, legal bases, categories, countries, authorities, safeguards), the two libraries and the workflow script. |
| `instance/PrivacyRequest.json` | The request-handling workflow model (EBX Staging cannot carry it). |
| `instance/connectors-privacy.json` | The `Kafka` connector and the four Privacy flows (consent decisions, erasure orders, acknowledgements, identity codes). No secret. |
| `instance/tools/` | The scripts the installation runs (step labels, record forms, perspective, scheduled task) and the Layout Designer forms. |
| `install.py` | The installation, step by step. |

Not delivered: requests, persons, consents, breaches, nor the example register (domains, activities, transfers), which
describes the FastTrack demo domains (`package.py --with-register` adds it to the archive).

## Prerequisites on the target instance

- ON EBX **6.3** (replayed end to end on an empty 6.3.0-rc4 repository on 2026-10-24: every step and every check passed, 21 s), locales `fr-FR` and `en-US` enabled, an administrator account, Python 3.
- Modules deployed: **ebx-connectors** (flows, contract) and **ebx-layout-designer** (the model declares its forms: without
  it, publishing the model is refused). **ebx-perspective-admin** is optional (without it, create the perspective by hand).
- MCP servers `data-model` and `workflow-modeling` open to administrators (Administration → MCP servers).
- A Kafka broker reachable by Connectors, if the flows are to run.

## Installation

1. Copy `module/ebx-privacy.war` into Tomcat's `webapps` (hot deployment; otherwise restart).
2. From this folder:

   ```bash
   python3 install.py --url http://localhost:8080 --user admin check
   python3 install.py --url http://localhost:8080 --user admin
   ```

   The password is asked for (or read from `EBX_PASSWORD`), never written. Steps, in order: `check`, `archive`, `workflow`,
   `flows`, `layouts`, `perspective`, `scheduler`, `verify`. Each can be rerun alone. On an empty instance the
   archive takes two passes (the first imports the publication before what it needs): the step does it by itself.
3. In the Connectors screens, set the site's Kafka broker address on the `Kafka` connector.
4. Create the accounts and attach them to the roles (the site's directory), The "Data privacy" perspective is already restricted to
   administrators and the four business roles (step `perspective`).

On an instance whose scheduler was paused globally (a migrated repository), the task stays paused until the administrator
resumes it (Administration → Task scheduler).

## Checked on a clean instance

Replayed on an empty 6.3.0-rc4 repository on 2026-10-24 (core wars, ebx-connectors, ebx-layout-designer, ebx-perspective-admin,
no add-on), then the test suite run there with the test accounts of `tools/security/test_users.py`: deadlines, subjects, controls
and breach pass; the request workflow passes 12 of 13 (the access dossier is empty without a registered business domain). The
other tests need the FastTrack demo domains (BtoCCustomers, the KYC model) or the example register, absent from a clean instance
by design.
