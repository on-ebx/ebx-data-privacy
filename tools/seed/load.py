#!/usr/bin/env python3
"""Loads the reference data of PrivacyGovernance into dataspace Privacy, dataset Privacy, over Data Services.

  EBX_AUTHORIZATION='Basic …' load.py <articles.json> [<articles.json> …]

Idempotent: a row whose natural key already exists is skipped, never rewritten. Order follows the foreign keys:
countries → authorities → regulations → articles (article, paragraph, point) → rights, legal bases, safeguards →
countries × regulations → categories. A referenced article code that does not exist is reported, the row is
loaded without it.
The articles arrive in one language each; tools/seed/articles_bilingual.py then puts French in the fields and English in
the twins (GDPR French from tools/seed/eurlex.py, FADP English from fedlex.py on the /en page).
"""
import json, os, sys, urllib.error, urllib.parse, urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import reference as R

BASE = os.environ.get('EBX_URL', 'http://localhost:8080') + '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/'
AUTH = os.environ['EBX_AUTHORIZATION']
missing = []


def call(method, url, body=None):
    request = urllib.request.Request(url, data=json.dumps(body).encode() if body is not None else None, method=method)
    request.add_header('Authorization', AUTH)
    request.add_header('Accept', 'application/json')
    if body is not None:
        request.add_header('Content-Type', 'application/json')
    try:
        with urllib.request.urlopen(request, timeout=600) as response:
            text = response.read().decode('utf-8')
            return json.loads(text) if text.strip() else None
    except urllib.error.HTTPError as e:
        raise SystemExit(f'{method} {url} -> {e.code} {e.read().decode("utf-8", "replace")[:1500]}')


def rows(table, predicate=None):
    url = BASE + table + '?pageSize=10000' + ('&filter=' + urllib.parse.quote(predicate) if predicate else '')
    out = []
    while url:
        page = call('GET', url)
        out.extend(r['content'] for r in page['rows'])
        url = (page.get('pagination') or {}).get('nextPage')
    return out


def value(content, field):
    v = (content.get(field) or {}).get('content')
    return str(v) if v is not None else None


def insert(table, records):
    for i in range(0, len(records), 500):
        call('POST', BASE + table, {'rows': [{'content': {k: wrap(v) for k, v in r.items() if v is not None}}
                                             for r in records[i:i + 500]]})
    print(f'{table}: {len(records)} inserted')


def wrap(v):
    if isinstance(v, list):
        return {'content': [{'content': x} for x in v]}
    return {'content': v}


def load_missing(table, key_fields, records):
    existing = {tuple(value(c, f) for f in key_fields) for c in rows(table)}
    todo = [r for r in records if tuple(None if r.get(f) is None else str(r[f]) for f in key_fields) not in existing]
    if todo:
        insert(table, todo)
    else:
        print(f'{table}: nothing to insert')


def sync_multi(table, key_field, field, wanted):
    """Sets a multi-valued field of existing rows to the wanted list when it differs (reference attributes kept in step)."""
    changed = 0
    for content in rows(table):
        key = value(content, key_field)
        if key not in wanted:
            continue
        current = [v.get('content') for v in ((content.get(field) or {}).get('content') or [])]
        if current != wanted[key]:
            call('PUT', BASE + table + '/' + urllib.parse.quote(key), {'content': {field: wrap(wanted[key])}})
            changed += 1
    print(f'{table}.{field}: {changed} updated')


def article_ids():
    return {(value(c, 'regulation'), value(c, 'code')): value(c, 'id') for c in rows('RegulationArticle')}


def article(ids, regulation, code, where):
    if code is None:
        return None
    found = ids.get((regulation, code))
    if found is None:
        missing.append(f'{where}: {regulation} {code}')
    return found


def main(article_files):
    countries = [{'code': c, 'name': n, 'eea': True} for c, n in R.EEA] + \
                [{'code': c, 'name': n, 'eea': False} for c, n in R.OTHER_COUNTRIES]
    load_missing('Country', ['code'], countries)
    load_missing('Country', ['code'], [{'code': c, 'name': n, 'parent': p, 'eea': False} for c, n, p in R.REGIONS])
    load_missing('SupervisoryAuthority', ['code'],
                 [{'code': c, 'name': n, 'country': k, 'website': w} for c, n, k, w in R.AUTHORITIES])
    load_missing('Regulation', ['code'], [
        {'code': c, 'name': n, 'zone': z, 'inForceSince': d, 'authority': a, 'breachDeadlineHours': h,
         'breachAuthorityRule': ra, 'breachSubjectsRule': rs, 'parentalConsentAge': age, 'notes': notes}
        for c, n, z, d, a, h, ra, rs, age, notes in R.REGULATIONS])

    articles = [a for f in article_files for a in json.load(open(f))]
    for level in range(3):   # article, paragraph, point: a parent always exists before its children
        ids = article_ids()
        batch = [a for a in articles if a['code'].count('(') == level]
        load_missing('RegulationArticle', ['regulation', 'code'], [
            {'regulation': a['regulation'], 'code': a['code'], 'label': a['label'][:300], 'text': a['text'],
             'parent': ids.get((a['regulation'], a['parentCode'])) if a['parentCode'] else None,
             'sortOrder': a['sortOrder'], 'sourceUrl': a['sourceUrl']} for a in batch])

    ids = article_ids()
    load_missing('RegulationRight', ['regulation', 'rightType'], [
        {'regulation': g, 'rightType': r, 'deadlineValue': v, 'deadlineUnit': u, 'clockStart': s, 'clockCanBePaused': p,
         'extensionValue': ev, 'extensionUnit': eu, 'article': article(ids, g, a, 'right ' + r)}
        for g, r, v, u, s, p, ev, eu, a in R.RIGHTS])
    load_missing('LegalBasis', ['regulation', 'code'], [
        {'regulation': g, 'code': c, 'label': l, 'article': article(ids, g, a, 'legal basis ' + c)} for g, c, l, a in R.LEGAL_BASES])
    load_missing('TransferSafeguard', ['regulation', 'code'], [
        {'regulation': g, 'code': c, 'label': l, 'article': article(ids, g, a, 'safeguard ' + c)} for g, c, l, a in R.SAFEGUARDS])
    load_missing('CountryRegulation', ['country', 'regulation'],
                 [{'country': c, 'regulation': g, 'appliesOnResidence': True, 'adequacy': False} for c, g in R.RESIDENCE]
                 + [{'country': c, 'regulation': 'GDPR', 'appliesOnResidence': False, 'adequacy': True, 'transferNote': n}
                    for c, n in R.GDPR_ADEQUACY])
    load_missing('PersonalDataCategory', ['code'],
                 [{'code': c, 'label': l, 'sensitive': s, 'criminal': k} for c, l, s, k in R.DATA_CATEGORIES])
    sync_multi('PersonalDataCategory', 'code', 'catalogTags', R.CATEGORY_TAGS)
    load_missing('DataSubjectCategory', ['code'], [{'code': c, 'label': l, 'minor': m} for c, l, m in R.SUBJECT_CATEGORIES])
    if missing:
        print('ARTICLE CODES NOT FOUND:\n  ' + '\n  '.join(missing))


if __name__ == '__main__':
    main(sys.argv[1:])
