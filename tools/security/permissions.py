#!/usr/bin/env python3
"""Who sees and changes what in the PrivacyGovernance model (its permissions extension), then publishes it.

  EBX_AUTHORIZATION='Basic …' permissions.py

Model permissions apply to every dataset built on the publication. W = read-write, R = read only, H = hidden.

  administrator, PrivacyOffice   W everywhere
  PrivacyLegal                   R; W on requests, breaches, their scope and notifications, legal holds
  PrivacyAgent                   R; W on requests; breaches, their scope and notifications hidden
  PrivacyAuditor                 R everywhere, no create or delete
  PrivacyIntake, everyone else   H (a channel works through the contract only)
  identity checks                the address and the code (until sent), the code's hash and salt: hidden from every role
  identity verified at / how     read only for the lawyer and the agent (set by the code check or the office)

The value access default is written first for every profile: a profile first created by the table actions is hidden
(CLAUDE.md §6). Dataspace and dataset permissions (who may open Privacy at all) are set in the UI (CLAUDE.md §9).
The actions that write with all privileges (erasure, identification, breaches, contract) are guarded by PrivacyRoles.
"""
import json, os, subprocess, sys

M = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'model', 'mcp_call.py')
MODEL = 'PrivacyGovernance'
BREACH_TABLES = ['/root/DataBreach', '/root/BreachScope', '/root/BreachNotification']
# the identity checks' secrets: nobody but an administrator reads them (the code only lives until it is sent)
SECRETS = {f'/root/IdentityCheck/{f}': 'H' for f in ('recipient', 'code', 'codeHash', 'salt')}
# only the code check, a channel that verified the person, or the office's own confirmation sets it
VERIFIED = {f'/root/DataSubjectRequest/{f}': 'R' for f in ('identityVerifiedAt', 'identityVerifiedHow')}
PROFILES = {   # profile: (default access, {node: access}, table actions)
    'Badministrator': ('W', {}, dict(create_allowed='true', overwrite_allowed='true', occult_allowed='true', delete_allowed='true')),
    'RPrivacyOffice': ('W', dict(SECRETS), dict(create_allowed='true', overwrite_allowed='true', occult_allowed='true', delete_allowed='true')),
    'RPrivacyLegal': ('R', dict({t: 'W' for t in BREACH_TABLES + ['/root/DataSubjectRequest', '/root/LegalHold']}, **VERIFIED, **SECRETS),
                      dict(create_allowed='true', overwrite_allowed='false', occult_allowed='false', delete_allowed='false')),
    'RPrivacyAgent': ('R', dict({'/root/DataSubjectRequest': 'W'}, **{t: 'H' for t in BREACH_TABLES}, **VERIFIED, **SECRETS),
                      dict(create_allowed='true', overwrite_allowed='false', occult_allowed='false', delete_allowed='false')),
    'RPrivacyAuditor': ('R', dict(SECRETS), dict(create_allowed='false', overwrite_allowed='false', occult_allowed='false', delete_allowed='false')),
    'RPrivacyIntake': ('H', {}, dict(create_allowed='false', overwrite_allowed='false', occult_allowed='false', delete_allowed='false')),
    'Beveryone': ('H', {}, dict(create_allowed='false', overwrite_allowed='false', occult_allowed='false', delete_allowed='false')),
}


def op(operation, **arguments):
    answer = subprocess.run([sys.executable, '-I', M, 'data-model', 'execute_operation', json.dumps(
        {'data_model_name': MODEL, 'operation': operation, 'arguments_json': json.dumps(arguments)})], capture_output=True, text=True)
    if answer.returncode or '"refused":true' in answer.stdout or '"code": -' in answer.stdout:
        raise SystemExit(f'{operation} {arguments}: {answer.stdout[:400]} {answer.stderr[:200]}')


for profile, (default, specific, actions) in PROFILES.items():
    op('set_permission_value_access_default', profile=profile, access=default)
for profile, (default, specific, actions) in PROFILES.items():
    op('set_permission_table_default_actions', profile=profile, **actions)
    for node, access in specific.items():
        op('set_permission_value_access_specific', profile=profile, node_path=node, access=access)
published = subprocess.run([sys.executable, '-I', M, 'data-model', 'publish_data_model', json.dumps({'data_model_name': MODEL})],
                           capture_output=True, text=True).stdout
print(len(PROFILES), 'profiles written;', 'published' if '"published":true' in published else 'NOT published: ' + published[:300])
