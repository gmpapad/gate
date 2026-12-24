"""End-to-end tests on a running emulator. Usage: python3 run.py  (ONLY=regex to pick tests)"""
import glob, os, re, subprocess, sys, time
import lib
from lib import *

lib.W, lib.H = size()
API = int(sh("getprop ro.build.version.sdk"))
print("Android", sh("getprop ro.build.version.release"), "API", API, lib.W, lib.H, flush=True)

IG, WA, KEEP, BANK, VINTED = ("com.instagram.android", "com.whatsapp", "com.google.android.keep",
                              "com.example.bank", "fr.vinted")
FF = "org.mozilla.firefox"
CALL = f"{FAKE}.VoipActivity"
PKGS = sh("pm list packages")
DIALER = "com.google.android.dialer" if "com.google.android.dialer" in PKGS else "com.android.dialer"
NEXT = "2026-12-29"


def post(what, who="Maria", n=1, pkg=WA):
    sh(f"am broadcast -n {pkg}/{FAKE}.PostReceiver --es what {what} --es from '{who}' --ei n {n}")
    time.sleep(1.2)


def covered(cls, *words):
    """This Gate screen is up and says all of this."""
    gate_up(cls, 8)
    for w in words:
        until(lambda: find(w), 10, 0.5, f"'{w}' on the Gate screen: {texts()[6:]}")


def dump(pkg):
    for n in screen():
        if n["p"] == pkg:
            print("     ", {k: n[k] for k in ("t", "d", "i", "c") if k in n})


# ---- Feeds

@test("Gate covers Instagram, and opens it after the wait")
def _():
    fresh(wait=3)
    launch(IG)
    covered("GateActivity", "What are you here for", "55 of 55 min")
    shot("gate-ask")
    time.sleep(3)
    tap("Look something up")
    tap("Open for 5 min")
    stays(IG, 5)


@test("Back at the gate leads home, not into the app")
def _():
    fresh(wait=15)
    launch(IG)
    gate_up("GateActivity")
    tap("Back to what I was doing")
    time.sleep(2)
    assert top()[0] not in (IG, GATE), top()


@test("Wanting company offers a call instead")
def _():
    fresh(wait=15, people="Maria, +306912345678", vips="Maria, +306912345678")
    launch(IG)
    covered("GateActivity", "Want some company")
    tap("Want some company")
    until(lambda: find("Call Maria"), 5, 1, "the call button")
    shot("gate-company")
    tap("Call Maria")
    until(lambda: top()[0] == DIALER, 8, 0.5, "the phone app")
    until(lambda: find("691") or find("69 1"), 8, 1, "the number")


@test("Thirty tries: a blocked app never stays open")
def _():
    fresh(wait=15, loopOn=False)
    for i in range(30):
        launch(IG if i % 2 else VINTED)
        time.sleep(0.4 if i % 3 else 1.2)
        gate_up(secs=6)
        if i % 4 == 0:
            home()
    assert "didn't come up" not in diag(200), diag(60)


@test("An app that is already open when Gate starts gets covered")
def _():
    fresh(wait=15)
    service(False)
    launch(IG)
    until(lambda: top()[0] == IG, 8)
    service(True)
    gate_up("GateActivity", 14)


@test("The day's minutes run out while you are in it")
def _():
    fresh(wait=3, feedMin=1)
    launch(IG)
    covered("GateActivity", "1 of 1 min")
    time.sleep(3)
    tap("Not sure")
    tap("Open for 1 min")
    stays(IG, 20)
    shot("halfway-popup")
    gate_up("GateActivity", 70)
    time.sleep(1)
    shot("time-up")
    home()
    launch(IG)
    until(lambda: find("minutes of feeds are used"), 25, 2, "allowance used up")
    shot("allowance-used")
    assert not find("Open for"), texts()


@test("Time still ends after the shade was pulled down and up")
def _():
    fresh(wait=3, feedMin=1)
    launch(IG)
    covered("GateActivity", "What are you here for")
    time.sleep(3)
    tap("Not sure")
    tap("Open for 1 min")
    stays(IG, 5)
    sh("cmd statusbar expand-notifications")
    time.sleep(3)
    sh("cmd statusbar collapse")
    gate_up("GateActivity", 80)


@test("Someone on the list also gets through a break")
def _():
    fresh(wait=3, people="Maria", state=lambda: lock("break", 3))
    launch(WA)
    gate_up("CooldownActivity")
    home()
    post("msg", "Maria")
    launch(WA)
    stays(WA, 12)
    post("clear")


@test("Sound and corner video stop when Gate covers the app")
def _():
    fresh(wait=15)
    launch(IG, "--ez play true")
    gate_up("GateActivity")
    until(lambda: f"media paused {IG}" in sh("logcat -d -s FAKE"), 8, 1, "media paused")


@test("Five openings of blocked apps start the break")
def _():
    fresh(wait=15)
    for i in range(4):
        launch(IG if i % 2 else VINTED)
        gate_up("GateActivity")
        home()
    launch(IG)
    gate_up("CooldownActivity")
    shot("break")
    home()
    launch(BANK)
    gate_up("CooldownActivity")
    home()
    sh("am start -a android.intent.action.DIAL")
    stays(DIALER, 5)


# ---- Messages and calls

@test("WhatsApp: three openings, the fourth shuts it and the feeds")
def _():
    fresh(wait=3, loopOn=False)
    for i in range(3):
        launch(WA)
        stays(WA, 2)
        if i == 2:
            time.sleep(1)
            shot("popup-third-opening")
        home()
    launch(WA)
    covered("GateActivity", "is shut until", "someone on your list")
    shot("messages-shut")
    home()
    launch(IG)
    covered("GateActivity", "is shut")
    assert not find("Open for"), "feeds can still be opened"


@test("Looking something up from a chat is the same visit")
def _():
    fresh(wait=3)
    launch(WA)
    stays(WA, 1)
    for i in range(3):
        launch(KEEP)
        until(lambda: top()[0] == KEEP, 8)
        launch(WA)
        stays(WA, 1)
    home()
    launch(WA)
    stays(WA, 4)


@test("A message from someone on the list opens a shut WhatsApp, a stranger's doesn't")
def _():
    fresh(wait=3, people="Maria", state=lambda: lock("msg_" + WA, 20))
    launch(WA)
    covered("GateActivity", "is shut until")
    home()
    post("msg", "Someone Else")
    launch(WA)
    covered("GateActivity", "is shut until")
    home()
    post("msg", "Maria Lopez")
    launch(WA)
    stays(WA, 12)
    home()
    post("clear")
    launch(WA)  # still in the conversation
    stays(WA, 4)


@test("Focus: messages only from the list, feeds shut, other apps open")
def _():
    fresh(wait=3, people="Maria", state=lambda: lock("focus", 25))
    launch(WA)
    covered("GateActivity", "Study focus")
    home()
    launch(IG)
    covered("GateActivity", "Study focus")
    home()
    launch(BANK)
    stays(BANK, 3)
    post("msg", "Maria")
    launch(WA)
    stays(WA, 3)
    post("clear")


@test("Calls get through a shut WhatsApp, and the call screen stays")
def _():
    fresh(wait=3, state=lambda: lock("msg_" + WA, 20))
    post("call", "Unknown number")
    launch(WA, cls=CALL)
    stays(WA, 25)
    post("clear")


@test("Unlocking straight into WhatsApp is an opening")
def _():
    fresh(wait=3)
    for i in range(3):
        launch(WA)
        stays(WA, 1)
        if i < 2:
            home()
    sh("svc power stayon false; locksettings set-disabled false")
    try:
        sh("input keyevent KEYCODE_SLEEP")
        time.sleep(34)
        sh("input keyevent KEYCODE_WAKEUP")
        time.sleep(1)
        sh("wm dismiss-keyguard")
        until(lambda: find("is shut until"), 20, 1, "the fourth opening shuts it")
    finally:
        sh("svc power stayon true; locksettings set-disabled true; input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")


# ---- Night and morning

@test("Night lock: ordinary apps shut, phone and a WhatsApp call stay")
def _():
    fresh("03:30", wait=3)
    launch(BANK)
    gate_up("NightActivity")
    shot("night")
    home()
    sh("am start -a android.intent.action.DIAL")
    stays(DIALER, 12)
    home()
    post("call", "Mom")
    launch(WA, cls=CALL)
    stays(WA, 25)
    post("clear")


@test("Emergency dialer opens at night")
def _():
    fresh("03:30")
    sh("am start -a com.android.phone.EmergencyDialer.DIAL")
    time.sleep(12)
    print("   on top:", top())
    assert top()[0] != GATE, f"covered by {top()}"


@test("Changing the clock by hand doesn't end the night")
def _():
    fresh("03:30")
    launch(BANK)
    gate_up("NightActivity")
    home()
    sh("settings put global auto_time 0")
    time.sleep(1)
    set_time("09:30")
    launch(BANK)
    gate_up("NightActivity", 14)
    home()
    zone = sh("getprop persist.sys.timezone")
    sh("settings put global auto_time_zone 0")
    print("   zone:", sh("cmd time_zone_detector suggest_manual_time_zone --zone_id Asia/Tokyo"), sh("date"))
    launch(BANK)
    gate_up("NightActivity", 14)
    sh(f"cmd time_zone_detector suggest_manual_time_zone --zone_id {zone}")
    sh("settings put global auto_time 1; settings put global auto_time_zone 1")


@test("Emergency exit: the night opens, feeds don't")
def _():
    fresh("03:30", wait=3, state=lambda: lock("emergency", 30))
    launch(BANK)
    stays(BANK, 12)
    launch(WA)
    stays(WA, 3)
    launch(IG)
    covered("GateActivity", "shut from 23:00")


@test("Morning ritual: journal, Keep, timer, then the phone opens")
def _():
    fresh("07:20", morning_done=False, wait=3)
    launch(BANK)
    covered("MorningActivity", "Good morning")
    shot("morning")
    tap("What's on your mind")
    words = " ".join(["word%d" % i for i in range(12)])
    for _i in range(25):  # a slow emulator loses keys
        sh(f"input text '{words.replace(' ', '%s')}%s'", timeout=120)
        if _i > 8 and find("Enough."):
            break
    sh("input keyevent KEYCODE_ESCAPE")
    time.sleep(1)
    tap("Save", exact=True)
    until(lambda: "keep saved" in sh("logcat -d -s FAKE"), 15, 1, "Keep got the journal")
    until(lambda: "MorningActivity" in top()[1], 8, 0.5, "back in the ritual")
    until(lambda: find("in Keep."), 8, 1, "says it is in Keep")
    tap("Start", exact=True)
    time.sleep(2)
    shot("morning-sitting")
    launch(BANK)
    gate_up("MorningActivity")
    # Six minutes and fifty seconds later
    day = sh("date +%Y-%m-%d")
    x = sh(f"run-as {GATE} cat shared_prefs/state.xml")
    service(False)
    sh(f"am force-stop {GATE}")
    x = re.sub(r'<long name="medMs_[^>]*>', "", x).replace("</map>", f'<long name="medMs_{day}" value="410000" /></map>')
    subprocess.run(["adb", "shell", f"run-as {GATE} sh -c 'cat > shared_prefs/state.xml'"], input=x, text=True)
    service(True)
    launch(BANK)
    gate_up("MorningActivity")
    tap("Go on", exact=True)
    time.sleep(12)
    tap("Open my phone", exact=True)
    launch(BANK)
    stays(BANK, 12)


# ---- Notes

@test("A captured note lands in Keep once")
def _():
    fresh()
    sh(f"am start -n {GATE}/.HomeActivity")
    covered("HomeActivity", "Capture")
    shot("home")
    tap("A thought, a task")
    sh("input text 'buy%sstrings%sfor%sthe%sguitar'")
    sh("input keyevent KEYCODE_ESCAPE")
    time.sleep(0.8)
    tap("Save", exact=True)
    until(lambda: "guitar" in sh("logcat -d -s FAKE"), 15, 1, "Keep got the note")
    until(lambda: "HomeActivity" in top()[1], 8, 0.5, "back home")
    time.sleep(10)
    n = sh("logcat -d -s FAKE").count("keep saved")
    assert n == 1, f"saved {n} times"
    assert not find("to send"), texts()


# ---- Grey and quiet

@test("Grey and quiet come at 23:00 and leave in the morning")
def _():
    fresh("23:10")
    wait_log("Gate grey on")
    wait_log("Gate quiet on")
    assert "didn't follow" not in diag(), diag()
    z = sh("dumpsys notification --zen 2>/dev/null || dumpsys notification")
    now = z.split("manualRule")[0]  # the first block is what is in force
    for l in now.splitlines():
        if "name=Gate" in l:
            print("     ", l.strip()[:120], "...", re.sub(r".*(zenPolicy|deviceEffects)", r"\1", l)[:500])
    assert now.count("name=Gate grey") == 1 and now.count("name=Gate quiet") == 1, "leftover modes"
    assert re.search(r"name=Gate grey.*grayscale", now), "the grey mode has no grey in it"
    shot("grey-on")
    set_time("07:05", NEXT)
    wait_log("Gate quiet off")
    assert "Gate grey off" not in diag(60)
    set_time("08:31", NEXT)
    wait_log("Gate grey off")


@test("Grey comes back when its mode is switched off by hand")
def _():
    fresh("23:10")
    wait_log("Gate grey on")
    before = diag(60).count("Gate grey on")
    sh("cmd notification set_dnd off")
    time.sleep(15)
    print(diag(12))
    z = sh("dumpsys notification")
    assert re.search(r"Gate grey", z), "the mode is gone"
    r = sh(f"run-as {GATE} cat shared_prefs/state.xml")
    assert "greyModeId" in r


# ---- Protection

@test("Recent apps view closes")
def _():
    fresh()
    launch(BANK)
    stays(BANK, 1)
    sh("input keyevent KEYCODE_APP_SWITCH")
    time.sleep(3)
    shot("after-recents")
    assert not find("Clear all") and not find("Screenshot", exact=True), texts()


@test("The notification shade stays open")
def _():
    fresh()
    post("msg", "Maria")
    launch(BANK)
    stays(BANK, 1)
    sh("cmd statusbar expand-notifications")
    time.sleep(4)
    ok = find("Maria")
    shot("shade")
    sh("cmd statusbar collapse")
    post("clear")
    assert ok, "the shade closed"
    assert top()[0] == BANK, top()


PAGES = {
    "App info": f"am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:{GATE}",
    "Accessibility": f"am start -a android.settings.ACCESSIBILITY_DETAILS_SETTINGS --es android.intent.extra.COMPONENT_NAME {A11Y}",
    "Do Not Disturb access": f"am start -a android.settings.NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS -d package:{GATE}",
    "Notification access": f"am start -a android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS --es android.provider.extra.NOTIFICATION_LISTENER_COMPONENT_NAME {GATE}/{GATE}.NotifWatcher",
}


@test("Gate's pages in Settings open by day and close while its settings are closed")
def _():
    fresh("14:00")
    for name, cmd in PAGES.items():
        sh("am force-stop com.android.settings")
        print("   ", name, sh(cmd)[:200])
        time.sleep(3.5)
        print("   ", top())
        dump("com.android.settings")
        assert top()[0] == "com.android.settings", f"{name} closed by day: {top()}"
    shot("a-settings-page")
    set_time("23:30")
    home()
    time.sleep(1)
    bad = []
    for name, cmd in PAGES.items():
        sh("am force-stop com.android.settings")
        sh(cmd)
        time.sleep(3)
        try:
            until(lambda: not (find("Gate", exact=True) and top()[0] == "com.android.settings"), 8, 0.5)
        except AssertionError:
            bad.append(name)
    assert not bad, f"still open: {bad}"
    sh("am force-stop com.android.settings")
    sh(f"am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:{BANK}")
    stays("com.android.settings", 4)
    sh("am start -a android.settings.ACCESSIBILITY_SETTINGS")
    stays("com.android.settings", 4)


@test("Gate's own settings: open by day, closed after it stopped you")
def _():
    fresh("14:00", wait=15)
    launch(GATE, cls=".MainActivity")
    gate_up("MainActivity")
    until(lambda: find("Your week"), 6, 1, "settings open")
    shot("settings-1")
    for i in range(2, 7):
        sh(f"input swipe {lib.W // 2} {int(lib.H * .8)} {lib.W // 2} {int(lib.H * .15)} 300")
        time.sleep(1)
        shot(f"settings-{i}")
    home()
    launch(IG)
    gate_up("GateActivity")
    home()
    launch(GATE, cls=".MainActivity")
    until(lambda: find("settings are closed"), 8, 1, "settings closed")
    tap("Ask to open them")
    until(lambda: find("Opening in"), 5, 1)
    shot("settings-closed")
    tap("Health and emergency exit")
    gate_up("HealthActivity")
    shot("health")
    assert find("Everything works"), texts()[:12]


@test("Every screen can be read in dark mode")
def _():
    fresh("14:00", wait=15)
    sh("cmd uimode night yes")
    try:
        launch(IG)
        covered("GateActivity", "What are you here for")
        shot("dark-gate")
        home()
        launch(GATE, cls=".HomeActivity")
        covered("HomeActivity", "Capture")
        shot("dark-home")
        launch(GATE, cls=".AppsActivity")
        launch(GATE, cls=".HealthActivity")
        time.sleep(3)
        shot("dark-health")
    finally:
        sh("cmd uimode night no")


@test("Settings survive leaving the screen")
def _():
    fresh("14:00", people="Maria", sites="instagram.com\nyoutube.com")
    launch(GATE, cls=".MainActivity")
    until(lambda: find("Your week"), 8, 1)
    home()
    time.sleep(1)
    assert cfg_pref("people") == "Maria", cfg_pref("people")
    assert "youtube.com" in cfg_pref("sites"), cfg_pref("sites")
    launch(GATE, cls=".MainActivity")
    until(lambda: find("Your week"), 8, 1)
    time.sleep(1)
    assert cfg_pref("feedMin") == "55", cfg_pref("feedMin")


@test("Home says what is missing, with a button")
def _():
    fresh()
    sh(f"cmd notification disallow_listener {GATE}/{GATE}.NotifWatcher")
    try:
        launch(GATE, cls=".HomeActivity")
        until(lambda: find("Allow notification access"), 8, 1, "the fix button")
        shot("home-missing")
    finally:
        sh(f"cmd notification allow_listener {GATE}/{GATE}.NotifWatcher")


@test("With the computer step done, Gate switches itself back on")
def _():
    sh(f"pm grant {GATE} android.permission.WRITE_SECURE_SETTINGS")
    try:
        fresh("23:30")
        service(False)
        until(lambda: "GateService" in sh("settings get secure enabled_accessibility_services"), 75, 2, "switched back on")
    finally:
        sh(f"pm revoke {GATE} android.permission.WRITE_SECURE_SETTINGS")


@test("Gate comes back when its process is killed, and the break goes on")
def _():
    fresh(wait=15, state=lambda: lock("break", 3))
    launch(BANK)
    gate_up("CooldownActivity")
    home()
    sh(f"su 0 kill -9 $(pidof {GATE})")
    time.sleep(8)
    launch(BANK)
    gate_up("CooldownActivity", 20)


# ---- The browser

if FF in PKGS:
    def onboard():
        """Click through Firefox's welcome pages once."""
        visit("https://example.com")
        time.sleep(15)
        for _i in range(12):
            nodes = screen()
            if find("Tabs Open", nodes):
                return
            for b in ("Cancel", "Continue", "Not now", "Skip", "Start browsing", "Close", "Dismiss", "Accept"):
                n = find(b, nodes, exact=True)
                if n:
                    print("    welcome page:", b)
                    l, t, r, bo = n["b"]
                    sh(f"input tap {(l + r) // 2} {(t + bo) // 2}")
                    break
            time.sleep(3)
        print("    toolbar never came:", texts()[:30])

    def visit(url):
        sh(f"am start -a android.intent.action.VIEW -d '{url}' -p {FF}")

    service(False)
    onboard()
    shot("firefox-ready")

    @test("Firefox: an ordinary site is left alone, Instagram is stopped")
    def _():
        fresh(wait=3)
        visit("https://example.com")
        time.sleep(20)
        shot("firefox-example")
        dump(FF)
        stays(FF, 3)
        visit("https://www.instagram.com/")
        covered("GateActivity", "What are you here for")
        shot("firefox-instagram")
        tap("Back to what I was doing")
        time.sleep(7)
        shot("firefox-after-back")
        print("   after back:", top())
        assert top()[0] != GATE, f"trapped at {top()}"  # Firefox itself leaves when a link's only page goes back
        assert not find("instagram.com. Search"), "still on Instagram"
        assert "2 of 5" not in diag(), "leaving counted as an opening"

    @test("Firefox: the gate waits for an answer as long as it takes")
    def _():
        fresh(wait=15)
        visit("https://www.instagram.com/")
        gate_up("GateActivity", 40)
        until(lambda: find("Pick a reason above"), 30, 1, "the countdown to end")
        time.sleep(12)
        tap("Look something up")
        tap("Open for 5 min")
        stays(FF, 20)
        assert "didn't come up" not in diag() and "try 2" not in diag(), diag()

    @test("Firefox: opened at the gate, the page stays, then time is up")
    def _():
        fresh(wait=3, feedMin=1)
        visit("https://www.instagram.com/")
        gate_up("GateActivity", 40)
        until(lambda: find("What are you here for"), 15, 1, "the question")
        time.sleep(3)
        tap("Look something up")
        tap("Open for 1 min")
        stays(FF, 25)
        gate_up("GateActivity", 70)
        shot("firefox-time-up")

    @test("Firefox: the tab overview and the start page are not pages")
    def _():
        fresh(wait=3)
        visit("https://example.com")
        time.sleep(6)
        n = find("Tabs Open")
        assert n, texts()
        for i in range(3):
            n = find("Tabs Open")
            if not n:
                break
            l, t, r, b = n["b"]
            sh(f"input tap {(l + r) // 2} {(t + b) // 2}")
            time.sleep(3)
            if i == 0:
                shot("firefox-tabs")
                dump(FF)
            assert top()[0] == FF, top()
            sh("input keyevent KEYCODE_BACK")
            time.sleep(2)
        assert "pages in a minute" not in diag(), diag()
        assert not find("pages in a minute"), texts()

    @test("Firefox: ten new tabs in a minute start the break")
    def _():
        fresh(wait=3)
        for i in range(12):
            visit(f"https://example.com/?n={i}")
            time.sleep(2.2)
            if top()[0] == GATE:
                break
        gate_up("CooldownActivity", 10)
        shot("firefox-break")


# ---- Updates and restarts, last because they take the phone apart

OLD = sorted(glob.glob("/tmp/apks/old/*.apk"))
NEW = [a for a in glob.glob("/tmp/apks/app-debug.apk")]
if OLD and NEW:
    @test("Updating over v0.14 keeps notes, people and settings")
    def _():
        service(False)
        adb("uninstall", GATE)
        print("   old:", adb("install", OLD[-1]).stdout.strip())
        sh(f"am start -n {GATE}/.HomeActivity")
        time.sleep(3)
        sh(f"am force-stop {GATE}")
        d = f"/data/data/{GATE}"
        u = sh(f"su 0 stat -c %U {d}")
        cfg = ('<map><string name="people">Maria\nMum</string><string name="vips">Mum, 306912345678</string>'
               '<string name="sites">instagram.com\nmysite.com</string><int name="wait" value="9" />'
               '<string name="modes">{"com.whatsapp":2,"com.instagram.android":1,"com.example.bank":3}</string></map>')
        for path, body in ((f"{d}/shared_prefs/cfg.xml", cfg),
                           (f"{d}/files/notes.jsonl", '{"t":1766000000000,"s":"Capture","x":"old note"}\n')):
            subprocess.run(["adb", "shell", f"su 0 sh -c 'cat > {path}; chown {u}:{u} {path}; restorecon {path}'"],
                           input=body, text=True)
        r = adb("install", "-r", "-g", NEW[0])
        print("   new:", (r.stdout + r.stderr).strip())
        assert "Success" in r.stdout, r.stdout + r.stderr
        sh(f"cmd notification allow_listener {GATE}/{GATE}.NotifWatcher; cmd notification allow_dnd {GATE}")
        sh(f"am start -n {GATE}/.HomeActivity")
        gate_up("HomeActivity")
        wait_log("Updated to rules version")
        assert "FAILED" not in diag(), diag()
        assert "Maria" in cfg_pref("people") and "+306912345678" in cfg_pref("vips"), cfg_pref("vips")
        assert "mysite.com" in cfg_pref("sites") and "tiktok.com" in cfg_pref("sites"), cfg_pref("sites")
        assert "old note" in sh(f"run-as {GATE} cat files/notes.jsonl")
        service(True)
        launch(IG)
        gate_up()


@test("After a restart Gate is back and a lock goes on")
def _():
    fresh(wait=3, morningOn=False, nightOn=False, state=lambda: lock("msg_" + WA, 20))
    adb("reboot", timeout=120)
    time.sleep(20)
    adb("wait-for-device", timeout=300)
    until(lambda: sh("getprop sys.boot_completed") == "1", 400, 3, "boot")
    time.sleep(25)
    adb("root")
    time.sleep(3)
    adb("wait-for-device")
    sh("input keyevent 82; wm dismiss-keyguard")
    until(lambda: "GateService" in sh("dumpsys accessibility | grep -A3 'Bound services'"), 60, 2, "service bound")
    launch(WA)
    covered("GateActivity", "is shut until")
    home()
    launch(IG)
    gate_up("GateActivity", 10)


print(sh("cat /proc/loadavg"))
sys.exit(summary())
