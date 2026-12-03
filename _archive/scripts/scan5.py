import re
p = r"F:/vibecode/touping/Extend.log"
raw = open(p, "rb").read().decode("utf-8", "replace")
lines = raw.split("\n")

def grep(pat, label, cap=200):
    rx = re.compile(pat)
    print("===== %s (%s) =====" % (label, pat))
    n = 0
    for i, ln in enumerate(lines):
        if rx.search(ln):
            print("%d: %s" % (i+1, ln))
            n += 1
            if n >= cap:
                print("... capped at %d" % cap)
                break
    print("(shown %d, total %d)\n" % (n, sum(1 for ln in lines if rx.search(ln))))

# 1) All Extend tag lines
grep(r"\sExtend\s*:", "I Extend tag", 300)

# 2) display add/remove + auto launch + managed
grep(r"display added|display removed|auto-launching|auto managed|PresentManaged|ManagedVirtual|virtual display created", "display lifecycle", 100)

# 3) version / package install info
grep(r"versionName|versionCode|0\.0\.2[0-9]|displayextend.*version|Package.*displayextend|install.*displayextend|displayextend.*install", "version", 60)
