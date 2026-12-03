import os, json, urllib.request, urllib.error

TOKEN = os.environ['GH_TOKEN']
OWNER = 'SSRYLJRSS'
REPO = 'android-display-extend-zh'
BRANCH = 'feat/zh-cn-localization'
API = 'https://api.github.com'
LOCAL = r'F:\vibecode\touping\android-display-extend'

def api(method, path, data=None):
    body = None if data is None else json.dumps(data).encode('utf-8')
    req = urllib.request.Request(API + path, data=body, method=method, headers={
        'Authorization': 'Bearer ' + TOKEN,
        'Accept': 'application/vnd.github+json',
        'User-Agent': 'dsh-agent',
        'X-GitHub-Api-Version': '2022-11-28',
        'Content-Type': 'application/json',
    })
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return r.status, json.loads(r.read().decode('utf-8') or '{}')
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read().decode('utf-8') or '{}')

files = ['README.md']

st, c = api('GET', f'/repos/{OWNER}/{REPO}/commits/{BRANCH}')
base_sha = c['sha']; base_tree = c['commit']['tree']['sha']
print('base', BRANCH, base_sha)

tree = []
for f in files:
    p = os.path.join(LOCAL, *f.split('/'))
    content = open(p, 'rb').read().decode('utf-8')
    st, b = api('POST', f'/repos/{OWNER}/{REPO}/git/blobs', {'content': content, 'encoding': 'utf-8'})
    print('blob', st, f)
    tree.append({'path': f, 'mode': '100644', 'type': 'blob', 'sha': b['sha']})

st, t = api('POST', f'/repos/{OWNER}/{REPO}/git/trees', {'base_tree': base_tree, 'tree': tree})
print('tree', st, t.get('sha'))

msg = "docs(readme): README 重译为更易懂的简体中文，术语统一用「投屏」"
commit = {
    'message': msg, 'tree': t['sha'], 'parents': [base_sha],
    'author': {'name': 'BagerTea', 'email': '104663406+SSRYLJRSS@users.noreply.github.com'},
    'committer': {'name': 'BagerTea', 'email': '104663406+SSRYLJRSS@users.noreply.github.com'},
}
st, cm = api('POST', f'/repos/{OWNER}/{REPO}/git/commits', commit)
print('commit', st, cm.get('sha'))
st, rf = api('PATCH', f'/repos/{OWNER}/{REPO}/git/refs/heads/' + BRANCH, {'sha': cm['sha'], 'force': True})
print('ref', st, rf.get('ref'), rf.get('object', {}).get('sha'))
