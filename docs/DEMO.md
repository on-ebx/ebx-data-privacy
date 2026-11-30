# ON EBX Privacy — demo guide

As of 2026-10-22 (identity check and roles included). French version: the "Guide de démonstration" doc in Claude Docs (same content).
Step-by-step pages for the presenter (who plays each step, what to type, what you should see, what to say), in French and
English: menu **Demo → Demo scenarios** of the perspective, or https://claude.ai/artifact/GRGwB14kxvYvBbbzG5iCKs (FR) and
https://claude.ai/artifact/WuwFzGmTK1KcYJaV3LBtKA (EN), sources in `docs/scenario/`.

## Before the demo

The demo runs on the FT 6.3 RC instance (http://localhost:8080), perspective **DataPrivacy**:
`/ebx-ui/ui/custom/DataPrivacy`. It opens on the dashboard; the "Oversight" section also holds the record of art. 30.

Preparing the demo, from this repository (EBX credentials of an administrator in `EBX_AUTHORIZATION`):

1. Menu **Demo → Reset the demo** (administrators): it lists what the last demo left (the requests the portal sent,
   channel `portal`, and the five data sets below, with their workflows, persons, consents and domain records); tick,
   **Delete the selection**.
2. `tools/demo/prepare.sh` (about 1 min 30): recreates the five data sets, each script first removing its own. Run it
   on the day of the demo: the breach is "discovered ten hours ago".
3. Menu **Demo → Demo scenarios**: the state of each data set, and the links to the step-by-step pages.

| What you need on screen | Script (run by `prepare.sh`) | What it leaves |
| --- | --- | --- |
| Customers in nine jurisdictions | `tools/test/international_test.py --keep` | 9 B2C customers (e-mails `@intl-demo.example`), their access requests, two Californian opt-outs |
| KYC domain | `tools/test/kyc_test.py --keep` | Alice Kycdemo, erased in two steps (partial under the AML hold, then full); a second customer with a KYC file under hold and a screening alert closed as a false positive, for a live erasure |
| Breach across countries | `tools/test/breach_test.py --keep` | the breach "Accès non autorisé à l'outil d'e-mailing" at its starting point: ordinary risk, 8 countries, calendar computed, nothing notified |
| External systems | `tools/test/external_systems_test.py --keep` | an erased customer, its orders to Salesforce (Kafka), the data warehouse (REST), the paper archive (manual), LegacyERP waiting |
| B2C onboarding | `tools/test/b2c_onboarding_test.py --keep` | 4 customers "Lot5Demo" (granted, refused, withdrawn, restricted), their newsletter consents, the KYC hold |

The channel's calls during the demo: `tools/demo/portal.py` (`access`, `erase`, `challenge`, `code`, `verify`,
`confirm`, `unsubscribe`, `consent`, `audience`, `publish`; run it without arguments for the list). It calls as the
portal's test account `privacy.intake` and finds customer numbers by e-mail, so nothing has to be copied from screen.

Check just before: the scheduled maintenance runs (Administration › Task scheduler, group `privacy`) and the local
Kafka broker answers on port 9082. To show Kafka, the `peek` operation of the "Apache Kafka" connector reads a topic
without consuming it.

## Path 1 — An access request, from the portal to the answer

Message: the request comes in through a channel, the person is found on their own in the master data, and the DPO
only checks the answer.

1. Send the request as the customer portal would: `POST /ebx-privacy/rest/v1/requests` (the exact calls are at the
   end of this path). The answer gives the due date and the identification status.
2. Open **Requests**: the request is there, with its computed due date and its regulation. Show the "Before
   answering" checklist of the form.
3. Tab **Follow-up** → **Open the task**: the "Access dossier" service shows all the person's data, the purposes, the
   recipients and the safeguard of each transfer.
4. Identity: a request the portal has not verified cannot be answered (the dossier says so, with no Save button). The
   portal calls `identity.challenge`: a six-digit code goes to the address held in the customer's own record (shown
   masked, never the address typed in the request), on the Kafka topic `privacy.identity.codes` read by the mailing
   system. The portal sends back what the customer typed (`identity.verify`); the request turns "Identity verified",
   with how. Five wrong codes lock it. At the counter, the agent confirms an ID card instead (`identity.confirm`).
5. When in doubt: a request with a name only opens the task "Identify the person" (candidates compared field by
   field, in green and red).
6. International: open the requests of the `@intl-demo.example` customers. One request gives six due dates, and
   the dossier speaks the person's language.

| Country of residence | Regulation | Deadline | Language of the dossier | Authority named |
| --- | --- | --- | --- | --- |
| South Korea | PIPA | 10 days | English | PIPC |
| Brazil | LGPD | 15 days | Portuguese | ANPD |
| Switzerland | FADP | 30 days | German | FDPIC |
| France | GDPR | 1 month | French | CNIL |
| Germany | GDPR | 1 month | German | BfDI |
| United Kingdom | UK GDPR | 1 month | English | ICO |
| California | CCPA | 45 days | English | CPPA and Attorney General |

Point to stress: ebx-privacy does not copy the persons' data. It reads the registered domains (B2C, KYC) when the
request is handled.

## The REST calls of path 1, ready to send

Played as written on 2026-10-22 against the RC (customer 12 of the B2C domain, Danielle Sankey). Every call is made as
the customer portal, i.e. the test account `privacy.intake` (role PrivacyIntake; its password is in
`tools/security/.test-users.json`, created by `tools/security/test_users.py`). Basic authentication, JSON in and out.

```bash
export EBX=http://localhost:8080
export INTAKE_PW="$(python3 -c "import json;print(json.load(open('tools/security/.test-users.json'))['privacy.intake'])")"
```

**1. The portal sends the request** (`POST /ebx-privacy/rest/v1/requests`)

```bash
curl -s -u "privacy.intake:$INTAKE_PW" -H 'Content-Type: application/json' \
  -X POST "$EBX/ebx-privacy/rest/v1/requests" \
  -d '{"type":"ACCESS","channel":"portal","country":"FR",
       "person":{"lastName":"Sankey","firstName":"Danielle","email":"danielle.sankey@example.com"}}'
```

Answer (201; the `note` is in French unless the URL ends with `?lang=en`):

```json
{"request": "415", "receivedAt": "2026-10-22T13:38:28", "dueDate": "2026-11-22",
 "identification": {"status": "AUTO", "note": "Linked automatically: BTOC_CUSTOMERS 12 (e-mail, last name, first name)",
                    "subject": "16e1216e-…", "candidates": [{"domain": "BTOC_CUSTOMERS", "recordKey": "12", "confidence": "CERTAIN",
                    "matched": ["e-mail", "last name", "first name"], "conflicts": []}]},
 "workflow": "552|V2026-10-20T20:53:34.937|PrivacyRequest"}
```

Body fields: `type` (ACCESS, RECTIFICATION, ERASURE, RESTRICTION, PORTABILITY, OBJECTION, CONSENT_WITHDRAWAL, OPT_OUT_SALE,
LIMIT_SENSITIVE, AUTOMATED_DECISION), `channel`, `country` (sets the regulations and the deadline), `person` {`lastName`,
`firstName`, `email`, `phone`, `birthDate` yyyy-MM-dd, `customerId`}, optional `identityVerified` (true when the portal
already knows the person: the identity steps below are then skipped), `receivedAt` (yyyy-MM-ddTHH:mm:ss), `notes`,
`language` (fr, en, de, pt…). Same thing through the contract: method `request.open` with the same body as `params`.

**2. The portal asks for a code** (contract `identity.challenge`)

```bash
curl -s -u "privacy.intake:$INTAKE_PW" -H 'Content-Type: application/json' \
  -X POST "$EBX/ebx-privacy/rest/v1/contract" \
  -d '{"jsonrpc":"2.0","id":1,"method":"identity.challenge","params":{"request":"415"}}'
```

```json
{"jsonrpc": "2.0", "id": 1, "result": {"request": "415", "check": "10", "status": "SENT",
 "sentTo": "d***@example.com", "expiresAt": "2026-10-22T14:08:28"}}
```

**3. The code on Kafka** (what the mailing system receives; here, to show it on screen)

```bash
~/kafka_2.13-4.2.0/bin/kafka-console-consumer.sh --bootstrap-server localhost:9082 \
  --topic privacy.identity.codes --from-beginning --timeout-ms 8000 | tail -1
```

```json
{"check": 10, "request": "415", "to": "danielle.sankey@example.com", "code": "<6 digits>", "language": "fr",
 "expiresAt": "2026-10-22T14:08:28.499"}
```

Without the Kafka tools: the `peek` operation of the "Apache Kafka" connector reads the same topic without consuming it.

**4. The portal sends back what the customer typed** (contract `identity.verify`)

```bash
curl -s -u "privacy.intake:$INTAKE_PW" -H 'Content-Type: application/json' \
  -X POST "$EBX/ebx-privacy/rest/v1/contract" \
  -d '{"jsonrpc":"2.0","id":2,"method":"identity.verify","params":{"request":"415","code":"<the 6 digits>"}}'
```

```json
{"jsonrpc": "2.0", "id": 2, "result": {"request": "415", "verified": true, "status": "VERIFIED"}}
```

A wrong code answers `{"verified": false, "status": "SENT", "attemptsLeft": 4}`; the fifth wrong one `LOCKED`.

**5. The office answers.** In the UI: the request's Follow-up tab → Open the task → "Save into the answer". The same over REST, as an
EBX administrator: `POST $EBX/ebx-privacy/rest/v1/requests/415/access-dossier?save=true` (without `save=true` the dossier
is only returned). Before step 4 it answers 409 `{"code": "IDENTITY_NOT_VERIFIED"}`.

| Answer | Meaning |
| --- | --- |
| 401 | no or wrong credentials |
| 403 | the account has none of the roles the call needs (PrivacyIntake for a channel; PrivacyOffice or PrivacyAgent also work) |
| 400 | unknown `type`, nothing that identifies the person, a date in the wrong format |
| JSON-RPC error `FORBIDDEN` / `INVALID_PARAMS` / `NOT_FOUND` | contract call refused, the message says why |
| 409 `IDENTITY_NOT_VERIFIED` | the dossier or the erasure waits for a verified identity |

The same calls in one command each: `tools/demo/portal.py access Sankey Danielle danielle.sankey@example.com`, then
`challenge <no.>`, `code <no.>`, `verify <no.> <code>`. After the demo, **Demo → Reset the demo** removes the requests the
portal sent (channel `portal`).

## Path 2 — Consents and marketing distribution

Message: a consent withdrawal reaches the marketing systems within a second, and no campaign goes to someone who is
not allowed to receive it.

1. Open **Consents**: each decision keeps the text accepted (version), the channel and the proof.
2. Withdraw a consent (unsubscribe link, through the contract `consent.record` with status WITHDRAWN). Read the
   Kafka topic `privacy.consent` at once: the message carries the domain's customer key, not an internal id.
3. Run the newsletter campaign with `consent.publishAudience`: only the customers who consented and are not
   restricted go out on `marketing.newsletter`. Show the excluded ones with their reason (`consent.audience`).
4. California: one customer sends the Global Privacy Control signal, the other a "Do Not Sell" request. Both leave
   the advertising partners' audience but still get the newsletter (opt-out model).
5. Same with "Limit the use of my sensitive personal information": the customer leaves the geolocated offers.

Point to stress: the marketing flow (Connectors) knows nothing about consent. ebx-privacy decides who goes out,
under each person's regulation: opt-in in Europe, opt-out in California.

## Path 3 — Erase, except what the law requires to keep

Message: the erasure reaches EBX's history, honours legal holds and goes on in the external systems, each followed
up to its acknowledgement.

1. What happened to "Alice Kycdemo" (requests of channel `TEST-KYC`): present in two domains (B2C record and KYC
   file), AML hold limited to the KYC domain, five years after the end of the relation. First erasure: decision
   PARTIAL, the B2C record erased with its history, the KYC file and the identity document kept, the answer quoting
   the hold. When the hold ended, the scheduled maintenance opened a follow-up request: decision FULL.
2. Live: the second KYC customer asks for erasure from the portal,
   `tools/demo/portal.py erase Shilkin "Grigory Vladimirovich" grigoryvladimirovich.shilkin.kyc@example.org`. Both of
   their records are found (the KYC file holds no e-mail, but the register already links it to the same person).
3. Open that request → Actions → **Erasure**: the plan shows each table, each field and its rule (emptied, masked,
   year only, token), and in orange what the hold keeps. **Erase**: decision PARTIAL.
4. External systems: on a request of the `external_systems_test` set, the Erasure service shows the follow-up per
   system at the top.

| System | Channel | What happens |
| --- | --- | --- |
| Salesforce CRM | Kafka | order on `privacy.erasure.orders`, acknowledgement read on `privacy.erasure.acks` (simulator `tools/demo/external_system_sim.py`) |
| Data warehouse | REST | the system reports through the contract `erasure.acknowledge` |
| Paper archive | manual | the archivist sets the order to "Done" in EBX |
| System not registered | — | the order waits, with the reason, until the system is registered |

Point to stress: whatever the channel, an order set to "Done" marks the person's reference ANONYMIZED in that
system (a rule of the EBX model).

## Path 4 — A data breach in eight countries

Message: the DPO enters the persons affected per country; EBX says who to notify, by when, and what is already late.

1. Open **Data breaches** › "Accès non autorisé à l'outil d'e-mailing" (unauthorised access to the e-mailing tool):
   tab Scope (8 countries, 22,990 persons), discovered ten hours ago, ordinary risk.
2. Actions › **Notification calendar**: one line per regulation, with the time left.

| Regulation | Authority | Deadline | Persons to inform |
| --- | --- | --- | --- |
| PIPL | CAC | immediately (already late) | yes |
| GDPR (France and Germany) | CNIL, one-stop shop | 72 h | if high risk |
| UK GDPR | ICO | 72 h | if high risk |
| PIPA | PIPC (1,500 persons, threshold 1,000) | 72 h | yes, 3 days |
| LGPD | ANPD | 3 business days | yes |
| CCPA | Attorney General (more than 500 residents) | no fixed deadline | yes, 30 days |
| FADP | FDPIC | only if high risk | if needed |

3. Raise the risk to "high", then "Compute the calendar": Switzerland is added, informing the persons becomes
   mandatory in Europe. The existing notifications are updated, no duplicate.
4. Record the UK notification (now, reference `ICO-IR-2026-55187`): "notified". Record China's without reasons: EBX
   refuses the save (GDPR art. 33(1)). With the reasons, it becomes "notified late".
5. Roles: as `privacy.auditor` the calendar shows without its compute button and every record is read only; as
   `privacy.agent` the breach tables do not show at all.

Point to stress: each country's rules are reference data (deadline, threshold, risk level), changed by the DPO
without development.

## Path 5 — Oversight

Message: the DPO sees at a glance what is waiting, and produces the record of processing at any time.

1. **Dashboard** (the perspective's default entry): open requests, overdue, due within 7 days, answered on time,
   average time to answer; breach notifications overdue; active holds; transfers without a safeguard (here, PIPL
   for the customer living in China).
2. **Record (art. 30)**: one printable sheet per activity, with purposes, legal bases, retention, categories and
   the safeguard of each transfer under each regulation.
3. What runs on its own every hour (Administration › Task scheduler, task `privacy|PrivacyMaintenance`): erasure
   orders sent and acknowledgements read, notifications marked late, holds at term (follow-up request), the
   requesters' identity purged from requests closed for 60 months.

End of the demo: **Demo → Reset the demo**, then `tools/demo/prepare.sh`.

Point to stress: everything these screens show is also offered by the calling contract (29 operations, MBean or
REST), usable by any business domain. Each operation and screen checks the caller's role (docs/SECURITY.md): the DPO's
office, the lawyer, customer service, the auditor (read only) and the channels' technical accounts.

## Expected questions and limits

| Question | Answer |
| --- | --- |
| Where are the persons' data stored? | In their business domains, not in ebx-privacy. The module keeps the register, the requests, consents, holds and the links to the records. |
| Does erasure reach the history? | Yes, through EBX's history anonymization API, closed dataspaces included (reopened then closed again). Snapshots are counted, not rewritten. |
| How is a new domain plugged in? | Service "Analyse the domain" (proposed classification of the fields), then validation by the DPO; the domain calls the contract at onboarding and at closure. |
| And a system outside EBX? | It is registered among the external systems with its channel (Kafka, REST or manual); its orders are followed up to the acknowledgement. |
| Who may do what? | Five roles (office, lawyer, customer service, auditor, channel), checked on the data (model permissions) and on every action (docs/SECURITY.md). |
| How do you know the requester is the person? | A channel that knows them says so; otherwise a one-time code goes to the address on file, or an agent confirms a document. Nothing is answered or erased before. |
| Are the legal rules hard-coded? | No: deadlines, thresholds, safeguards and authorities are reference data. The values loaded are a starting point to be checked by a lawyer. |

Limits to know before the demo:

- The register's texts (activities, purposes, categories, legal bases, countries, authorities, safeguards, regulations'
  rules) are held in French and English (`tools/seed/english.py`, run by `prepare.sh`): a French session or answer reads
  French, any other language reads English. German and Portuguese dossiers therefore show the register in English.
- Enumeration values (CONTROLLER, HIGH_RISK…) show as French or English labels everywhere, EBX's own forms and tables
  included (written in the DMA screen, `tools/model/enum_labels_dma.js`, checked by `tools/model/enum_codes.py --check`).
  Record labels (foreign keys, breadcrumbs, lists) follow the reader's language too. EBX's own tables still show the
  register's texts in the French column, the English text being its own column; a reference row added later without
  its English text has an empty English label until `tools/seed/english.py` is completed.
- The three control messages written in script show French and English side by side (a script message keeps its
  severity only through a message bundle, and bundles are refused on this instance).
- For Germany, only the federal authority (BfDI) is loaded, not the 16 Länder authorities.
- Salesforce is simulated; the Kafka flow is real. The identity code is published on Kafka: sending the e-mail itself
  is the mailing system's job.
