import re

path = r"F:\vibecode\touping\Extend(1).log"
lines = open(path, "rb").read().decode("utf-8", "replace").splitlines()

groups = {
    "xiaomi.mirror": r"com\.xiaomi\.mirror",
    "jqssun displaymirror": r"io\.github\.jqssun\.displaymirror",
    "virtual display creation": r"VirtualDisplayAdapter|createVirtualDisplay|addDisplay|DisplayDeviceInfo|shouldOnlyMirror|canHostTasks|hostTasks|logicalDisplay",
    "display 2 refs": r"Display \{#2|displayId=2\b|display id=2|Display#2|display 2",
    "ResetDisplayConfig": r"ResetDisplayConfig|resetDisplay|reset display",
    "projection": r"MediaProjection|projection permission|virtualDisplayArgs",
    "managed activity": r"ManagedVirtualDisplayActivity",
    "external input devs": r"BT5\.0 Mouse|BT4\.0 Mouse|Smart Pen|binding device|input routing updated",
}

for name, pat in groups.items():
    rx = re.compile(pat)
    hits = [(i+1, l) for i, l in enumerate(lines) if rx.search(l)]
    print("\n===== %s (total %d) =====" % (name, len(hits)))
    for i, l in hits[:18]:
        print("%d: %s" % (i, l[:240]))
    if len(hits) > 18:
        print("... capped")

print("\n===== ALL full launchDisplayId lines =====")
rx = re.compile(r"launchDisplayId=")
for i, l in enumerate(lines):
    if rx.search(l):
        print("%d: %s" % (i+1, l))
