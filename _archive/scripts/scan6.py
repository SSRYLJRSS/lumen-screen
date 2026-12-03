import re
p = r"F:/vibecode/touping/Extend.log"
raw = open(p, "rb").read().decode("utf-8", "replace")
lines = raw.split("\n")

def grep(pat, label, cap=40):
    rx = re.compile(pat)
    hits = [(i+1, ln) for i, ln in enumerate(lines) if rx.search(ln)]
    print("===== %s (%s) total=%d =====" % (label, pat, len(hits)))
    for i, ln in hits[:cap]:
        print("%d: %s" % (i, ln[:400]))
    if len(hits) > cap:
        print("... capped")
    print()

grep(r"displaymirror", "mirror package", 40)
grep(r"DisplayDeviceInfo", "DisplayDeviceInfo", 20)
grep(r"createVirtualDisplay|VirtualDisplayAdapter|addDisplay|WifiDisplay|wifi display|Miracast|\bwfd\b|wifi-display", "virtual/wifi display creation", 40)
grep(r"cannot host tasks", "cannot host tasks", 8)
grep(r"displayId=2|mDisplayId=2|Display 2|display 2\b|Display\{#2", "display 2 refs", 20)
