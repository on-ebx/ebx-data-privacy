#!/usr/bin/env python3
"""Record label of each PrivacyGovernance table (osd:table/defaultLabel), as `execute_operation set_default_label` arguments."""
import json
LABELS = {
    'Regulation': '${./name}', 'RegulationRight': '${./regulation} ${./rightType}', 'RegulationArticle': '${./label}',
    'LegalBasis': '${./label}', 'PersonalDataCategory': '${./label}', 'DataSubjectCategory': '${./label}', 'Country': '${./name}',
    'CountryRegulation': '${./country} ${./regulation}', 'SupervisoryAuthority': '${./name}', 'TransferSafeguard': '${./label}',
    'RegisteredDomain': '${./label}', 'RegisteredTable': '${./tablePath}', 'ProcessingActivity': '${./name}', 'Purpose': '${./label}',
    'Transfer': '${./recipient}', 'TransferBasis': '${./regulation} ${./safeguard}', 'PersonalDataField': '${./fieldPath}', 'DataSubject': '${./domain} ${./goldenKey}',
    'SystemReference': '${./system} ${./externalKey}', 'ConsentText': '${./version} ${./locale}', 'ExternalSystem': '${./label}', 'Consent': '${./purpose} ${./status}',
    'DataSubjectRequest': '${./requestType} ${./receivedAt}', 'RequestExecution': '${./action} ${./status}',
    'LegalHold': '${./reason} ${./endDate}', 'DataBreach': '${./title} ${./discoveredAt}',
    'BreachNotification': '${./regulation} ${./notificationType}', 'BreachScope': '${./country} ${./persons}',
    'SubjectPresence': '${./domain} ${./recordKey}', 'MatchCandidate': '${./recordLabel} ${./confidence}',
    'IdentityCheck': '${./method} ${./status} ${./sentToMasked}',
}
# English record label of the tables whose label reads a French text: the same pattern on the English twin (model.py
# TRANSLATED). Written in the DMA screen (table › Advanced properties › Default label › localized label, en-US = this,
# fr-FR = LABELS), the data-model MCP server having no operation for it on 6.3.0-rc4; done 2026-10-24. Labels built on
# a foreign key or an enumeration follow the reader's language by themselves.
ENGLISH = {
    'Regulation': '${./nameEn}', 'LegalBasis': '${./labelEn}', 'PersonalDataCategory': '${./labelEn}',
    'DataSubjectCategory': '${./labelEn}', 'Country': '${./nameEn}', 'SupervisoryAuthority': '${./nameEn}',
    'TransferSafeguard': '${./labelEn}', 'RegisteredDomain': '${./labelEn}', 'ExternalSystem': '${./labelEn}',
    'ProcessingActivity': '${./nameEn}', 'Purpose': '${./labelEn}', 'Transfer': '${./recipientEn}',
}
if __name__ == '__main__':
    for table, label in LABELS.items():
        print(json.dumps({'data_model_name': 'PrivacyGovernance', 'operation': 'set_default_label',
                          'arguments_json': json.dumps({'element_path': '/root/' + table, 'label': label})}))
