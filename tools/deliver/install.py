#!/usr/bin/env python3
"""Installs ON EBX Privacy (ebx-privacy) on an ON EBX 6.3 instance, from this package. See LISEZMOI.md / README.md.

  python3 install.py --url http://host:8080 --user admin [steps…]

Steps, in this order (default: all): check, archive, workflow, flows, layouts, perspective, scheduler, verify.
The password is asked for, or read from EBX_PASSWORD; it is never written anywhere. Each step can be rerun alone: every
one of them is idempotent (the archive is imported with forceUpdateOnSameHash, the others update what exists).
"""
import argparse, base64, getpass, json, os, subprocess, sys, urllib.error, urllib.parse, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
INSTANCE = os.path.join(HERE, 'instance')
TOOLS = os.path.join(INSTANCE, 'tools')
# who sees the perspective (domain/properties/allowedProfiles, [all profiles] by default); a channel account has no screen
PERSPECTIVE_PROFILES = ['Badministrator', 'RPrivacyOffice', 'RPrivacyLegal', 'RPrivacyAgent', 'RPrivacyAuditor']
STEPS = ['check','archive', 'workflow', 'flows', 'layouts', 'perspective', 'scheduler', 'verify']
REFERENCE = {'Regulation': 13, 'RegulationRight': 1, 'RegulationArticle': 2000, 'LegalBasis': 1, 'Country': 50,
             'SupervisoryAuthority': 30, 'TransferSafeguard': 1, 'PersonalDataCategory': 1, 'DataSubjectCategory': 1}


class Ebx:
    def __init__(self, url, user, password):
        self.url = url.rstrip('/')
        self.auth = 'Basic ' + base64.b64encode(f'{user}:{password}'.encode()).decode()

    def call(self, method, path, body=None, ctype='application/json', timeout=900):
        data = body if isinstance(body, (bytes, type(None))) else json.dumps(body).encode()
        request = urllib.request.Request(self.url + path, data=data, method=method)
        request.add_header('Authorization', self.auth)
        request.add_header('Accept', 'application/json')
        if data is not None:
            request.add_header('Content-Type', ctype)
        try:
            with urllib.request.urlopen(request, timeout=timeout) as response:
                text = response.read().decode('utf-8', 'replace')
                return response.status, (json.loads(text) if text.strip().startswith(('{', '[')) else text)
        except urllib.error.HTTPError as e:
            return e.code, e.read().decode('utf-8', 'replace')[:1500]
        except urllib.error.URLError as e:
            return 0, str(e.reason)

    def tool(self, endpoint, name, arguments):
        """tools/call on an MCP endpoint (EBX's /ebx-assistant/mcp/v1/<server> or a module's /rest/mcp); answers the text."""
        code, answer = self.call('POST', endpoint, {'jsonrpc': '2.0', 'id': 1, 'method': 'tools/call',
                                                    'params': {'name': name, 'arguments': arguments}})
        if code != 200 or not isinstance(answer, dict):
            raise RuntimeError(f'{name}: HTTP {code} {answer}')
        if 'error' in answer:
            raise RuntimeError(f'{name}: {answer["error"]}')
        return ''.join(p.get('text', '') for p in answer['result'].get('content', []))

    def tools(self, endpoint):
        code, answer = self.call('POST', endpoint, {'jsonrpc': '2.0', 'id': 1, 'method': 'tools/list', 'params': {}})
        return len(answer['result']['tools']) if code == 200 and isinstance(answer, dict) and 'result' in answer else -code

    def script(self, name, *args):
        env = dict(os.environ, EBX_URL=self.url, EBX_AUTHORIZATION=self.auth)
        return subprocess.run([sys.executable, '-I', os.path.join(TOOLS, name), *args], env=env, capture_output=True, text=True)


def say(ok, text):
    print(('  ok   ' if ok else '  FAIL ') + text)
    return ok


def check(ebx):
    print('check')
    good = True
    code, _ = ebx.call('GET', '/ebx-dataservices/rest/staging/v1/domains')
    good &= say(code == 200, f'Data Services and Staging answer as an administrator (HTTP {code})')
    code, answer = ebx.call('POST', '/ebx-privacy/rest/v1/contract', {'jsonrpc': '2.0', 'id': 1, 'method': 'contract.describe', 'params': {}})
    good &= say(code == 200, f'module ebx-privacy deployed (/ebx-privacy, HTTP {code})')
    for server, need in (('data-model', True), ('workflow-modeling', True)):
        n = ebx.tools(f'/ebx-assistant/mcp/v1/{server}')
        good &= say(n > 0 or not need, f'MCP server {server}: {n} tools' + ('' if n > 0 else ' (open it to administrators: Administration > MCP servers)'))
    for module, endpoint, need in (('ebx-connectors', '/ebx-connectors/rest/mcp', True), ('ebx-layout-designer', '/ebx-layout-designer/rest/mcp', True),
                                   ('ebx-perspective-admin', '/ebx-perspective-admin/rest/mcp', False)):
        n = ebx.tools(endpoint)
        ok = n > 0
        if need:
            good &= say(ok, f'module {module}: {n} tools')
        else:
            say(True, f'module {module}: {n} tools' + ('' if ok else ' (absent: the perspective step will be skipped)'))
    return good


def archive(ebx):
    """Imports the Staging archive. On an empty instance the first pass imports the model's publication before the two
    script libraries its triggers import ("Library 'Privacy.lib.subjects' is not published or does not exist"), and the
    dataset and tables fail after it: a second pass, the libraries now published, imports them. Only the last pass
    counts."""
    print('archive')
    data = open(os.path.join(INSTANCE, 'privacy-staging.zip'), 'rb').read()
    for attempt in (1, 2):
        code, report = ebx.call('POST', '/ebx-dataservices/rest/staging/v1/archives?forceUpdateOnSameHash=true', data, 'application/octet-stream')
        if code != 200 or not isinstance(report, dict):
            return say(False, f'import: HTTP {code} {report}')
        items = report.get('reportItems') or []
        failed = [i for i in items if i.get('status') not in ('SUCCESS', 'IGNORED')]
        if not failed:
            return say(True, f'{len(items)} components imported' + (' (second pass)' if attempt == 2 else ''))
        print(f'         pass {attempt}: {len(failed)} of {len(items)} components failed'
              + (', importing again' if attempt == 1 else ''))
    for i in failed:
        text = ' '.join(m.get('content', '') for m in i.get('messages') or [])
        print(f'         {i.get("name")}: {i.get("status")} {text[:200]}')
    return say(False, f'{len(failed)} components failed (see ebxLog/kernel.log)')


def workflow(ebx):
    print('workflow')
    endpoint = '/ebx-assistant/mcp/v1/workflow-modeling'
    model = json.load(open(os.path.join(INSTANCE, 'PrivacyRequest.json')))
    ebx.tool(endpoint, 'workflow_model_import', {'modelName': 'PrivacyRequest', 'modelMap': model})
    say(True, 'model PrivacyRequest imported')
    labels = ebx.script('step_labels.py')
    if not say(labels.returncode == 0, 'step labels in French and English'):
        print(labels.stdout[-500:], labels.stderr[-500:])
    for mode in ('NEW', 'UPDATE'):
        answer = ebx.tool(endpoint, 'workflow_publication_publish', {'modelName': 'PrivacyRequest', 'publicationName': 'PrivacyRequest',
                                                                     'publicationMode': mode})
        if '"success":true' in answer.replace(' ', ''):
            return say(True, f'publication PrivacyRequest ({mode})')
    return say(False, f'publication refused: {answer[:400]}')


def flows(ebx):
    print('flows')
    config = open(os.path.join(INSTANCE, 'connectors-privacy.json')).read()
    answer = ebx.tool('/ebx-connectors/rest/mcp', 'connectors_config_import', {'config': config})
    try:
        error = json.loads(answer).get('error')
    except (ValueError, AttributeError):
        error = answer
    if error:
        return say(False, f'Kafka connector and Privacy flows refused by Connectors: {str(error)[:400]}')
    say(True, f'Kafka connector and four Privacy flows imported: {answer[:300]}')
    print('         Set the Kafka connector\'s address (baseUrl) to this site\'s broker in the Connectors screens.')
    return True


def layouts(ebx):
    print('layouts')
    result = ebx.script('apply.py', '--put')
    print('\n'.join('         ' + l for l in result.stdout.strip().splitlines()[-16:]))
    return say(result.returncode == 0, 'record forms saved in the Layout Designer')


def perspective(ebx):
    print('perspective')
    endpoint = '/ebx-perspective-admin/rest/mcp'
    if ebx.tools(endpoint) <= 0:
        return say(True, 'ebx-perspective-admin absent: perspective skipped (create it by hand, see LISEZMOI.md)')
    code, _ = ebx.call('GET', '/ebx-dataservices/rest/data/v1/Bebx-manager/DataPrivacy/domain/properties/activated')
    if code == 200:
        return say(True, 'perspective DataPrivacy already there: left as it is')
    # the KYC section only where the demo's KYC domain exists (dataset Kyc), never a menu entry on a missing dataset
    kyc, _ = ebx.call('GET', '/ebx-dataservices/rest/data/v1/BKyc/Kyc/root/KycFile:count')
    items = json.loads(ebx.script('perspective.py', *([] if kyc == 200 else ['--without-kyc'])).stdout)
    ebx.tool(endpoint, 'perspective_create', {'key': 'DataPrivacy', 'labelEn': 'Data privacy', 'labelFr': 'Protection des données',
                                             'logoUrl': '/ebx-privacy/www/logo-privacy.svg', 'items': items})
    code, page = ebx.call('GET', '/ebx-dataservices/rest/data/v1/Bebx-manager/DataPrivacy/domain/menuItem?pageSize=200&includeSelector=false')
    dashboard = next((r['content']['id']['content'] for r in page.get('rows', [])
                      if 'PrivacyDashboard' in json.dumps(r['content'].get('action'))), None) if isinstance(page, dict) else None
    properties = {'allowedProfiles': {'content': [{'content': p} for p in PERSPECTIVE_PROFILES]}}
    if dashboard is not None:
        properties['defaultSelection'] = {'content': str(dashboard)}
    code, answer = ebx.call('PUT', '/ebx-dataservices/rest/data/v1/Bebx-manager/DataPrivacy/domain/properties', {'content': properties})
    if code != 204:
        return say(False, f'perspective DataPrivacy created, but its profiles were refused: HTTP {code} {answer}')
    return say(True, 'perspective DataPrivacy created for administrators and the four privacy roles'
               + (', the dashboard as default entry' if dashboard else ''))


def scheduler(ebx):
    print('scheduler')
    result = ebx.script('register.py')
    print('\n'.join('         ' + l for l in result.stdout.strip().splitlines()[-4:]))
    return say(result.returncode == 0, 'maintenance task registered (hourly)')


def verify(ebx):
    print('verify')
    good = True
    for table, minimum in REFERENCE.items():
        code, page = ebx.call('GET', f'/ebx-dataservices/rest/data/v1/BPrivacy/Privacy/root/{table}?pageSize=10000&includeContent=false')
        count = len(page.get('rows', [])) if isinstance(page, dict) else 0
        good &= say(count >= minimum, f'{table}: {count} rows')
    code, _ = ebx.call('GET', '/ebx-dataservices/rest/workflow/v1/publications/PrivacyRequest/workflows?pageSize=3')
    good &= say(code == 200, f'workflow publication PrivacyRequest answers (HTTP {code})')
    code, answer = ebx.call('POST', '/ebx-privacy/rest/v1/contract', {'jsonrpc': '2.0', 'id': 1, 'method': 'contract.describe', 'params': {}})
    version = (answer.get('result') or {}).get('version') if isinstance(answer, dict) else None
    good &= say(bool(code == 200 and version), f'contract ebx-privacy.domains {version}')
    code, report = ebx.call('GET', '/ebx-dataservices/rest/data/v1/BPrivacy/Privacy?includeValidation=true', timeout=900)
    errors = [v for v in (report.get('validation') or [])] if isinstance(report, dict) else []
    say(True, f'dataset validation: {len(errors)} message(s)' + ('' if not errors else ': ' + '; '.join((v.get("message") or '')[:80] for v in errors[:3])))
    return good


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--url', default='http://localhost:8080')
    parser.add_argument('--user', default='admin')
    parser.add_argument('steps', nargs='*', help=' '.join(STEPS))
    args = parser.parse_args()
    unknown = [s for s in args.steps if s not in STEPS]
    if unknown:
        parser.error(f'unknown step(s): {unknown}')
    password = os.environ.get('EBX_PASSWORD') or getpass.getpass(f'Password of {args.user}: ')
    ebx = Ebx(args.url, args.user, password)
    steps = args.steps or STEPS
    for step in STEPS:
        if step in steps and not globals()[step](ebx):
            sys.exit(f'Step "{step}" failed: fix it, then rerun: install.py {" ".join(s for s in STEPS[STEPS.index(step):] if s in steps)}')
    print('done')


if __name__ == '__main__':
    main()
