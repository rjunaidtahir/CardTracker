#!/usr/bin/env python3
"""Updates the public version to this build on the emulator and checks nothing was changed or lost. Usage: upgrade.py old.apk new.apk
Both are debug builds of the same run, filled with made-up data by the debug-only DemoSeed."""
import os, sqlite3, subprocess, sys, time

PKG = "com.filsspend.tracker"
ACT = PKG + "/com.uaefinancial.tracker.ui.MainActivity"
DB = "financial-tracker.db"

def adb(*a, raw=False):
    return subprocess.run(["adb", *a], capture_output=True, text=not raw).stdout

def pull(tag):
    os.makedirs(tag, exist_ok=True)
    for suffix in ("", "-wal", "-shm"):
        data = adb("exec-out", "run-as", PKG, "cat", f"databases/{DB}{suffix}", raw=True)
        path = f"{tag}/{DB}{suffix}"
        if os.path.exists(path): os.remove(path)
        if data and not data.startswith(b"cat:"):
            open(path, "wb").write(data)
    c = sqlite3.connect(f"{tag}/{DB}")
    c.row_factory = sqlite3.Row
    return c

def start():
    adb("shell", "am", "start", "-n", ACT); time.sleep(4)

def stop():
    adb("shell", "am", "force-stop", PKG); time.sleep(1)

def settled():
    """Waits until the number of saved messages stops growing."""
    last = -1
    for _ in range(30):
        time.sleep(10)
        try: now = pull("probe").execute("SELECT COUNT(*) FROM sms").fetchone()[0]
        except sqlite3.Error: now = -1
        if now > 0 and now == last: return
        last = now

old, new = sys.argv[1:3]
adb("uninstall", PKG)
print(adb("install", "-r", old))
start()
adb("shell", "am", "broadcast", "-n", PKG + "/com.uaefinancial.tracker.debug.DemoSeed", "--es", "theme", "midnight", "--ez", "seed", "true")
settled(); stop(); start(); time.sleep(20); stop()
before = pull("before")

def rows(c, t):
    """Rows by id. Rows read from a message go by that message instead: a re-read (after an update or new rules) rebuilds
    them with new ids, so the id says nothing and every other column is compared."""
    out, seen = {}, {}
    for r in map(dict, c.execute(f"SELECT * FROM {t} ORDER BY 1")):
        if t in ("transactions", "statements") and r.get("smsId"):
            r.pop("id"); n = seen[r["smsId"]] = seen.get(r["smsId"], 0) + 1
            out[f"message {r['smsId']} row {n}"] = r
        else: out[r.get("id", next(iter(r.values())))] = r
    return out

tables = ["transactions", "sms", "statements", "cards", "budgets", "savings_goals", "categories", "txn_overrides", "fixed_payments", "card_aliases"]
was = {t: rows(before, t) for t in tables}
print("before:", {t: len(v) for t, v in was.items()})

print(adb("install", "-r", new))
adb("logcat", "-c")
start(); time.sleep(60); stop(); start(); time.sleep(20); stop()
after = pull("after")
now = {t: rows(after, t) for t in tables}
print("after: ", {t: len(v) for t, v in now.items()})
bad = []
if len(was["transactions"]) < 100: bad.append("the old version saved too little to prove anything")
if after.execute("PRAGMA integrity_check").fetchone()[0] != "ok": bad.append("integrity check")
for t in tables:
    lost = was[t].keys() - now[t].keys(); added = now[t].keys() - was[t].keys()
    changed = {k: [c for c in was[t][k] if was[t][k][c] != now[t][k].get(c)] for k in was[t].keys() & now[t].keys()}
    changed = {k: v for k, v in changed.items() if v}
    if lost or added or changed:
        bad.append(f"{t}: {len(lost)} lost, {len(added)} added, {len(changed)} changed, columns {sorted({c for v in changed.values() for c in v})}")
        for k, cols in list(changed.items())[:3]: print(t, k, {c: (was[t][k][c], now[t][k].get(c)) for c in cols})
if "FATAL EXCEPTION" in adb("logcat", "-d", "-s", "AndroidRuntime:E"): bad.append("the new version crashed")
adb("uninstall", PKG)
for b in bad: print("::error::Update from the public version: " + b)
print("UPDATE OK: nothing changed or lost" if not bad else "UPDATE FAILED")
sys.exit(1 if bad else 0)
