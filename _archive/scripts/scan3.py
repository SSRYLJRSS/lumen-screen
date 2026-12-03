import re
p = r"F:\vibecode\touping\Extend.log"
txt = open(p, "rb").read().decode("utf-8", "replace")
lines = txt.splitlines()
out = []

def dump(regex, title, maxhits=60, before=1, after=2):
    out.append("\n" + "="*20 + f" {title} " + "="*20)
    rx = re.compile(regex)
    hits = 0
    for i, ln in enumerate(lines):
        if rx.search(ln):
            hits += 1
            if hits > maxhits:
                out.append(f"...(more {title} suppressed)")
                break
            lo=max(0,i-before); hi=min(len(lines),i+after+1)
            for j in range(lo,hi):
                s = lines[j]
                if len(s) > 320: s = s[:320]+"..."
                out.append(f"{j+1}: {s}")
    out.append(f"[{title} total shown={min(hits,maxhits)}]")

# 1) app's own Extend log tag
dump(r"\bExtend\s*:", "Extend tag lines", maxhits=200)
# 2) cannot host tasks
dump(r"cannot host tasks", "cannot host tasks", maxhits=40, before=2, after=3)
# 3) virtual display creation / flags
dump(r"createVirtualDisplay|VirtualDisplayAdapter|VIRTUAL_DISPLAY|VirtualDisplay|virtual display|virtualDisplay", "virtual display", maxhits=80, before=1, after=1)
# 4) Shizuku
dump(r"Shizuku|shizuku", "Shizuku", maxhits=40, before=2, after=2)
# 5) display id mentions
dump(r"displayId\s*[=:]\s*1\b|Display 1\b|display 1\b|DisplayDeviceInfo.*displayId|mDisplayId=1|logical display 1", "display1", maxhits=40, before=1, after=1)
# 6) launches from shell / from null
dump(r"from null \(pid=\d+, uid=0\)", "launch from null uid0", maxhits=40, before=2, after=2)
# 7) startActivityAsUser reverse: W Bundle around 118269
dump(r"W Bundle", "W Bundle stack", maxhits=3, before=0, after=40)

open(r"F:\vibecode\touping\.scripts\Extend_digest3.txt","w",encoding="utf-8").write("\n".join(out))
print("wrote", len(out))
