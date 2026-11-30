#!/usr/bin/env python3
"""The national data protection authorities of the EEA (lot 9, idempotent): the access dossier names the authority of
the person's country of residence, and the GDPR has no single "main" authority to fall back on.

  EBX_AUTHORIZATION='Basic …' eu_authorities.py

27 EU member states and Iceland, Liechtenstein, Norway. Germany: the federal commissioner (BfDI) is listed; a company's
own authority is the one of the Land of its seat (the 16 Länder authorities are not loaded). Also fills the websites the
reference data lacked for Brazil, South Korea and China. Names and addresses as published by the authorities and the
EDPB members list; to be reviewed by the DPO.
"""
import os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from sample_register import call, find, BASE  # noqa: E402

AUTHORITIES = [
    ('AT_DSB', 'AT', 'Österreichische Datenschutzbehörde', 'https://www.dsb.gv.at'),
    ('BE_APD', 'BE', 'Autorité de protection des données / Gegevensbeschermingsautoriteit', 'https://www.autoriteprotectiondonnees.be'),
    ('BG_CPDP', 'BG', 'Commission for Personal Data Protection (Комисия за защита на личните данни)', 'https://www.cpdp.bg'),
    ('HR_AZOP', 'HR', 'Agencija za zaštitu osobnih podataka', 'https://azop.hr'),
    ('CY_CPDP', 'CY', 'Commissioner for Personal Data Protection', 'https://www.dataprotection.gov.cy'),
    ('CZ_UOOU', 'CZ', 'Úřad pro ochranu osobních údajů', 'https://uoou.gov.cz'),
    ('DK_DT', 'DK', 'Datatilsynet', 'https://www.datatilsynet.dk'),
    ('EE_AKI', 'EE', 'Andmekaitse Inspektsioon', 'https://www.aki.ee'),
    ('FI_TSV', 'FI', 'Tietosuojavaltuutetun toimisto', 'https://tietosuoja.fi'),
    ('DE_BFDI', 'DE', 'Der Bundesbeauftragte für den Datenschutz und die Informationsfreiheit (BfDI)', 'https://www.bfdi.bund.de'),
    ('GR_HDPA', 'GR', 'Hellenic Data Protection Authority (Αρχή Προστασίας Δεδομένων Προσωπικού Χαρακτήρα)', 'https://www.dpa.gr'),
    ('HU_NAIH', 'HU', 'Nemzeti Adatvédelmi és Információszabadság Hatóság', 'https://naih.hu'),
    ('IE_DPC', 'IE', 'Data Protection Commission', 'https://www.dataprotection.ie'),
    ('IT_GPDP', 'IT', 'Garante per la protezione dei dati personali', 'https://www.garanteprivacy.it'),
    ('LV_DVI', 'LV', 'Datu valsts inspekcija', 'https://www.dvi.gov.lv'),
    ('LT_VDAI', 'LT', 'Valstybinė duomenų apsaugos inspekcija', 'https://vdai.lrv.lt'),
    ('LU_CNPD', 'LU', 'Commission nationale pour la protection des données', 'https://cnpd.public.lu'),
    ('MT_IDPC', 'MT', 'Information and Data Protection Commissioner', 'https://idpc.org.mt'),
    ('NL_AP', 'NL', 'Autoriteit Persoonsgegevens', 'https://www.autoriteitpersoonsgegevens.nl'),
    ('PL_UODO', 'PL', 'Urząd Ochrony Danych Osobowych', 'https://uodo.gov.pl'),
    ('PT_CNPD', 'PT', 'Comissão Nacional de Proteção de Dados', 'https://www.cnpd.pt'),
    ('RO_ANSPDCP', 'RO', 'Autoritatea Națională de Supraveghere a Prelucrării Datelor cu Caracter Personal', 'https://www.dataprotection.ro'),
    ('SK_UOOU', 'SK', 'Úrad na ochranu osobných údajov Slovenskej republiky', 'https://dataprotection.gov.sk'),
    ('SI_IP', 'SI', 'Informacijski pooblaščenec', 'https://www.ip-rs.si'),
    ('ES_AEPD', 'ES', 'Agencia Española de Protección de Datos', 'https://www.aepd.es'),
    ('SE_IMY', 'SE', 'Integritetsskyddsmyndigheten', 'https://www.imy.se'),
    ('IS_PV', 'IS', 'Persónuvernd', 'https://www.personuvernd.is'),
    ('LI_DSS', 'LI', 'Datenschutzstelle Liechtenstein', 'https://www.datenschutzstelle.li'),
    ('NO_DT', 'NO', 'Datatilsynet', 'https://www.datatilsynet.no'),
]
created = 0
for code, country, name, website in AUTHORITIES:
    if not find('SupervisoryAuthority', f"./code='{code}'"):
        call('POST', BASE + 'SupervisoryAuthority', {'rows': [{'content': {'code': {'content': code}, 'name': {'content': name},
              'country': {'content': country}, 'website': {'content': website}}}]})
        created += 1
for code, website in (('BR_ANPD', 'https://www.gov.br/anpd'), ('KR_PIPC', 'https://www.pipc.go.kr'), ('CN_CAC', 'https://www.cac.gov.cn')):
    call('PUT', BASE + f'SupervisoryAuthority/{code}', {'content': {'website': {'content': website}}})
print(f'{created} EEA authorities created ({len(AUTHORITIES)} listed); websites filled for BR, KR, CN')
