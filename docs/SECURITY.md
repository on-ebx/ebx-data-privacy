# Roles and permissions

Five roles of the EBX directory (`tools/security/test_users.py` creates them, with one test account each):

| Role | Who | Data (model permissions) | Actions (PrivacyRoles) |
| --- | --- | --- | --- |
| PrivacyOffice | the DPO's office | everything, read-write | everything |
| PrivacyLegal | the lawyer | read; writes requests, breaches (scope, notifications), legal holds | access dossier, breaches (compute, notify), reports |
| PrivacyAgent | customer service | read; writes requests; breaches hidden | identify the person, access dossier, open a request |
| PrivacyAuditor | audit | read only, no create or delete | reports, breach calendar (read) |
| PrivacyIntake | a channel's technical account (portal, CRM) | nothing directly | the domains' operations of the contract, open a request |

An EBX administrator may do everything. Anyone else sees nothing.

## Three layers

1. **Dataspace `Privacy`** — who may open it at all. UI only (Dataspace › Actions › Permissions): the owner, PrivacyOffice,
   PrivacyLegal and PrivacyAgent in write (no child dataspace, merge, archive, close or dataset creation for the last
   two), PrivacyAuditor read-only. PrivacyIntake has no row: a channel never opens the dataspace.
2. **Data model `PrivacyGovernance`** — table by table, for every dataset of the publication:
   `tools/security/permissions.py` (writes the permissions extension and publishes). The default access of every profile
   is written first: a profile first created by the table actions is hidden.
3. **Actions** — the services, the contract's operations and the intake endpoint check
   `com.on.ebx.privacy.PrivacyRoles` (one capability per action) before they write with all privileges.

## Proof of identity before answering

An access dossier is not saved into the answer, and an erasure is not carried out, until the request's identity is
verified (`IdentityChecks.requireVerified`: 409 `IDENTITY_NOT_VERIFIED` over REST, a warning and no button on the
screens). Three ways to verify it:

| Way | Who | What is kept |
| --- | --- | --- |
| The channel already knew the person (logged-in customer) | `request.open` with `identityVerified: true` | the time of receipt |
| A one-time code by e-mail | the channel: `identity.challenge`, then `identity.verify` with what the person typed | "Code sent by e-mail to j***@…" and the check |
| Another proof (document seen, appointment) | PrivacyOffice or PrivacyAgent: `identity.confirm {request, how}` | who confirmed, and how |

The code goes to the address held in the person's **own domain record**, never to the one given with the request, through
the Connectors flow `Privacy: identity codes -> Kafka` (topic `privacy.identity.codes`, read by the mailing system). It
lives 30 minutes (`-Debx.privacy.identity.codeMinutes`), allows 5 wrong tries, and a request gets at most 5 codes. The
`IdentityCheck` row holds the code and the address only until the flow has published them; then only a salted PBKDF2
hash remains, hidden from every role (administrator excepted), and dropped once the check ends. "Identity verified at /
how" are read only for the lawyer and the agent. Withdrawing a consent, opting out of sale and limiting sensitive data
disclose and change nothing: they need no proof. `tools/test/identity_test.py` checks all of it.

## Commands

```
EBX_AUTHORIZATION='Basic …' tools/security/test_users.py     # roles + test accounts (passwords in tools/security/.test-users.json, git-ignored)
EBX_AUTHORIZATION='Basic …' tools/security/permissions.py    # model permissions, then publication
EBX_AUTHORIZATION='Basic …' tools/test/roles_test.py         # what each account reads, writes and may call
```

The test accounts' passwords are drawn at random on the first run and stored hashed in the directory
(`DirectoryDefault.hashPassword`, computed by `tools/security/HashPassword.java` against the server's jars).
