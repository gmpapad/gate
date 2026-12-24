"""End-to-end tests on a running emulator. Usage: python3 run.py  (ONLY=regex to pick tests)"""
import os, sys, time, re
import lib
from lib import *

lib.W, lib.H = size()
API = int(sh("getprop ro.build.version.sdk"))
print("Android", sh("getprop ro.build.version.release"), "API", API, lib.W, lib.H, flush=True)

IG, WA, KEEP, BANK, VINTED = ("com.instagram.android", "com.whatsapp", "com.google.android.keep",
                              "com.example.bank", "fr.vinted")
FF = "org.mozilla.firefox"
CALL = f"{FAKE}.VoipActivity"
DIALER = "com.google.android.dialer" if "com.google.android.dialer" in sh("pm list packages") else "com.android.dialer"


def post(what, who="Maria", n=1, pkg=WA):
    sh(f"am broadcast -n {pkg}/{FAKE}.PostReceiver --es what {what} --es from '{who}' --ei n {n}")
    time.sleep(1.2)


def grey_on():
    z = sh("dumpsys color_display")
    m = re.search(r"[Gg]lobal saturation:?\s*\n?\s*(?:Activated: (\w+))?", z)
    sat = re.search(r"SaturationController|saturation", z)
    act = sh("dumpsys notification | grep -i -A3 'Gate grey' | head -40")
    return z, act


@test("Gate screen covers Instagram, and opens it after the wait")
def _():
    fresh(wait=3)
    launch(IG)
    gate_up("GateActivity")
    shot("gate-wait")
    time.sleep(3)
    tap("Look something up")
    tap("5 min", exact=True)
    tap("Open anyway")
    stays(IG, 5)


@test("Thirty tries: a blocked app never stays open")
def _():
    fresh(wait=15, loopOn=False)
    for i in range(30):
        launch(IG if i % 2 else VINTED)
        time.sleep(0.4 if i % 3 else 1.2)
        gate_up(secs=6)
        if i % 4 == 0:
            home()


@test("An app that is already open when the service starts gets covered")
def _():
    fresh(wait=15)
    service(False)
    launch(IG)
    until(lambda: top()[0] == IG, 8)
    service(True)
    gate_up("GateActivity", 14)


@test("WhatsApp: three opens, the fourth shuts it and the feeds")
def _():
    fresh(wait=3)
    for i in range(3):
        launch(WA)
        stays(WA, 2)
        if i == 2:
            time.sleep(1)
            shot("nudge-third-open")
        home()
        time.sleep(1)
    launch(WA)
    gate_up("GateActivity")
    shot("messages-shut")
    assert find("shut"), texts()
    home()
    launch(IG)
    gate_up("GateActivity")
    assert find("shut"), texts()
    assert not find("Open anyway"), "feeds can still be opened"


@test("Calls get through while WhatsApp is shut, and the call screen stays")
def _():
    fresh(wait=3)
    for i in range(3):
        launch(WA); until(lambda: top()[0] == WA, 8); home()
    launch(WA); gate_up(); home()
    post("call", "Unknown number")
    launch(WA, cls=CALL)
    stays(WA, 25)
    post("clear")


@test("Five openings of blocked apps start the break")
def _():
    fresh(wait=15)
    for i in range(4):
        launch(IG if i % 2 else VINTED); gate_up("GateActivity"); home()
    launch(IG)
    gate_up("CooldownActivity")
    shot("break")
    home()
    launch(BANK)
    gate_up("CooldownActivity")
    home()
    sh(f"am start -a android.intent.action.DIAL")
    stays(DIALER, 5)


@test("Night lock: ordinary apps shut, phone and call screen open")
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
    assert top()[0] != GATE, f"covered by {top()}"


@test("Morning ritual: journal, Keep, timer, then the phone opens")
def _():
    fresh("07:20", morning_done=False, wait=3)
    launch(BANK)
    gate_up("MorningActivity")
    shot("morning")
    tap("What's on your mind")
    words = " ".join(["word%d" % i for i in range(30)])
    for _i in range(4):
        sh(f"input text '{words.replace(' ', '%s')}%s'", timeout=120)
    sh("input keyevent KEYCODE_ESCAPE")
    time.sleep(1)
    tap("Save", scroll=True)
    until(lambda: "keep saved" in sh("logcat -d -s FAKE"), 15, 1, "Keep got the journal")
    until(lambda: "MorningActivity" in top()[1], 8, 0.5, "back in the ritual")
    tap("Start", exact=True)
    time.sleep(2)
    shot("morning-sitting")
    launch(BANK)
    gate_up("MorningActivity")


@test("A captured note lands in Keep once")
def _():
    fresh()
    sh(f"am start -n {GATE}/.HomeActivity")
    gate_up("HomeActivity")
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


@test("Grey comes on at 23:00, survives being switched off, and leaves at 08:30")
def _():
    fresh("23:10")
    sh(f"cmd notification allow_dnd {GATE}")
    until(lambda: "Grey mode on" in diag(), 25, 1, "grey switched on")
    print(sh("dumpsys color_display | head -60"))
    print(sh("dumpsys notification | grep -i -B2 -A6 'gate' | head -80"))
    shot("grey-on")
    set_time("08:31", "2026-12-29")
    until(lambda: "Grey mode off" in diag(), 25, 1, "grey switched off")


@test("Recent apps view closes")
def _():
    fresh()
    launch(BANK); stays(BANK, 1)
    sh("input keyevent KEYCODE_APP_SWITCH")
    time.sleep(3)
    shot("after-recents")
    assert not find("Clear all") and not find("Screenshot", exact=True), texts()


if FF in sh("pm list packages"):
    @test("Firefox: Instagram is stopped, an ordinary site is not")
    def _():
        fresh(wait=3)
        sh(f"am start -a android.intent.action.VIEW -d https://example.com -p {FF}")
        time.sleep(20)
        shot("firefox-example")
        nodes = screen()
        for n in nodes:
            if n["p"] == FF:
                print("   ", {k: n[k] for k in ("t", "d", "i", "b") if k in n})
        stays(FF, 3)
        sh(f"am start -a android.intent.action.VIEW -d https://www.instagram.com/ -p {FF}")
        gate_up("GateActivity", 40)
        shot("firefox-instagram")
        tap("Back to what I was doing")
        time.sleep(4)
        shot("firefox-after-back")
        print("   after back:", top())

print(sh("cat /proc/loadavg"))
sys.exit(summary())
