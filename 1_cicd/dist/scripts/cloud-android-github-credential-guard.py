# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-github-credential-guard.py ───
#!/usr/bin/env python3
"""cloud-android-github-credential-guard -- #2491 one GitHub credential. Red when a tracked file embeds a GitHub token, references
a GitHub credential name that is neither declared, an exception nor already listed for retirement in
1_cicd/src/data/github-credential-policy.json, or when a listed name is gone and was not dropped from the list (it only shrinks).
`--mutants` proves each refusal. Never prints a matched value."""
import json
import os
import re
import subprocess
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', '..'))
POLICY = os.path.join(ROOT, '1_cicd/src/data/github-credential-policy.json')
TOKEN = re.compile(r'(?<![A-Za-z0-9_])(gh[pousr]_[A-Za-z0-9]{36}|github_pat_[A-Za-z0-9]{22}_[A-Za-z0-9]{59})')
NAME = re.compile(r'(?<![A-Za-z0-9_])('
                  r'(?:[A-Z0-9]+_)*(?:GH|GHCR|GITHUB)_(?:[A-Z0-9]+_)*(?:TOKEN|PAT|SECRET)(?:_[A-Z0-9]+)*'
                  r'|(?:[A-Z0-9]+_)*(?:DEPLOY_KEY|DISPATCH_TOKEN)(?:_[A-Z0-9]+)*)(?![A-Za-z0-9_])')
SKIP = re.compile(r'(^|/)(dist|vendor|node_modules|z_archive|\.claude|_dotfiles|0_hub|I_cloud)(/|$)|\.md$')
TOKEN_SKIP = re.compile(r'(^|/)(\.claude|_dotfiles|0_hub|I_cloud)(/|$)')  # mirrors of the hook's own fixtures
OWN = ('github-credential-policy.json', 'cloud-android-github-credential-guard.py')


def judge(files, policy):
    """files: [(path, text)] -> violations."""
    known = set(policy['declared']) | set(policy['exceptions']) | set(policy['retire'])
    bad, seen = [], set()
    for path, text in files:
        if not TOKEN_SKIP.search(path) and TOKEN.search(text):
            bad.append('%s: embeds a GitHub token' % path)
        if SKIP.search(path) or path.endswith(OWN):
            continue
        names = set(NAME.findall(text))
        seen |= names
        bad += ['%s: undeclared GitHub credential name %s' % (path, n) for n in sorted(names - known)]
    bad += ['retired name still listed, drop it from retire: ' + n for n in sorted(set(policy['retire']) - seen)]
    return bad


def tracked():
    out = subprocess.run(['git', '-C', ROOT, 'ls-files', '-z'], check=True, capture_output=True).stdout.decode()
    for rel in filter(None, out.split('\0')):
        path = os.path.join(ROOT, rel)
        if os.path.isfile(path) and not os.path.islink(path):
            with open(path, 'rb') as f:
                data = f.read()
            if b'\0' not in data[:4096]:
                yield rel, data.decode('utf-8', 'replace')


def mutants():
    policy = {'declared': ['GH_TOKEN_REPO', 'GITHUB_TOKEN', 'GH_TOKEN'], 'exceptions': {}, 'retire': []}
    red = {
        'new secret name': [('.github/workflows/x.yml', 'T: ${{ secrets.MY_GITHUB_TOKEN }}')],
        'new deploy key': [('a/b.sh', 'echo "$X_DEPLOY_KEY_2"')],
        'embedded classic token': [('a/b.json', 'x ghp_' + 'a' * 36)],
        'embedded token in dist': [('svc/dist/x', 'github_pat_' + 'a' * 22 + '_' + 'b' * 59)],
    }
    failed = [k for k, f in red.items() if not judge(f, policy)]
    if not judge([('a', 'x')], dict(policy, retire=['OLD_GH_TOKEN'])):
        failed.append('stale retire entry')
    if judge([('w.yml', ' '.join(policy['declared']))], policy):
        failed.append('declared names refused')
    for k in failed:
        print('FAIL mutant/' + k)
    print('ok   mutants' if not failed else 'mutants failed')
    return not failed


if __name__ == '__main__':
    if '--mutants' in sys.argv:
        sys.exit(0 if mutants() else 1)
    with open(POLICY) as f:
        policy = json.load(f)
    bad = judge(tracked(), policy)
    for b in bad:
        print('FAIL ' + b)
    print('violations: %d, names still to retire: %d' % (len(bad), len(policy['retire'])))
    sys.exit(1 if bad else 0)
