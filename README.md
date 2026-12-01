# ebx-privacy — data protection governance for ON EBX

A module for ON EBX 6.3 that keeps the register of processing, consents, data subject requests, legal holds and
breaches for any MDM domain, across several regulations (GDPR, UK GDPR, Swiss nFADP, CCPA, LGPD, Quebec Law 25,
PIPEDA, PIPL, DPDP, APPI, PIPA, Australian Privacy Act, Singapore PDPA). A domain registers itself by data
(`RegisteredDomain`, `RegisteredTable`, `PersonalDataField`): its own model does not change.

## What is in place

| Lot | Content | State |
|---|---|---|
| 0 | Probe of `Repository.newAnonymizer()` (history anonymization), `/ebx-privacy/probe/anonymize-history` | done 2026-10-16 |
| 1 | Data model `PrivacyGovernance` (25 tables), dataset `Privacy`, regulation texts and reference data, due dates | done 2026-10-20 |
| — | Perspective `DataPrivacy` with the module's own icons and logo | done 2026-10-20 |
| 2 | Controls (7 null-safe XPath rules, 2 script constraints), domain analysis from the schema and the data catalog (REST + "Analyse the domain" record service), first domain BtoCCustomers, sample B2C register | done 2026-10-20 |

Lot 0 findings: the API rewrites the history of OPEN dataspaces only (closed ones must be reopened then closed
again), does not touch current values nor snapshots, and current values must be rewritten with table triggers off
(otherwise anonymized records become Match and Merge suspects of each other).

## Layout

- `ebx-privacy/` — the webapp: `module.xml`, `PrivacyModuleRegistration`, the lot 0 probe servlet, `www/` icons and logo.
- `scripts/` — EBX Script sources: library `Privacy.lib.deadlines` and the two due-date triggers of `DataSubjectRequest`.
- `tools/model/` — the data model as data (`model.py` → one `apply_data_model_patch`), record labels, an MCP client.
- `tools/seed/` — regulation texts (`legislation_gov_uk.py` for GDPR and UK GDPR, `fedlex.py` for the Swiss nFADP),
  curated reference data (`reference.py`) and an idempotent loader (`load.py`).
- `tools/perspective/`, `tools/icons/` — the perspective menu and its icons.
- `tools/test/` — live tests: due dates (8 cases), controls (12 cases).
- `tools/seed/sample_register.py` — a sample register of processing for the B2C domain (demo data).

## Build and install

```bash
EBX_WORKSPACE="/path/to/Workspace/ebx-ps-fasttrack" tools/install.sh
```

A new context hot-deploys; changed classes are reloaded by touching `conf/Catalina/localhost/ebx-privacy.xml`.
The tools read `EBX_URL` (default `http://localhost:8080`) and `EBX_AUTHORIZATION` from the environment.

## Versions

- **0.1.1** (2026-12-01): the module's services are grouped in one Actions submenu; the DataPrivacy perspective gains a
  KYC (AML/CFT) section on the demo's KYC domain; the delivery package writes the key predicate of the erasure
  acknowledgements flow as `./id='${execution}'`, which current Connectors versions require, and `install.py` reports a
  refused flow import as a failure; documentation and comments reworded for publication. No data model change.
- **0.1.0** (2026-10-24): first release.
