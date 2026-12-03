import re
p = r"F:/vibecode/touping/Extend.log"
raw = open(p, "rb").read().decode("utf-8", "replace")
lines = raw.split("\n")

def show(a, b, label):
    print("===== %s (lines %d-%d) =====" % (label, a, b))
    for i in range(max(0, a-1), min(len(lines), b)):
        print("%d: %s" % (i+1, lines[i]))
    print()

show(6650, 6675, "netease denial")
show(6745, 6768, "magisk denial")

print("===== all lines with launchDisplayId= =====")
c = 0
for i, ln in enumerate(lines):
    if "launchDisplayId" in ln:
        print("%d: %s" % (i+1, ln))
        c += 1
        if c >= 40:
            break
print("(total launchDisplayId occurrences: %d)\n" % sum(1 for ln in lines if "launchDisplayId" in ln))

def grep(pat, label, cap=30):
    rx = re.compile(pat)
    print("===== grep %s (%s) =====" % (pat, label))
    n = 0
    for i, ln in enumerate(lines):
        if rx.search(ln):
            print("%d: %s" % (i+1, ln))
            n += 1
            if n >= cap:
                print("... (capped)")
                break
    print("(matches shown %d)\n" % n)

grep(r"VirtualDisplayAdapter|virtual display|VirtualDisplay", "vdisplay", 25)
grep(r"DisplayDeviceInfo|mDisplayId=2|displayId=2\b|Display 2\b|display 2\b", "display2info", 25)
grep(r"HDMI|MiuiMultiDisplay|miui.*display|wifi display|WiFiDisplay|WifiDisplay|presentation", "displayorigin", 25)
grep(r"shouldOnlyMirror|canHostTasks|host tasks|trusted", "trusted", 30)
