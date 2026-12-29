"""Small helpers to drive the emulator. Everything goes through adb."""
import base64, json, os, re, subprocess, time, traceback

OUT = os.environ.get("OUT", "/tmp/device-out")
os.makedirs(OUT, exist_ok=True)
GATE = "com.gmpapadopoulos.gate"
A11Y = f"{GATE}/{GATE}.GateService"
FAKE = "com.gmpapadopoulos.fake"
results = []
_shot = [0]


def adb(*a, timeout=60):
    return subprocess.run(["adb", *a], capture_output=True, text=True, timeout=timeout,
                          errors="replace")


def sh(cmd, timeout=60):
    r = adb("shell", cmd, timeout=timeout)
    return (r.stdout + r.stderr).strip()


def top():
    m = re.search(r"topResumedActivity=ActivityRecord\{\S+ \S+ ([^\s/]+)/(\S+)", sh("dumpsys activity activities"))
    return (m.group(1), m.group(2)) if m else ("", "")


def screen():
    s = sh("am instrument -w com.gmpapadopoulos.driver/.Dump")
    m = re.search(r"dump=(\S+)", s)
    if not m:
        print("  dump failed:", s[:300])
        return []
    return json.loads(base64.b64decode(m.group(1)))


def texts(nodes=None):
    return [x for n in (nodes if nodes is not None else screen()) if n["v"] for x in (n.get("t"), n.get("d")) if x]


def find(text, nodes=None, exact=False, clickable=False):
    for n in nodes if nodes is not None else screen():
        if not n["v"] or (clickable and not n["k"]):
            continue
        for x in (n.get("t"), n.get("d")):
            if x and (x == text if exact else text.lower() in x.lower()):
                return n
    return None


def tap(text, exact=False, scroll=True, tries=6):
    for k in range(tries):
        n = find(text, exact=exact)
        if n:
            l, t, r, b = n["b"]
            if b > t and t < H - 60:
                sh(f"input tap {(l + r) // 2} {(t + b) // 2}")
                time.sleep(0.7)
                return n
        if scroll:
            sh(f"input swipe {W // 2} {int(H * .75)} {W // 2} {int(H * .35)} 250")
        time.sleep(0.6)
    raise AssertionError(f"could not find '{text}' on screen: {texts()[:40]}")


def size():
    m = re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1]
    return int(m[0]), int(m[1])


W, H = 1080, 2400


def shot(name):
    _shot[0] += 1
    p = f"{OUT}/{_shot[0]:02d}-{name}.png"
    with open(p, "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout)
    subprocess.run(["convert", p, "-resize", "33%", p.replace(".png", ".jpg")], check=False)
    if os.path.exists(p.replace(".png", ".jpg")):
        os.remove(p)


def until(fn, secs=12, every=0.5, what=""):
    end = time.time() + secs
    last = None
    while time.time() < end:
        last = fn()
        if last:
            return last
        time.sleep(every)
    raise AssertionError(f"timed out: {what}; top={top()}")


def home():
    sh("input keyevent KEYCODE_HOME")
    time.sleep(1.2)


def launch(pkg, extra="", cls=None):
    if cls:
        return sh(f"am start -n {pkg}/{cls} {extra}")
    return sh(f"am start -n {pkg}/{FAKE}.MainActivity {extra}")


def gate_up(cls=None, secs=6):
    until(lambda: top()[0] == GATE and (cls is None or cls in top()[1]), secs, 0.3, f"Gate screen {cls or ''}")
    time.sleep(0.5)


def stays(pkg, secs=4):
    """The app opens and is still there after a while."""
    until(lambda: top()[0] == pkg, 8, 0.3, f"{pkg} on top")
    end = time.time() + secs
    while time.time() < end:
        t = top()[0]  # empty for a moment between two apps
        assert t in (pkg, ""), f"{pkg} was covered by {top()}"
        time.sleep(0.5)


def diag(n=40):
    return sh(f"run-as {GATE} tail -n {n} files/diag.log")


def pref(key):
    m = re.search(rf'name="{re.escape(key)}"(?: value="([^"]*)"\s*/>|>([^<]*)<)', sh(f"run-as {GATE} cat shared_prefs/state.xml"))
    return (m.group(1) or m.group(2)) if m else None


def cfg_pref(key):
    x = sh(f"run-as {GATE} cat shared_prefs/cfg.xml")
    m = re.search(rf'name="{re.escape(key)}"(?: value="([^"]*)"\s*/>|>([^<]*)<)', x)
    return (m.group(1) or m.group(2)) if m else None


def lock(name, minutes):
    """State for one of Gate's timers, as if it had just started."""
    ms = int(minutes * 60000)
    up = int(float(sh("cat /proc/uptime").split()[0]) * 1000)
    return {f"lk_dur_{name}": ms, f"lk_mark_{name}": up, f"lk_end_{name}": int(sh("date +%s")) * 1000 + ms}


def wait_log(text, secs=20):
    until(lambda: text in diag(60), secs, 1, f"'{text}' in Gate's log")


def set_time(hhmm, day="2026-12-28"):
    y, mo, d = day.split("-")
    sh(f"su 0 date {mo}{d}{hhmm.replace(':', '')}{y}.00")
    sh("su 0 am broadcast -a android.intent.action.TIME_SET >/dev/null")
    time.sleep(1)


def edit_state(**longs):
    """Changes numbers in Gate's saved state while it isn't running."""
    x = sh(f"run-as {GATE} cat shared_prefs/state.xml")
    service(False)
    sh(f"am force-stop {GATE}")
    for k, v in longs.items():
        x = re.sub(rf'<long name="{k}"[^>]*>', "", x).replace("</map>", f'<long name="{k}" value="{v}" /></map>')
    subprocess.run(["adb", "shell", f"run-as {GATE} sh -c 'cat > shared_prefs/state.xml'"], input=x, text=True)
    service(True)


def is_admin():
    return f"{GATE}/" in sh("dumpsys device_policy | grep -A30 'Enabled Device Admins'")


def service(on=True):
    sh(f"settings put secure enabled_accessibility_services '{A11Y if on else ''}'")
    sh(f"settings put secure accessibility_enabled {1 if on else 0}")
    if on:
        until(lambda: "GateService" in sh("dumpsys accessibility | grep -A3 'Bound services'"), 15, 0.5, "service bound")
        time.sleep(1.5)


def fresh(time_="14:00", morning_done=True, admin=True, day=None, **cfg):
    """Clean Gate state, service running, home screen showing."""
    # Android restarts Gate at once while it may read notifications, and Gate would then write its
    # old state over the new one.
    sh(f"cmd notification disallow_listener {GATE}/{GATE}.NotifWatcher")
    service(False)
    sh(f"am force-stop {GATE}")
    for p in ("com.whatsapp", "com.instagram.android", "fr.vinted", "com.google.android.keep", "com.example.bank",
              "com.getsomeheadspace.android", "com.android.settings"):
        sh(f"am force-stop {p}")
    sh("run-as com.google.android.keep rm -f shared_prefs/notes.xml; settings delete global fake_keep")
    for k in ("accessibility_button_targets", "accessibility_shortcut_target_service"):
        sh(f"settings delete secure {k}")
    set_time(time_, *([day] if day else []))
    day = sh("date +%Y-%m-%d")
    boot = sh("settings get global boot_count")
    st = "<map><boolean name=\"init\" value=\"true\" />"
    state = cfg.pop("state", {})
    if callable(state):
        state = state()  # timers need the clock that was just set
    for k in list(state):
        if k.startswith("lk_dur_"):
            st += f'<int name="lk_boot_{k[7:]}" value="{boot}" />'
    if not state.get("unarmed"):
        st += '<boolean name="armed" value="true" /><boolean name="askedNotes" value="true" />'
    state = {k: v for k, v in state.items() if k != "unarmed"}
    if morning_done:
        st += f'<string name="morningDone">{day}</string>'
    for k, v in state.items():
        st += f'<long name="{k}" value="{v}" />' if isinstance(v, int) else f'<string name="{k}">{v}</string>'
    st += "</map>"
    c = "<map>"
    for k, v in cfg.items():
        c += (f'<boolean name="{k}" value="{str(v).lower()}" />' if isinstance(v, bool)
              else f'<int name="{k}" value="{v}" />' if isinstance(v, int)
              else f'<string name="{k}">{v}</string>')
    c += "</map>"
    sh("settings put global auto_time 1; settings put global auto_time_zone 1")
    sh(f"run-as {GATE} mkdir -p shared_prefs files; run-as {GATE} rm -f shared_prefs/stats.xml")
    for name, body in (("state", st), ("cfg", c)):
        subprocess.run(["adb", "shell", f"run-as {GATE} sh -c 'cat > shared_prefs/{name}.xml'"], input=body, text=True)
    sh(f"run-as {GATE} rm -f files/diag.log files/notes.jsonl files/log.jsonl")
    sh(f"am force-stop {GATE}")
    home()
    sh(f"cmd notification allow_listener {GATE}/{GATE}.NotifWatcher")
    service(True)
    if admin:
        sh(f"dpm set-active-admin --user 0 {GATE}/.AdminReceiver")
    adb("logcat", "-c")


def test(name):
    def deco(fn):
        only = os.environ.get("ONLY")
        if only and not re.search(only, name):
            return fn
        print(f"\n=== {name}", flush=True)
        t0 = time.time()
        try:
            fn()
            results.append((name, "PASS", ""))
            print(f"  PASS ({time.time() - t0:.0f}s)", flush=True)
        except Exception as e:
            shot("FAIL-" + re.sub(r"\W+", "-", name)[:50])
            results.append((name, "FAIL", str(e)[:400]))
            print("  FAIL:", str(e)[:600])
            if not isinstance(e, AssertionError):
                traceback.print_exc()
            print("  gate log:\n   ", diag(18).replace("\n", "\n    "), flush=True)
        return fn
    return deco


def summary():
    bad = [r for r in results if r[1] != "PASS"]
    lines = [f"{r[1]}  {r[0]}" + (f"  ->  {r[2]}" if r[2] else "") for r in results]
    crashes = sh("logcat -d -b crash | grep -A12 com.gmpapadopoulos.gate | head -60")
    text = "\n".join(lines) + f"\n\n{len(results) - len(bad)} of {len(results)} passed\n" + (
        "\nCRASHES IN GATE:\n" + crashes if crashes else "\nNo crashes in Gate.\n")
    open(f"{OUT}/results.txt", "w").write(text)
    print("\n" + text)
    return 1 if bad or crashes else 0
