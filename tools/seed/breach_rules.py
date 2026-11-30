#!/usr/bin/env python3
"""Breach notification rules as data (lot 7, idempotent): what the notification calendar computes from.

  EBX_AUTHORIZATION='Basic …' breach_rules.py

Per regulation: the authority notified (when it is not the regulation's main one: the California Attorney General gets
the copy under Civ. Code 1798.82), the deadline in hours (0 = immediately) or business days, when the authority must be
notified (the risk reaches breachAuthorityRisk, OR the persons reach breachAuthorityThreshold), when the persons must be
informed, and within how many days. The text rules (breachAuthorityRule / breachSubjectsRule) stay the reference shown
to the DPO; these figures are a starting point to be reviewed by the DPO, not legal advice.
"""
import os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from sample_register import call, BASE  # noqa: E402

RULES = {
    # code: (breachAuthority, hours, business days, authority risk, threshold, persons risk, persons days)
    'GDPR': (None, 72, None, 'RISK', None, 'HIGH_RISK', None),
    'UK_GDPR': (None, 72, None, 'RISK', None, 'HIGH_RISK', None),
    'CH_FADP': (None, None, None, 'HIGH_RISK', None, 'HIGH_RISK', None),
    'CCPA': ('US_CA_AG', None, None, None, 501, 'ALWAYS', 30),
    'LGPD': (None, None, 3, 'RISK', None, 'RISK', None),
    'PIPA': (None, 72, None, 'HIGH_RISK', 1000, 'ALWAYS', 3),
    'PIPL': (None, 0, None, 'ALWAYS', None, 'ALWAYS', 0),
    'DPDP': (None, 72, None, 'ALWAYS', None, 'ALWAYS', 0),
    'APPI': (None, None, None, 'RISK', 1000, 'RISK', None),
    'SG_PDPA': (None, 72, None, 'HIGH_RISK', 500, 'HIGH_RISK', None),
    'QC_LAW25': (None, None, None, 'HIGH_RISK', None, 'HIGH_RISK', None),
    'PIPEDA': (None, None, None, 'HIGH_RISK', None, 'HIGH_RISK', None),
    'AU_PRIVACY': (None, None, None, 'HIGH_RISK', None, 'HIGH_RISK', None),
}
for code, (authority, hours, days, risk, threshold, subjects, subject_days) in RULES.items():
    call('PUT', BASE + f'Regulation/{code}', {'content': {k: {'content': v} for k, v in {
        'breachAuthority': authority, 'breachDeadlineHours': hours, 'breachDeadlineBusinessDays': days, 'breachAuthorityRisk': risk,
        'breachAuthorityThreshold': threshold, 'breachSubjectsRisk': subjects, 'breachSubjectsDays': subject_days}.items()}})
print(len(RULES), 'regulations: breach rules set')
