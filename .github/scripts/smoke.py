#!/usr/bin/env python3
"""Walks the debug app on an emulator: first run, every tab, the bank-app notification list. Screenshots go to ./shots."""
import re, subprocess, sys, time, os
import xml.etree.ElementTree as ET

PKG = "com.filsspend.tracker"
ACT = PKG + "/com.uaefinancial.tracker.ui.MainActivity"
LISTENER = PKG + "/com.uaefinancial.tracker.notify.BankNotificationService"
os.makedirs("shots", exist_ok=True)
failures, n = [], [0]

def adb(*a, check=False):
    r = subprocess.run(["adb", *a], capture_output=True, text=True)
    return r.stdout

def shot(name):
    n[0] += 1
    f = f"shots/{n[0]:02d}-{name}.png"
    with open(f, "wb") as fh:
        fh.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)

def dismiss_system_dialog():
    """A slow CI emulator sometimes shows 'Pixel Launcher isn't responding' over the app; tap Wait so the walk can go on."""
    adb("shell", "uiautomator", "dump", "/sdcard/d.xml")
    x = adb("exec-out", "cat", "/sdcard/d.xml")
    if "isn't responding" in x or "isn&apos;t responding" in x:
        m = re.search(r'text="Wait"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
        if m:
            a, b, c, d = map(int, m.groups())
            adb("shell", "input", "tap", str((a + c) // 2), str((b + d) // 2))
            time.sleep(1)

def nodes():
    dismiss_system_dialog()
    for _ in range(3):
        adb("shell", "uiautomator", "dump", "/sdcard/u.xml")
        xml = adb("exec-out", "cat", "/sdcard/u.xml")
        try:
            root = ET.fromstring(xml)
            out = []
            for e in root.iter("node"):
                t = (e.get("text") or "") or (e.get("content-desc") or "")
                m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", e.get("bounds") or "")
                if m:
                    x1, y1, x2, y2 = map(int, m.groups())
                    out.append((t, (x1 + x2) // 2, (y1 + y2) // 2, e.get("class") or "", e.get("checkable") == "true"))
            return out
        except ET.ParseError:
            time.sleep(1)
    return []

def find(text, exact=False):
    for t, x, y, c, _ in nodes():
        if (t == text) if exact else (text.lower() in t.lower()):
            return x, y
    return None

def tap(text, exact=False, wait=8):
    end = time.time() + wait
    while time.time() < end:
        p = find(text, exact)
        if p:
            adb("shell", "input", "tap", str(p[0]), str(p[1]))
            time.sleep(1.2)
            return True
        time.sleep(1)
    return False

def check(cond, msg):
    print(("ok   " if cond else "FAIL ") + msg)
    if not cond:
        failures.append(msg)

def scroll_to(text, tries=8):
    for _ in range(tries):
        if find(text): return True
        adb("shell", "input", "swipe", "540", "1700", "540", "600", "300")
        time.sleep(0.8)
    return bool(find(text))

# "first" = first run and the bank-app list; "screens" = every redesigned screen with made-up data. They run side by side.
PART = sys.argv[1] if len(sys.argv) > 1 else "first"

def first_run():
    # ---- start clean, allow the permissions a real user would
    adb("shell", "pm", "grant", PKG, "android.permission.READ_SMS")
    adb("shell", "pm", "grant", PKG, "android.permission.RECEIVE_SMS")
    adb("shell", "pm", "grant", PKG, "android.permission.POST_NOTIFICATIONS")
    adb("shell", "settings", "put", "global", "hide_error_dialogs", "1")
    adb("logcat", "-c")
    adb("shell", "am", "start", "-n", ACT)
    time.sleep(5)
    shot("first-screen")

    # ---- first run: walk the onboarding until the tab bar shows
    steps = ["Get started", "Continue", "Allow", "Looking", "Skip", "Start"]
    picked_country = False
    for _ in range(24):
        if find("Cards", exact=True) and find("More", exact=True) and find("Activity", exact=True):
            break
        if not picked_country and find("Where do you bank"):
            if tap("United Arab Emirates", wait=2):
                picked_country = True
                shot("onboarding-country")
        seen = {t: (x, y) for t, x, y, c, ck in nodes()}  # one look at the screen for all the buttons
        for s in ["Continue", "Allow", "Start", "Skip", "Get started"]:
            if s in seen:
                adb("shell", "input", "tap", str(seen[s][0]), str(seen[s][1]))
                time.sleep(1.2)
                shot("onboarding-" + s.lower().replace(" ", "-"))
                break
        else:
            # the button may be below the visible part of the screen
            adb("shell", "input", "swipe", "540", "1700", "540", "600", "300")
            time.sleep(1.5)
    check(bool(find("Cards", exact=True)), "reached the main screen after first run")

    # ---- the tour: each step is done the way a new user would, on the bright part
    check(bool(find("Step 1 of 7")), "the tour starts after the setup"); shot("tour-1")
    adb("shell", "input", "tap", "540", "60"); time.sleep(0.8); check(bool(find("Step 1 of 7")), "a tap outside the bright part does nothing")
    for i, what in enumerate(["Total spent", "Earlier", "ADCB ·1234", "Groceries, ", "Cards"], start=2):
        p = next(((x, y) for t, x, y, c, _ in nodes() if (t == what if what != "Groceries, " else t.startswith(what))), None)
        if p: adb("shell", "input", "tap", str(p[0]), str(p[1])); time.sleep(1.5)
        ok = bool(find(f"Step {i} of 7")); shot(f"tour-{i}"); check(ok, f"tour: tapping {what.strip(', ')} goes on to step {i}")
    y = next((y for t, x, y, c, _ in nodes() if t == "ADCB ·1234"), 700)
    adb("shell", "input", "swipe", "540", str(y + 200), "540", str(y - 200), "250"); time.sleep(1.5)
    check(bool(find("Step 7 of 7")), "tour: a swipe brings the next card and the last step"); shot("tour-7")
    tap("Tap + ›", exact=True); shot("tour-done"); check(tap("Start using Fils", exact=True), "the tour ends")
    check(scroll_to("Get to know Fils"), "Home has the first steps"); shot("first-steps")

    # ---- every tab opens
    for tab in ["Activity", "Add a spend", "Cards", "More", "Home"]:
        ok = tap(tab, exact=True)
        check(ok, f"tab {tab} opens")
        time.sleep(1.5)
        shot("tab-" + tab.lower().replace(" ", "-"))

    # ---- bank app notifications: grant access like a user would, then look at the list
    adb("shell", "cmd", "notification", "allow_listener", LISTENER)
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "am", "start", "-n", ACT)
    time.sleep(4)
    tap("More", exact=True)
    scroll_to("Messages and alerts")
    tap("Messages and alerts", exact=True)
    tap("Bank apps", exact=True)
    found = scroll_to("Bank app notifications")
    check(found, "Messages and alerts shows the Bank apps page")
    if found:
        scroll_to("Search your apps")
        for _ in range(15):
            if not find("Loading apps"): break
            time.sleep(1)
        shot("notif-section")
        ns = nodes()
        check(any("search your apps" in t.lower() for t, *_ in ns), "the notification list has a search box")
        check(not any("no match" in t.lower() for t, *_ in ns), "the default list is not empty")
        names = []
        for _ in range(4):
            names += [t for t, *_ in nodes() if t]
            adb("shell", "input", "swipe", "540", "1700", "540", "700", "300")
            time.sleep(0.8)
        check(any(t in ("Settings", "Chrome", "Phone", "Messages", "Camera", "Clock", "Contacts", "Files") for t in names),
              "the list shows installed apps")
        check(not any(t.startswith("com.") for t, *_ in ns), "no raw package names are shown")
        # search works
        for _ in range(6):
            if find("Search your apps"): break
            adb("shell", "input", "swipe", "540", "700", "540", "1700", "300")
            time.sleep(0.8)
        p = find("Search your apps")
        if p:
            adb("shell", "input", "tap", str(p[0]), str(p[1]))
            adb("shell", "input", "text", "Settings")
            time.sleep(1.5)
            shot("notif-search")
            check(any("settings" in t.lower() for t, *_ in nodes() if "search" not in t.lower()), "searching finds an installed app")

    # ---- 2.8: Help -> Share feedback opens, with the warning at the top; "Last shared" is gone from Help Fils learn
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "am", "start", "-n", ACT)
    time.sleep(4)
    tap("More", exact=True)
    scroll_to("Security and backup")
    tap("Security and backup", exact=True)
    check(tap("Privacy", exact=True), "Security and backup has a Privacy page")
    check(not scroll_to("Last shared", tries=3), "the Last shared block is gone")
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "am", "start", "-n", ACT)
    time.sleep(4)
    tap("More", exact=True)
    if scroll_to("Share feedback", tries=14):
        tap("Share feedback", exact=True)
        time.sleep(1.5)
        shot("feedback")
        check(bool(find("Please do not share any personal or sensitive information")), "the feedback screen shows its warning")
        check(bool(find("Send anonymously")), "the feedback screen offers anonymous sending")
        adb("shell", "input", "keyevent", "4")
        time.sleep(1)
    else:
        check(False, "More -> Help shows Share feedback")


def screens():
    adb("shell", "settings", "put", "global", "hide_error_dialogs", "1")
    adb("logcat", "-c")
    # ---- 3.0: every redesigned screen with made-up data (debug build only), in a light and a dark theme
    def demo(theme, seed):
        adb("shell", "am", "broadcast", "-n", PKG + "/com.uaefinancial.tracker.debug.DemoSeed", "--es", "theme", theme, "--ez", "seed", seed)
    def restart():
        adb("shell", "am", "force-stop", PKG)
        adb("shell", "am", "start", "-n", ACT)
        time.sleep(4)
    def down(times=1):
        for _ in range(times):
            adb("shell", "input", "swipe", "540", "1700", "540", "600", "300")
            time.sleep(0.7)
    def back():
        adb("shell", "input", "keyevent", "4")
        time.sleep(1)

    restart()  # a newly installed app gets no broadcast until it has been opened once
    demo("lavender", "true")
    time.sleep(45)
    restart()
    check(bool(find("Spent", exact=False)), "Home shows what was spent")
    shot("demo-home")
    for i in range(1, 6):
        down(); shot(f"demo-home-{i}")
    # ---- 3.0 second beta: tiles open what they count, Back returns, cards can be ticked and cleared, paid from Home
    def swipe_hero(): adb("shell", "input", "swipe", "900", "900", "150", "900", "250"); time.sleep(1)
    def at_home(): return bool(find("Choose cards", exact=True))
    restart()
    check(tap("Total spent", exact=True), "the total can be tapped"); shot("tap-total")
    check(bool(find("Purchases and refunds only")), "the total opens its own spends")
    back(); check(at_home() and bool(find("Total spent", exact=True)), "Back from the spends returns to Home")
    tap("Activity", exact=True); check(not find("Purchases and refunds only"), "Back put the list back to everything")
    back(); check(at_home(), "Back from Activity returns to Home, not out of the app")
    swipe_hero(); swipe_hero()
    check(tap("spends", exact=True), "the number of spends can be tapped"); check(bool(find("Purchases and refunds only")), "it opens those spends"); back()
    check(bool(find("Your pace", exact=True)), "Back returns to the same tile"); swipe_hero()
    check(tap("the day", exact=True), "the biggest spend can be tapped"); time.sleep(1); shot("tap-biggest")
    check(bool(find("Delete", exact=True)), "it opens that transaction, already open"); back(); check(bool(find("Biggest spend", exact=True)), "Back returns from the transaction")
    restart()
    pills = [t for t, x, y, c, _ in nodes() if "·" in t and "\n" not in t]
    check(tap("Choose cards", exact=True), "Home has a list of all cards"); time.sleep(1); shot("choose-cards")
    names = [(t, x, y) for t, x, y, c, ck in nodes() if "·" in t][:2]
    for _, x, y in names: adb("shell", "input", "tap", str(x), str(y)); time.sleep(0.6)
    back(); time.sleep(0.5); shot("two-cards")
    first = names[0][0] if names else "?"
    check(bool(find(first)) and not find("cards only"), "the ticked cards show in the row, with no extra line")
    check(tap("All cards", exact=True), "All cards clears them")
    check(tap("Earlier", exact=True), "the period can be moved back"); shot("period-note")
    check(bool(find("on every screen")), "Home says which period is shown")
    tap("Cards", exact=True); time.sleep(1); check(bool(find("on every screen")), "Cards says which period is shown"); shot("period-note-cards")
    tap("Activity", exact=True); time.sleep(1); check(bool(find("on every screen")), "Activity says which period is shown")
    check(tap("Back to this month") and not find("on every screen"), "one tap goes back to this month")
    restart()
    if scroll_to("Total to pay"):
        shot("to-pay")
        ring = next(((x, y) for t, x, y, c, _ in nodes() if t in ("days", "day", "days late")), None)
        if ring:
            adb("shell", "input", "tap", str(ring[0]), str(ring[1])); time.sleep(1.2); shot("to-pay-sheet")
            check(bool(find("Mark paid", exact=True)), "To pay opens a small sheet with Mark paid"); back()
        else: check(False, "To pay shows its circles")
    else: check(False, "Home has To pay")
    restart()
    tap("Activity", exact=True); time.sleep(1.5); shot("demo-activity")
    for t in ["Calendar", "Places"]:
        check(tap(t, exact=True), f"Activity has {t}"); time.sleep(1); shot("demo-activity-" + t.lower())
    tap("Add a spend", exact=True); time.sleep(1); shot("demo-add")
    check(tap("Full form", exact=True), "Add has the full form"); shot("demo-add-form")
    tap("Cards", exact=True); time.sleep(1.5); shot("demo-cards"); down(); shot("demo-cards-2")
    restart(); tap("Cards", exact=True); time.sleep(1.5)
    def front_card(): return next((t for t, x, y, c, _ in nodes() if re.match(r"\S+ ·\d{4}$", t)), "")
    def on_card(dy):
        at = next(((x, y + 200) for t, x, y, c, _ in nodes() if re.match(r"\S+ ·\d{4}$", t)), (400, 900))
        adb("shell", "input", "swipe", "540", str(at[1]), "540", str(at[1] + dy), "250"); time.sleep(1.2)
    # The first card must be there before the first swipe: a slow start is not a failed swipe.
    a = next((c for c in (time.sleep(1) or front_card() for _ in range(15)) if c), "")
    check(bool(a), "Cards shows a card"); shot("cards-first")
    adb("logcat", "-c"); seen = [a]
    for dy in (-400, 300, -400, 300, -400): on_card(dy); seen.append(front_card()); len(seen) == 2 and shot("cards-next")
    b = seen[-1]
    check(bool(b) and a != b and seen == [a, b] * 3, f"swiping up brings the next card and down the one before, every time: {seen}")
    log = [l.split("FilsDeck:")[-1].strip() for l in adb("logcat", "-d", "-s", "FilsDeck").splitlines() if "FilsDeck:" in l]
    print("::notice title=Deck::" + " | ".join(log))
    check(tap("Next card", exact=True), "Cards has Next card"); time.sleep(1); check(front_card() != b, "Next card brings the next one")
    kept = front_card()
    sw = next(((x, y) for t, x, y, c, _ in nodes() if t in ("Include", "Exclude")), None)
    check(bool(sw), "the switch is on the card")
    if sw:
        check(bool(find("Exclude", exact=True)) and not find("Include", exact=True), "the stack has only cards that are included")
        adb("shell", "input", "tap", "930", str(sw[1])); time.sleep(1.5); shot("cards-off")
        check(front_card() not in ("", kept), "a card left out goes from the stack"); check(bool(find("left out")), "and the screen says where it is")
        tap("See all cards", exact=True); time.sleep(1); scroll_to("Not in totals"); down(); shot("cards-left-out")
        row = next((y for t, x, y, c, _ in nodes() if t == kept), None)
        check(row is not None, "See all cards has the card left out")
        if row: adb("shell", "input", "tap", "930", str(row + 20)); time.sleep(1.2)
        restart(); tap("Cards", exact=True); time.sleep(1.5)
        seen = [front_card()]; tap("Next card", exact=True); time.sleep(1); seen.append(front_card()); shot("cards-back")
        check(kept in seen, "included again, it is back in the stack")
    tap(front_card(), exact=True); time.sleep(1); shot("cards-turned")
    check(bool(find("Statement day", exact=True)) or bool(find("Money out", exact=True)), "a tap turns the card over")
    check(tap("See all cards", exact=True) and bool(find("Stack the cards", exact=True)), "See all cards opens the stack"); shot("cards-all")
    back(); check(bool(find("Next card", exact=True)), "Back stacks the cards again")
    adb("shell", "am", "broadcast", "-n", PKG + "/com.uaefinancial.tracker.debug.DemoSeed", "--ez", "steps", "true"); time.sleep(1); restart()
    check(scroll_to("Check a card's due date"), "Home has the first steps"); shot("steps")
    tap("Check a card's due date", exact=True); time.sleep(1); check(bool(find("Due dates", exact=True)), "a step opens its place"); shot("steps-due")
    tap("Home", exact=True); time.sleep(1); scroll_to("Hide this list"); shot("steps-ticked")
    check(bool(find("of 5 done")), "the list counts what is done"); check(tap("Hide this list") and not find("Get to know Fils"), "the list can be hidden")
    restart(); tap("Cards", exact=True)
    for t in ["Due dates", "Compare"]:
        check(tap(t, exact=True), f"Cards has {t}"); time.sleep(1); shot("demo-cards-" + t.lower().replace(" ", "-"))
    tap("Wallet", exact=True); scroll_to("Details")
    if tap("Details", exact=True):
        shot("demo-card")
        for t in ["Statements", "Profile", "Look", "Manage"]:
            scroll_to(t, tries=1); tap(t, exact=True, wait=3); time.sleep(0.8); shot("demo-card-" + t.lower())
        if scroll_to("This is the same card", tries=3):
            tap("This is the same card"); time.sleep(1); shot("merge-list"); check(bool(find("Merge into which card")), "the merge list opens")
    else:
        check(False, "a card's details open")
    for page, tabs in [("Insights", ["Days", "Months", "Merchants"]), ("Plan", ["Budgets", "Fixed", "Recurring"]), ("Appearance", []), ("Currency and export", ["Rates", "Export"]),
                       ("Practise Fils", []), ("Needs review", ["Senders"]), ("Lock and widget", []), ("Help and questions", [])]:
        restart(); tap("More", exact=True); scroll_to(page)
        check(tap(page, exact=True), f"More opens {page}")
        time.sleep(1.2); shot("demo-" + page.lower().replace(" ", "-"))
        for t in tabs:
            check(tap(t, exact=True, wait=4), f"{page} has {t}"); time.sleep(1); shot("demo-" + page.split()[0].lower() + "-" + t.lower())
    demo("neon", "false")
    time.sleep(2); restart(); check(bool(find("Total spent")), "Home in the dark theme"); shot("dark-home"); down(2); shot("dark-home-2")
    tap("Cards", exact=True); time.sleep(1.5); shot("dark-cards")
    tap("Activity", exact=True); time.sleep(1.5); shot("dark-activity")
    check(bool(find("Everything", exact=True)), "the filter pills in Activity can be read")
    for page in ["Insights", "Plan", "Appearance"]:
        restart(); tap("More", exact=True); scroll_to(page); tap(page, exact=True); time.sleep(1.5); shot("dark-" + page.lower())


(screens if PART == "screens" else first_run)()

# ---- no crash anywhere
log = adb("logcat", "-d", "-b", "crash")
check("FATAL EXCEPTION" not in log and PKG not in log.split("FATAL")[-1] if "FATAL" in log else True, "no crash in the log")
if "FATAL" in log:
    print(log[-3000:])

for f in failures[:9]: print("::error::Smoke test: " + f)
if failures:
    print("\n%d check(s) failed" % len(failures)); sys.exit(1)
print("\nall checks passed")
