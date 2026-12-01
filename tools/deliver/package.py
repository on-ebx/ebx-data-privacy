#!/usr/bin/env python3
"""Builds the delivery package of ebx-privacy from the source instance: dist/ebx-privacy-<version>/.

  EBX_AUTHORIZATION='Basic …' EBX_LIB_DIR=<server>/lib package.py [--with-register]

  module/ebx-privacy.war            the module, compiled against EBX_LIB_DIR (Java 17 bytecode)
  instance/privacy-staging.zip      roles, model + publication, dataspace and dataset Privacy, reference tables, scripts (compose.py)
  instance/PrivacyRequest.json      the workflow model, as workflow_model_get returns it (Staging cannot carry it)
  instance/connectors-privacy.json  the Kafka connector and the four Privacy flows (connectors_config_export, filtered)
  instance/tools/                   the install-time scripts install.py runs (step labels, perspective, scheduler, layouts)
                                    and the Layout Designer record forms (*.json, read by apply.py from its own folder)
  install.py, LISEZMOI.md, README.md
Nothing secret goes in: no password, no connector secret (Connectors never exports them), no person or request.
"""
import json, os, re, shutil, subprocess, sys, urllib.request, zipfile

REPO = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..'))
HOST = os.environ.get('EBX_URL', 'http://localhost:8080')
FLOWS = ['Privacy: consent decisions -> Kafka', 'Privacy: erasure orders -> Kafka', 'Privacy: erasure acknowledgements <- Kafka',
         'Privacy: identity codes -> Kafka']
TOOLS = ['tools/workflow/step_labels.py', 'tools/perspective/perspective.py', 'tools/scheduler/register.py', 'tools/layouts/apply.py',
         'tools/seed/english.py']


def mcp(url, tool, arguments):
    body = json.dumps({'jsonrpc': '2.0', 'id': 1, 'method': 'tools/call', 'params': {'name': tool, 'arguments': arguments}}).encode()
    request = urllib.request.Request(url, data=body, method='POST')
    request.add_header('Authorization', os.environ['EBX_AUTHORIZATION'])
    request.add_header('Content-Type', 'application/json')
    request.add_header('Accept', 'application/json, text/event-stream')
    text = urllib.request.urlopen(request, timeout=600).read().decode()
    if text.lstrip().startswith(('event:', 'data:')):
        text = ''.join(line[5:].strip() for line in text.splitlines() if line.startswith('data:'))
    answer = json.loads(text)
    if 'error' in answer:
        sys.exit(f'{tool}: {answer["error"]}')
    return ''.join(p.get('text', '') for p in answer['result'].get('content', []))


def war(out):
    classes = os.path.join(out, '.classes')
    subprocess.run([os.path.join(REPO, 'build.sh'), classes], check=True, capture_output=True)
    webapp = os.path.join(REPO, 'ebx-privacy', 'src', 'main', 'webapp')
    target = os.path.join(out, 'module', 'ebx-privacy.war')
    os.makedirs(os.path.dirname(target), exist_ok=True)
    with zipfile.ZipFile(target, 'w', zipfile.ZIP_DEFLATED) as z:
        for base, prefix in ((webapp, ''), (classes, 'WEB-INF/classes/')):
            for root, _, files in os.walk(base):
                for f in files:
                    path = os.path.join(root, f)
                    z.write(path, prefix + os.path.relpath(path, base))
    shutil.rmtree(classes)
    return target


def main():
    version = open(os.path.join(REPO, 'VERSION')).read().strip()
    out = os.path.join(REPO, 'dist', f'ebx-privacy-{version}')
    shutil.rmtree(out, ignore_errors=True)
    instance = os.path.join(out, 'instance')
    os.makedirs(os.path.join(instance, 'tools'))
    print('war', war(out))

    args = [sys.executable, '-I', os.path.join(REPO, 'tools', 'deliver', 'compose.py'), os.path.join(instance, 'privacy-staging.zip')]
    subprocess.run(args + (['--with-register'] if '--with-register' in sys.argv else []), check=True)

    model = mcp(HOST + '/ebx-assistant/mcp/v1/workflow-modeling', 'workflow_model_get', {'modelName': 'PrivacyRequest'})
    document = json.loads(model)
    json.dump(document.get('data', document), open(os.path.join(instance, 'PrivacyRequest.json'), 'w'), ensure_ascii=False, indent=1)

    config = json.loads(mcp(HOST + '/ebx-connectors/rest/mcp', 'connectors_config_export', {'connector': 'Kafka'}))
    config['mappings'] = [m for m in config['mappings'] if m.get('label') in FLOWS]
    # Connectors refuses a ${placeholder} outside a string literal in a key predicate (KEY_PREDICATE_PLACEHOLDER_UNQUOTED);
    # a quoted value is compared with the field's type, so ./id='${execution}' finds the integer key as ./id=${execution} did.
    for m in config['mappings']:
        if m.get('keyPredicate'):
            m['keyPredicate'] = re.sub(r"(?<!')(\$\{[A-Za-z0-9_.]+\})(?!')", r"'\1'", m['keyPredicate'])
    missing = set(FLOWS) - {m['label'] for m in config['mappings']}
    if missing:
        sys.exit(f'flows not found: {missing}')
    json.dump(config, open(os.path.join(instance, 'connectors-privacy.json'), 'w'), ensure_ascii=False, indent=1)

    for f in sorted(os.listdir(os.path.join(REPO, 'tools', 'layouts'))):
        if f.endswith('.json'):
            shutil.copy(os.path.join(REPO, 'tools', 'layouts', f), os.path.join(instance, 'tools', f))
    for t in TOOLS:
        dest = os.path.join(instance, 'tools', os.path.basename(t))
        os.makedirs(os.path.dirname(dest), exist_ok=True)
        shutil.copy(os.path.join(REPO, t), dest)
    for f in ('install.py', 'LISEZMOI.md', 'README.md'):
        shutil.copy(os.path.join(REPO, 'tools', 'deliver', f), os.path.join(out, f))
    shutil.make_archive(out, 'zip', os.path.dirname(out), os.path.basename(out))
    print(f'package: {out} (+ .zip), {len(config["mappings"])} flows')


if __name__ == '__main__':
    main()
