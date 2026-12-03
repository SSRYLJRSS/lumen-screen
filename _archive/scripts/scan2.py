import re
p = r"F:\vibecode\touping\Extend.log"
txt = open(p, "rb").read().decode("utf-8", "replace")
lines = txt.splitlines()
out = []
def dump(token, before=6, after=10, maxhits=8):
    out.append("\n" + "="*30 + f" TOKEN: {token} " + "="*30)
    hits = 0
    for i, ln in enumerate(lines):
        if token in ln:
            hits += 1
            if hits > maxhits:
                out.append(f"...(more {token} suppressed)")
                break
            lo = max(0, i-before); hi = min(len(lines), i+after+1)
            out.append(f"----- match at line {i+1} -----")
            for j in range(lo, hi):
                s = lines[j]
                if len(s) > 300: s = s[:300] + "..."
                out.append(f"{j+1}: {s}")

for t in ["NoSuchMethod", "NoSuchField", "startActivityAsUser", "ClassNotFound",
          "AndroidRuntime", "beginning of crash", "Permission Denial", "START_CANCELED",
          "Extend:", " Extend "] :
    dump(t)

# SecurityException context (11 occurrences)
dump("SecurityException", before=4, after=12, maxhits=11)

# app pid 27133 error/warn lines (app process)
out.append("\n" + "="*30 + " APP PID 27133 E/W lines " + "="*30)
cnt = 0
for i, ln in enumerate(lines):
    if " 27133 " in ln and (" E " in ln or " W " in ln):
        s = ln if len(ln) <= 300 else ln[:300]+"..."
        out.append(f"{i+1}: {s}")
        cnt += 1
        if cnt >= 120:
            out.append("...(app pid E/W capped)")
            break

# lines mentioning displayextend + exception/error keywords
out.append("\n" + "="*30 + " displayextend + err " + "="*30)
cnt = 0
for i, ln in enumerate(lines):
    if "displayextend" in ln and re.search(r"(Exception|Error|fail|Fail|denied|Denied|not allow|cannot|refus|abort)", ln):
        s = ln if len(ln) <= 300 else ln[:300]+"..."
        out.append(f"{i+1}: {s}")
        cnt += 1
        if cnt >= 120:
            out.append("...(capped)")
            break

open(r"F:\vibecode\touping\.scripts\Extend_digest.txt", "w", encoding="utf-8").write("\n".join(out))
print("wrote digest lines:", len(out))
