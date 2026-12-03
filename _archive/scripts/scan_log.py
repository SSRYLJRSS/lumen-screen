import re, sys
p = r"F:\vibecode\touping\Extend.log"
data = open(p, "rb").read()
print("bytes:", len(data))
txt = data.decode("utf-8", "replace")
lines = txt.splitlines()
print("lines:", len(lines))
print("has_NUL:", (b"\x00" in data))

kws = ["displayextend", "io.github.jqssun", "FATAL EXCEPTION", "Process:",
       "NoSuchMethod", "NoSuchField", "startActivityAsUser", "Shizuku launch",
       "failed to start activity", "Shizuku", "HyperOS", "MIUI", "SecurityException",
       "ClassNotFound", "UnsatisfiedLink", "DeadObject", "RemoteException",
       "AndroidRuntime", "beginning of crash"]
for k in kws:
    c = txt.count(k)
    print(f"COUNT {k!r}: {c}")

print("=" * 60)
# print lines matching high-signal keywords with line numbers
pat = re.compile(r"(displayextend|io\.github\.jqssun|FATAL EXCEPTION|Process: |NoSuchMethod|NoSuchField|startActivityAsUser|Shizuku launch|failed to start activity|Shizuku|SecurityException|AndroidRuntime|beginning of crash|Caused by)")
shown = 0
for i, ln in enumerate(lines, 1):
    if pat.search(ln):
        s = ln if len(ln) <= 400 else ln[:400] + "..."
        print(f"{i}: {s}")
        shown += 1
        if shown >= 600:
            print("... (capped at 600 matches)")
            break
print("total_matched_shown:", shown)
