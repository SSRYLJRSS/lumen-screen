import re, sys

path = r"F:\vibecode\touping\Extend(1).log"
data = open(path, "rb").read()
text = data.decode("utf-8", "replace")
lines = text.splitlines()
print("SIZE bytes:", len(data), "LINES:", len(lines))
if lines:
    print("FIRST:", lines[0][:160])

pats = {
    "I Extend tag": r"I Extend\s+:",
    "cannot host tasks": r"cannot host tasks",
    "launchDisplayId": r"launchDisplayId",
    "input bind/routing": r"binding device|input routing|BindAllExternalInput|setInputDevice|InputManager|unbind|clearInput|INPUT_DEVICE",
    "mouse/BT/HID": r"Bluetooth|BT4\.0|\bHID\b|[Mm]ouse|pointer|Pointer|cursor|Cursor",
    "denial/security": r"Permission Denial|SecurityException",
    "display lifecycle": r"DisplayDeviceInfo|display added|display removed|virtual display created|Display #?2|size=2560x1440|displayId: 2",
    "extend version": r"0\.0\.2[0-9]",
    "job start/complete": r"I Extend\s+:\s*(starting job|job completed|failed|error)",
}

for name, pat in pats.items():
    rx = re.compile(pat)
    hits = [(i+1, l) for i, l in enumerate(lines) if rx.search(l)]
    print("\n===== %s (total %d) =====" % (name, len(hits)))
    for i, l in hits[:40]:
        print("%d: %s" % (i, l[:300]))
    if len(hits) > 40:
        print("... capped at 40")

# targeted: full lines around first 'cannot host tasks'
rx = re.compile(r"cannot host tasks")
idx = [i for i, l in enumerate(lines) if rx.search(l)]
if idx:
    c = idx[0]
    print("\n===== context around first 'cannot host tasks' (line %d) =====" % (c+1))
    for j in range(max(0, c-3), min(len(lines), c+4)):
        print("%d: %s" % (j+1, lines[j][:300]))

# targeted: full lines around launchDisplayId=... (dedup values)
rx2 = re.compile(r"launchDisplayId=(\d+)")
vals = {}
for i, l in enumerate(lines):
    m = rx2.search(l)
    if m:
        vals[m.group(1)] = vals.get(m.group(1), 0) + 1
print("\nlaunchDisplayId value counts:", vals)
