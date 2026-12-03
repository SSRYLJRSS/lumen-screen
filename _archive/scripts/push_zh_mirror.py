import os, json, urllib.request, urllib.error

TOKEN = os.environ['GH_TOKEN']
OWNER = 'SSRYLJRSS'
REPO = 'android-display-mirror'
BRANCH = 'feat/zh-cn-localization'
API = 'https://api.github.com'
LOCAL = r'F:\vibecode\touping\android-display-mirror'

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

files = [
    'app/src/main/res/values-zh-rCN/strings.xml',
    'fastlane/metadata/android/zh-CN/short_description.txt',
    'fastlane/metadata/android/zh-CN/full_description.txt',
    'fastlane/metadata/android/zh-CN/video.txt',
    'README.md',
]

st, info = api('GET', f'/repos/{OWNER}/{REPO}')
db = info['default_branch']
st, c = api('GET', f'/repos/{OWNER}/{REPO}/commits/{db}')
base_sha = c['sha']
base_tree = c['commit']['tree']['sha']
print('base', db, base_sha)

tree = []
for f in files:
    p = os.path.join(LOCAL, *f.split('/'))
    content = open(p, 'rb').read().decode('utf-8')
    st, b = api('POST', f'/repos/{OWNER}/{REPO}/git/blobs', {'content': content, 'encoding': 'utf-8'})
    print('blob', st, f)
    tree.append({'path': f, 'mode': '100644', 'type': 'blob', 'sha': b['sha']})

st, t = api('POST', f'/repos/{OWNER}/{REPO}/git/trees', {'base_tree': base_tree, 'tree': tree})
print('tree', st, t.get('sha'))

msg = ("feat(i18n): 添加简体中文汉化（zh-CN）\n\n"
       "- 新增 app/src/main/res/values-zh-rCN/strings.xml，完整翻译 156 条可翻译字符串\n"
       "- 新增 fastlane zh-CN 应用商店元数据（简短描述、完整描述、演示视频）\n"
       "- README 翻译为简体中文，仅做汉化，功能与代码与上游一致")
commit = {
    'message': msg,
    'tree': t['sha'],
    'parents': [base_sha],
    'author': {'name': 'BagerTea', 'email': '104663406+SSRYLJRSS@users.noreply.github.com'},
    'committer': {'name': 'BagerTea', 'email': '104663406+SSRYLJRSS@users.noreply.github.com'},
}
st, cm = api('POST', f'/repos/{OWNER}/{REPO}/git/commits', commit)
print('commit', st, cm.get('sha'))

st, rf = api('POST', f'/repos/{OWNER}/{REPO}/git/refs', {'ref': 'refs/heads/' + BRANCH, 'sha': cm['sha']})
if st == 422:
    st, rf = api('PATCH', f'/repos/{OWNER}/{REPO}/git/refs/heads/' + BRANCH, {'sha': cm['sha'], 'force': True})
print('ref', st, rf.get('ref'), rf.get('object', {}).get('sha'))
print('BRANCH_URL', f'https://github.com/{OWNER}/{REPO}/tree/{BRANCH}')
print('COMPARE_URL', f'https://github.com/jqssun/android-display-mirror/compare/main...{OWNER}:{REPO}:{BRANCH}')
