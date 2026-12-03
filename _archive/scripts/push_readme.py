import os, json, urllib.request, urllib.error

TOKEN = os.environ['GH_TOKEN']
OWNER = 'SSRYLJRSS'
REPO = 'android-display-extend'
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

st, ref = api('GET', f'/repos/{OWNER}/{REPO}/git/ref/heads/{BRANCH}')
assert st == 200, (st, ref)
head_sha = ref['object']['sha']
st, head = api('GET', f'/repos/{OWNER}/{REPO}/git/commits/{head_sha}')
base_tree = head['tree']['sha']
print('branch head', head_sha)

tree = []
for f in files:
    p = os.path.join(LOCAL, *f.split('/'))
    content = open(p, 'rb').read().decode('utf-8')
    st, b = api('POST', f'/repos/{OWNER}/{REPO}/git/blobs', {'content': content, 'encoding': 'utf-8'})
    print('blob', st, f, len(content))
    assert st == 201, (st, b)
    tree.append({'path': f, 'mode': '100644', 'type': 'blob', 'sha': b['sha']})

st, t = api('POST', f'/repos/{OWNER}/{REPO}/git/trees', {'base_tree': base_tree, 'tree': tree})
print('tree', st, t.get('sha'))
assert st == 201, (st, t)

msg = ("docs(i18n): 汉化 README（简体中文）\n\n"
       "- 将 README 译为简体中文，并注明本仓库为上游项目的汉化分支、仅做汉化\n"
       "- 顶部给出原项目链接 jqssun/android-display-extend")
commit = {
    'message': msg,
    'tree': t['sha'],
    'parents': [head_sha],
    'author': {'name': 'BagerTea', 'email': '104663406+SSRYLJRSS@users.noreply.github.com'},
    'committer': {'name': 'BagerTea', 'email': '104663406+SSRYLJRSS@users.noreply.github.com'},
}
st, cm = api('POST', f'/repos/{OWNER}/{REPO}/git/commits', commit)
print('commit', st, cm.get('sha'))
assert st == 201, (st, cm)

st, rf = api('PATCH', f'/repos/{OWNER}/{REPO}/git/refs/heads/{BRANCH}', {'sha': cm['sha'], 'force': False})
print('ref', st, rf.get('ref'), rf.get('object', {}).get('sha'))

# set default branch so the localized content is what visitors see
st, up = api('PATCH', f'/repos/{OWNER}/{REPO}', {'default_branch': BRANCH})
print('default_branch update', st, up.get('default_branch'))
print('DONE', cm['sha'])
