#!/usr/bin/env python3
"""Saves (and optionally publishes) an EBX script from a source file of scripts/, through the scripting MCP server.

  EBX_AUTHORIZATION='Basic …' script_tool.py <ide path> <source file> [--publish] [--label-en …] [--label-fr …] [--params '[…]']

Reads the current revision, saves the source (documentation passed for a standalone script, metadata replace
confirmed for a data-model script), prints the validation report; with --publish publishes the script (a standalone
one; a data-model script goes live with publish_data_model) and checks the published source equals the file.
"""
import argparse, html, json, os, re, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))


def clean(text):
    """get_script wraps every label in <user_input>; sent back as is, the wrapper is stored escaped and piles up."""
    while text is not None:
        unwrapped = re.sub(r'^\s*<user_input>(.*)</user_input>\s*$', r'\1', html.unescape(text), flags=re.S)
        if unwrapped == text:
            return text
        text = unwrapped
    return text


def mcp(tool, arguments):
    out = subprocess.run([sys.executable, '-I', os.path.join(HERE, 'mcp_call.py'), 'scripting', tool, json.dumps(arguments)],
                         capture_output=True, text=True)
    if out.returncode:
        raise SystemExit(out.stdout + out.stderr)
    return json.loads(out.stdout)


parser = argparse.ArgumentParser()
parser.add_argument('path')
parser.add_argument('source')
parser.add_argument('--publish', action='store_true')
parser.add_argument('--label-en')
parser.add_argument('--label-fr')
parser.add_argument('--params', help='JSON list of {name,type,isInput,isOutput} (a workflow script); default: the current ones')
args = parser.parse_args()
source = open(args.source, encoding='utf-8').read()
current = mcp('get_script', {'scriptIdePath': args.path, 'includeSource': False})
if not current.get('success'):
    raise SystemExit(json.dumps(current)[:600])
update = {'scriptIdePath': args.path, 'revisionId': current['data']['revisionId'], 'source': source}
# an update without parameters wipes the declared ones (workflow scripts): always pass them back
params = json.loads(args.params) if args.params else current['data'].get('parameters')
if params:
    update['parameters'] = params
if args.path.startswith('data-model/'):
    update['confirmReplaceMetadata'] = True
else:
    update['documentation'] = [d for d in ({'locale': 'en-US', 'label': args.label_en} if args.label_en else None,
                                           {'locale': 'fr-FR', 'label': args.label_fr} if args.label_fr else None) if d] \
        or [{k: clean(v) if k in ('label', 'description') else v for k, v in d.items()} for d in current['data'].get('documentation') or []]
saved = mcp('update_script', update)
validation = (saved.get('data') or {}).get('validation') or {}
print(args.path, 'valid' if validation.get('isSuccess') else 'INVALID', validation.get('errors') or '')
if not validation.get('isSuccess'):
    sys.exit(1)
if args.publish:
    published = mcp('publish_script', {'scriptIdePath': args.path})
    print('published' if published.get('success') else 'PUBLICATION FAILED', published['data'].get('publicationReport'))
    back = mcp('get_script', {'scriptIdePath': args.path, 'includeSource': True})['data']['source']
    print('published source matches the file' if back == source else 'PUBLISHED SOURCE DIFFERS FROM THE FILE')
