package com.gmpapadopoulos.gate;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Notices which app (or which site in a browser) comes to the front, and shows the gate when needed.
 */
public class GateService extends AccessibilityService {

    static volatile GateService instance;
    static volatile String lastAddress = "";
    static volatile String lastFgPkg = "";
    static volatile long lastFgAt;

    /** Key (package name, or "site:" + site) -> wall-clock time until which it's open. */
    static final Map<String, Long> openUntil = new ConcurrentHashMap<>();
    /** Key -> wall-clock time. Lets the next open through once, right after passing the gate. */
    static final Map<String, Long> passOnce = new ConcurrentHashMap<>();

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, Boolean> activityCache = new HashMap<>();
    private final Map<String, Runnable> expiryTasks = new HashMap<>();
    private final Runnable browserRecheck = this::checkBrowserNow;

    private String fgPkg;
    private final TabPace tabs = new TabPace();
    private Nudge nudge;

    /** Continuous time in the app on screen, screen-on time only. */
    private long stayMs;
    private long lastTickAt;
    private int nudgedMinute;
    /** What you said you came for, and for how long, per opened app or site. */
    static final Map<String, String> openReason = new ConcurrentHashMap<>();
    static final Map<String, Long> openSince = new ConcurrentHashMap<>();
    private final Set<String> halfNudged = new HashSet<>();

    /** Android says a mode changed: put grey back at once instead of at the next check. */
    private final android.content.BroadcastReceiver modeWatcher = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context c, Intent i) {
            handler.postDelayed(GateService.this::enforceGray, 400);
        }
    };
    private long browserCheckedAt;
    private long siteCooldownUntil;
    private long lastGateAt;
    private String lastGateKey;

    /**
     * The app Gate is holding a screen over right now. While it stays on top without permission,
     * Gate keeps re-showing its screen and, if that fails twice, sends you Home.
     */
    private String blockedPkg;
    private Intent lastScreen;
    private int screenTries;
    private final Runnable verifyTask = this::verifyBlocked;

    private final Runnable tickTask = new Runnable() {
        @Override
        public void run() {
            tick();
            handler.postDelayed(this, 10_000);
        }
    };

    @Override
    protected void onServiceConnected() {
        instance = this;
        long lastAlive = Rules.st(this).getLong("aliveA11y", 0);
        long nowWall = System.currentTimeMillis();
        if (lastAlive > 0 && nowWall - lastAlive > 90_000) {
            Diag.log(this, "Gate service was off for about " + ((nowWall - lastAlive) / 60_000) + " min");
        }
        Diag.log(this, "Gate service connected");
        nudge = new Nudge(this, handler);
        try {
            android.content.IntentFilter f = new android.content.IntentFilter(
                    android.app.NotificationManager.ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED);
            f.addAction(android.app.NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED);
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                registerReceiver(modeWatcher, f, RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(modeWatcher, f);
            }
        } catch (Throwable t) {
            Diag.e(this, "watch modes", t);
        }
        RepairReceiver.arm(this);
        Rules.init(this);
        // Whatever is on screen right now gets judged at once, without waiting for the next switch.
        handler.postDelayed(() -> reconcile(false), 500);
        Keeper.watch(this);
        Keeper.repair(this);
        handler.removeCallbacks(tickTask);
        handler.post(tickTask);
    }

    /** Every 10 seconds: keep grayscale in line, and catch a rule that starts while you're in an app. */
    private void tick() {
        Rules.st(this).edit().putLong("aliveA11y", System.currentTimeMillis()).apply();
        enforceGray();
        Quiet.apply(this, Quiet.wanted(this));
        Keeper.repair(this);
        if (usable()) {
            long now = SystemClock.elapsedRealtime();
            stayMs += Math.min(15_000, Math.max(0, now - lastTickAt));
            lastTickAt = now;
            reconcile(true);
            checkBrowserNow(); // a still page sends no events, so look here too
            midwayNudges();
        } else {
            stayMs = 0; // screen off or locked: that stay is over
            nudgedMinute = 0;
            lastTickAt = SystemClock.elapsedRealtime();
        }
    }

    /** Screen on and unlocked. Nothing gets judged or shown on the lock screen. */
    private boolean usable() {
        android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
        android.app.KeyguardManager km = getSystemService(android.app.KeyguardManager.class);
        return (pm == null || pm.isInteractive()) && (km == null || !km.isKeyguardLocked());
    }

    /** Popups in the middle of a stay: halfway through a feed, and at long stretches elsewhere. */
    private void midwayNudges() {
        Config.Snapshot s = Config.get(this);
        String pkg = fgPkg;
        if (!s.nudgeOn || pkg == null || pkg.equals(getPackageName()) || pkg.equals(blockedPkg)) return;

        String key = pkg;
        boolean browser = Browsers.isBrowser(pkg);
        if (browser) {
            String site = s.matchSite(lastAddress);
            if (site != null) key = "site:" + site;
        }
        Long until = openUntil.get(key);
        Long since = openSince.get(key);
        long now = System.currentTimeMillis();
        if (until != null && since != null && until > now) {
            if (now - since >= (until - since) / 2 && halfNudged.add(key + since)) {
                String why = openReason.get(key);
                String name = key.startsWith("site:") ? key.substring(5) : Ui.label(this, pkg);
                nudge.show(name, "Halfway. " + Rules.minutes(until - now) + " min left on " + name + ".",
                        why == null ? "" : "You came to: " + why.toLowerCase(Locale.ROOT) + ". Done?",
                        false, false);
            }
            return;
        }
        int minute = (int) (stayMs / 60_000);
        if (minute == nudgedMinute) return;
        boolean messaging = s.mode(pkg) == Config.PEOPLE;
        if (!messaging && !browser) return;
        nudgedMinute = minute;
        if (!Nudge.due(messaging, minute)) return;
        String name = Ui.label(this, pkg);
        nudge.show(name, minute + " minutes in " + name + ".",
                messaging ? "If it's a real conversation, carry on. A call might be quicker."
                        : "Still on what you opened it for?", messaging, false);
    }

    /** The app actually on screen, read from the window itself. Null for shades, keyboards, dialogs. */
    private String topPkg() {
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null || root.getPackageName() == null) return fgPkg; // can't tell, trust the last event
            String p = root.getPackageName().toString();
            return Config.PASS_THROUGH.contains(p) ? null : p; // shade, keyboard, dialog: leave it alone
        } catch (Throwable t) {
            Diag.e(this, "read the app on screen", t);
            return null;
        }
    }

    /**
     * Checks the app on screen against the rules, whatever events arrived or didn't. Catches a missed
     * switch, a rule that started while you were inside an app, and an app left open after a restart.
     */
    private void reconcile(boolean periodic) {
        if (!usable()) return;
        String top = topPkg();
        if (top == null || top.equals(getPackageName())) return;
        if (!top.equals(fgPkg)) {
            Diag.log(this, "Missed a switch, now on " + top);
            // After a restart this is an app you were already in. Later on it is a real opening.
            onForeground(top, "", periodic);
            return;
        }
        if (top.equals(blockedPkg)) {
            Diag.log(this, "Still on screen, judging again: " + top);
            onForeground(top, "", false); // the rule may have ended or changed since
            return;
        }
        if (Rules.emergencyActive(this)) return;
        String rule = Rules.blockFor(this, top);
        if (rule != null) {
            blockedPkg = top;
            showRule(rule);
            return;
        }
        if (periodic) {
            Config.Snapshot s = Config.get(this);
            if (s.mode(top) == Config.PEOPLE && Rules.messagingLockLeft(this, top) > 0
                    && !NotifWatcher.callActive(top) && !travelling()) {
                onForeground(top, "", false);
            }
        }
    }

    private void enforceGray() {
        Gray.apply(this, Rules.grayWanted(this));
    }

    private boolean travelling() {
        return System.currentTimeMillis() < Rules.travelUntil(this);
    }

    @Override
    public void onInterrupt() {
        Diag.log(this, "Android interrupted the Gate service");
    }

    @Override
    public void onDestroy() {
        Diag.log(this, "Gate service stopped");
        if (nudge != null) nudge.remove();
        try {
            unregisterReceiver(modeWatcher);
        } catch (Throwable ignored) {
            // it was never registered
        }
        // Grey and quiet stay as they are: a stopped service must not lift them. The repair alarm
        // puts the original settings back when their hours end, even if Gate stays off.
        if (instance == this) instance = null;
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent ev) {
        if (ev == null || ev.getPackageName() == null) return;
        String pkg = ev.getPackageName().toString();
        int type = ev.getEventType();

        if (RECENTS_HOSTS.contains(pkg) && isRecents(ev)) {
            closeRecents();
            return;
        }

        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && !Config.PASS_THROUGH.contains(pkg)
                && isActivity(pkg, ev.getClassName())) {
            onForeground(pkg, ev.getClassName().toString());
        }

        if (KeepLink.pending() && KeepLink.PKG.equals(pkg)) watchKeep();

        if (Browsers.isBrowser(pkg) && pkg.equals(fgPkg)) {
            handler.removeCallbacks(browserRecheck);
            if (SystemClock.uptimeMillis() - browserCheckedAt > 500) checkBrowserNow();
            else handler.postDelayed(browserRecheck, 600);
        }
    }

    private final Runnable keepTask = this::watchKeep;

    /** While a note is on its way to Keep: look for its Save button. Nothing else in Keep is read. */
    void watchKeep() {
        handler.removeCallbacks(keepTask);
        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
        } catch (Throwable t) {
            Diag.e(this, "look at Keep", t);
        }
        if (!KeepLink.advance(this, root)) handler.postDelayed(keepTask, 500);
    }

    /** Apps that draw the recent-apps view on a Pixel and on stock Android. */
    private static final Set<String> RECENTS_HOSTS = new HashSet<>(java.util.Arrays.asList(
            "com.google.android.apps.nexuslauncher", "com.android.launcher3", "com.android.systemui"));
    private long recentsCheckedAt;
    private long recentsClosedAt;

    /**
     * The recent-apps view shows a live picture of every app, WhatsApp chats included, and lets you
     * jump straight back in. Gate closes it as soon as it appears. App switching goes through Home.
     */
    private boolean isRecents(AccessibilityEvent ev) {
        CharSequence cls = ev.getClassName();
        if (cls != null && cls.toString().contains("RecentsActivity")) return true;
        long t = SystemClock.uptimeMillis();
        if (t - recentsCheckedAt < 250) return false;
        recentsCheckedAt = t;
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null || root.getPackageName() == null
                    || !RECENTS_HOSTS.contains(root.getPackageName().toString())) return false;
            String p = root.getPackageName().toString();
            for (String id : new String[]{"clear_all", "action_screenshot", "overview_actions_view"}) {
                if (!root.findAccessibilityNodeInfosByViewId(p + ":id/" + id).isEmpty()) return true;
            }
            return !root.findAccessibilityNodeInfosByText("Clear all").isEmpty();
        } catch (Throwable e) {
            return false;
        }
    }

    private void closeRecents() {
        if (Rules.emergencyActive(this)) return;
        long t = SystemClock.uptimeMillis();
        if (t - recentsClosedAt < 700) return;
        recentsClosedAt = t;
        performGlobalAction(GLOBAL_ACTION_HOME);
        GateLog.add(this, GateLog.RECENTS, "Recent apps", null, 0);
    }

    private boolean isActivity(String pkg, CharSequence cls) {
        if (cls == null) return false;
        String key = pkg + "/" + cls;
        Boolean b = activityCache.get(key);
        if (b == null) {
            try {
                getPackageManager().getActivityInfo(new ComponentName(pkg, cls.toString()), 0);
                b = true;
            } catch (PackageManager.NameNotFoundException e) {
                b = false;
            } catch (Throwable t) {
                b = false;
            }
            activityCache.put(key, b);
        }
        return b;
    }

    private void onForeground(String pkg, String cls) {
        if (pkg.equals(fgPkg)) {
            // The same app again. Normally nothing to do, unless Gate is supposed to be covering it.
            if (pkg.equals(blockedPkg)) onForeground(pkg, cls, false);
            return;
        }
        onForeground(pkg, cls, true);
    }

    /**
     * The one place where an app on screen is judged. entry = a real switch into the app, which
     * counts toward the limits; false = a re-check after a restart or a missed event, which doesn't.
     */
    private void onForeground(String pkg, String cls, boolean entry) {
        if (!pkg.equals(fgPkg)) {
            if (fgPkg != null && !fgPkg.equals(blockedPkg) && Config.get(this).mode(fgPkg) == Config.PEOPLE) {
                Rules.markMessagesSeen(this, fgPkg);
            }
            stayMs = 0;
            nudgedMinute = 0;
            lastTickAt = SystemClock.elapsedRealtime();
            if (nudge != null) nudge.remove();
        }
        fgPkg = pkg;
        lastFgPkg = pkg;
        lastFgAt = System.currentTimeMillis();
        boolean mine = pkg.equals(getPackageName());
        if (mine) return; // Gate's own screen came up: the block is showing
        blockedPkg = null;
        if (Rules.emergencyActive(this)) {
            Diag.log(this, "Allowed " + pkg + ": emergency exit");
            return;
        }

        // Calls always ring through, in every mode, at every hour.
        if (Config.MESSAGING.contains(pkg)) {
            String lc = cls.toLowerCase(Locale.ROOT);
            if (lc.contains("voip") || lc.contains("call") || NotifWatcher.callActive(pkg)) return;
        }

        Config.Snapshot s = Config.get(this);
        int mode0 = s.mode(pkg);
        boolean restricted = (mode0 == Config.WAIT || mode0 == Config.PEOPLE)
                && !Config.NEVER_GATE.contains(pkg) && !Rules.daySafe(this, pkg);
        // Coming in right after passing the gate is the same opening, not a second one.
        Long pass = passOnce.remove(pkg);
        boolean passing = pass != null && pass > System.currentTimeMillis();
        int hops = entry && restricted && !passing ? countLaunch(pkg, Ui.label(this, pkg)) : 0;
        String rule = Rules.blockFor(this, pkg);
        if (rule != null) {
            Diag.log(this, "Blocked " + pkg + ": " + rule);
            blockedPkg = pkg;
            showRule(rule);
            return;
        }
        if (Config.NEVER_GATE.contains(pkg)) return;

        int mode = s.mode(pkg);
        if (mode == Config.OFF || mode == Config.ALWAYS) return;
        // The 30-minute pause never opens messaging apps. Only the emergency exit does.
        if (s.paused() && mode != Config.PEOPLE) return;

        long now = System.currentTimeMillis();
        Long until = openUntil.get(pkg);
        if (until != null && until > now && (mode != Config.WAIT || Rules.sinkShut(this) == null)) {
            scheduleExpiry(pkg, until);
            return;
        }
        if (mode == Config.PEOPLE) {
            if (travelling()) return;
            if (NotifWatcher.callActive(pkg)) return; // calls always get through
            long focus = Rules.focusLeft(this);
            if (focus > 0 && NotifWatcher.instance != null) {
                NotifWatcher.Decision d = NotifWatcher.evaluate(this, pkg);
                if (!d.allow) {
                    Diag.log(this, "Blocked " + pkg + ": study focus, nobody on the list wrote");
                    showGate(GateActivity.KIND_LOCKED, pkg, null, null,
                            "Study focus, " + Rules.minutes(focus) + " min left.",
                            d.detail + " It opens if someone on your list writes. Calls ring through.");
                    return;
                }
            }
            long left = Rules.messagingLockLeft(this, pkg);
            if (left <= 0 && (!entry || Rules.countMessagingOpen(this, pkg))) {
                Diag.log(this, "Allowed " + pkg + ": within 3 opens in 10 min");
                int used = Rules.messagingOpens(this, pkg);
                if (entry && s.nudgeOn && used >= Rules.MSG_OPENS) {
                    nudge.show(Ui.label(this, pkg), "Third time in 10 minutes.",
                            "Opening " + Ui.label(this, pkg) + " again shuts it for 20 minutes. "
                                    + "If you want to talk to someone, call them.", true, true);
                } else {
                    hopNudge(hops, Ui.label(this, pkg));
                }
                return;
            }
            if (left <= 0) left = Rules.MSG_LOCK_MS;
            String at = java.time.LocalTime.now().plusSeconds(left / 1000).withSecond(0).withNano(0).toString();
            if (entry) GateLog.add(this, GateLog.LOOP, Ui.label(this, pkg), null, 20);
            Diag.log(this, "Blocked " + pkg + ": messages shut for " + (left / 60_000 + 1) + " min");
            showGate(GateActivity.KIND_LOCKED, pkg, null, null,
                    Ui.label(this, pkg) + " is shut until " + at,
                    "That was more than 3 opens in 10 minutes. Feeds and videos are shut too until then. "
                            + "Calls still ring through.");
        } else {
            String shut = Rules.sinkShut(this);
            if (shut != null) {
                if (entry) GateLog.add(this, GateLog.ESCAPE, Ui.label(this, pkg), null, 0);
                Diag.log(this, "Blocked " + pkg + ": feeds shut");
                showGate(GateActivity.KIND_LOCKED, pkg, null, null, Ui.label(this, pkg) + " is shut.", shut);
                return;
            }
            Diag.log(this, "Gate screen for " + pkg + ": wait and give a reason");
            showGate(GateActivity.KIND_WAIT, pkg, null, null, null, null);
        }
    }

    /**
     * One opening of something restricted, an app or a site in the browser. The 5th within 3 minutes
     * starts the break. Returns the count, or 0 when the rule is off.
     */
    private int countLaunch(String pkg, String label) {
        Config.Snapshot s = Config.get(this);
        if (!s.loopOn || s.paused()) return 0;
        int n = Rules.recordLaunch(this);
        Diag.log(this, "Launch " + n + "/" + Rules.LOOP_LAUNCHES + " in 3 min: " + label);
        if (n >= Rules.LOOP_LAUNCHES) {
            Rules.startCooldown(this, "Five restricted apps or sites opened within 3 minutes.");
            GateLog.add(this, GateLog.LOOP, label, null, Rules.COOLDOWN_MIN);
            Diag.log(this, "Cooldown started (" + Rules.COOLDOWN_MIN + " min)");
        }
        return n;
    }

    private void hopNudge(int hops, String label) {
        if (hops == Rules.LOOP_LAUNCHES - 1 && Config.get(this).nudgeOn) {
            nudge.show(label, "Four openings in 3 minutes.",
                    "One more starts a 3 minute break. What did you pick up the phone for?", false, true);
        }
    }

    /** Pages opened per minute in the browser. Returns true if that just started a break. */
    private boolean checkPace(String pkg, String addr, AccessibilityNodeInfo root) {
        Config.Snapshot s = Config.get(this);
        int n = tabs.see(addr == null ? null : Config.cleanSite(addr), Browsers.findTabs(root, pkg),
                SystemClock.elapsedRealtime());
        if (n == 0 || !s.tabsOn) return false;
        if (n >= TabPace.LIMIT) {
            tabs.clear();
            Rules.startCooldown(this, "Ten new tabs or sites within a minute. That's scanning, not reading.");
            GateLog.add(this, GateLog.LOOP, Ui.label(this, pkg), n + " pages in a minute", Rules.COOLDOWN_MIN);
            Diag.log(this, "Browser pace " + n + "/min: break started");
            onForeground(pkg, "", false);
            return true;
        }
        Diag.log(this, "Browser pace " + n + "/" + TabPace.LIMIT + " in a minute");
        if (n >= TabPace.WARN && s.nudgeOn) {
            nudge.show(Ui.label(this, pkg), n + " pages in a minute.",
                    "At 10 the phone takes a 3 minute break. Pick one of them and read it.", false, false);
        }
        return false;
    }

    private void checkBrowserNow() {
        browserCheckedAt = SystemClock.uptimeMillis();
        String pkg = fgPkg;
        if (!Browsers.isBrowser(pkg) || pkg.equals(blockedPkg)) return;
        if (SystemClock.uptimeMillis() < siteCooldownUntil) return;
        Config.Snapshot s = Config.get(this);
        if (s.paused() || Rules.emergencyActive(this)) return;

        AccessibilityNodeInfo root = browserRoot(pkg);
        if (root == null) return;
        String addr = Browsers.findAddress(root, pkg);
        if (checkPace(pkg, addr, root)) return;
        if (addr == null) return;
        lastAddress = addr;
        String site = s.matchSite(addr);
        if (site == null) return;

        String key = "site:" + site;
        Long until = openUntil.get(key);
        if (until != null && until > System.currentTimeMillis() && Rules.sinkShut(this) == null) {
            scheduleExpiry(key, until);
            return;
        }
        siteCooldownUntil = SystemClock.uptimeMillis() + 2500;
        performGlobalAction(GLOBAL_ACTION_BACK);
        if (countLaunch(pkg, site) >= Rules.LOOP_LAUNCHES) {
            onForeground(pkg, "", false); // the break covers the browser too
            return;
        }
        String shut = Rules.sinkShut(this);
        if (shut != null) {
            GateLog.add(this, GateLog.ESCAPE, site, null, 0);
            showGate(GateActivity.KIND_LOCKED, pkg, site, addr, site + " is shut.", shut);
            return;
        }
        showGate(GateActivity.KIND_WAIT, pkg, site, addr, null, null);
    }

    private String currentAddress(String pkg) {
        AccessibilityNodeInfo root = browserRoot(pkg);
        return root == null ? null : Browsers.findAddress(root, pkg);
    }

    private AccessibilityNodeInfo browserRoot(String pkg) {
        AccessibilityNodeInfo root;
        try {
            root = getRootInActiveWindow();
        } catch (Throwable t) {
            Diag.e(this, "read the browser window", t);
            return null;
        }
        if (root == null || root.getPackageName() == null) return null;
        if (!pkg.equals(root.getPackageName().toString())) return null;
        return root;
    }

    void scheduleExpiry(String key, long until) {
        Runnable old = expiryTasks.remove(key);
        if (old != null) handler.removeCallbacks(old);
        Runnable r = () -> {
            expiryTasks.remove(key);
            onExpired(key);
        };
        expiryTasks.put(key, r);
        handler.postDelayed(r, Math.max(0, until - System.currentTimeMillis()) + 300);
    }

    private void onExpired(String key) {
        Long until = openUntil.get(key);
        if (until != null && until > System.currentTimeMillis()) return; // extended in the meantime
        openUntil.remove(key);
        String pkg = fgPkg;
        if (pkg == null) return;

        if (key.startsWith("site:")) {
            String site = key.substring(5);
            if (!Browsers.isBrowser(pkg)) return;
            String addr = currentAddress(pkg);
            if (addr == null || !site.equals(Config.get(this).matchSite(addr))) return;
            siteCooldownUntil = SystemClock.uptimeMillis() + 2500;
            performGlobalAction(GLOBAL_ACTION_BACK);
            showGate(GateActivity.KIND_TIMEUP, pkg, site, addr, null, null);
        } else if (key.equals(pkg)) {
            showGate(GateActivity.KIND_TIMEUP, pkg, null, null, null, null);
        }
    }

    void showRule(String rule) {
        Class<?> target = Rules.NIGHT.equals(rule) ? NightActivity.class
                : Rules.MORNING.equals(rule) ? MorningActivity.class : CooldownActivity.class;
        Intent i = new Intent(this, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        launch(i, "rule:" + rule);
    }

    /**
     * Shows a Gate screen and then checks that it really came up. Duplicates within half a second
     * are dropped. If the blocked app is still on top 1.5 s later, Gate tries twice more, then sends
     * you Home. An accessibility service may start activities from the background (Android exempts
     * apps the system has bound as an accessibility service), but the launch can still fail or be
     * covered, so it is checked every time.
     */
    private void launch(Intent i, String key) {
        long now = SystemClock.uptimeMillis();
        boolean same = key.equals(lastGateKey);
        if (same && now - lastGateAt < 500) return;
        if (!same || now - lastGateAt > 8000) screenTries = 0; // keep counting failed tries otherwise
        lastGateKey = key;
        lastGateAt = now;
        lastScreen = i;
        start(i, key);
    }

    private void start(Intent i, String key) {
        try {
            startActivity(i);
            Diag.log(this, "Gate screen requested: " + key);
        } catch (Throwable t) {
            Diag.e(this, "show Gate screen " + key, t);
        }
        handler.removeCallbacks(verifyTask);
        handler.postDelayed(verifyTask, 1500);
    }

    private void verifyBlocked() {
        String p = blockedPkg;
        if (p == null || lastScreen == null) return;
        String top = topPkg();
        if (top == null || !top.equals(p)) {
            if (getPackageName().equals(top)) Diag.log(this, "Gate screen is showing over " + p);
            return;
        }
        screenTries++;
        Diag.log(this, "Gate screen did not appear over " + p + " (try " + screenTries + ")");
        if (screenTries <= 2) {
            start(lastScreen, "retry");
            return;
        }
        Diag.log(this, "Fail-safe: sent Home from " + p);
        performGlobalAction(GLOBAL_ACTION_HOME);
        screenTries = 0;
    }

    private void showGate(String kind, String pkg, String site, String address,
                          String headline, String detail) {
        String key = site != null ? "site:" + site : pkg;
        if (site == null) blockedPkg = pkg;
        Intent i = new Intent(this, GateActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                        | Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(GateActivity.EXTRA_KIND, kind)
                .putExtra(GateActivity.EXTRA_PKG, pkg)
                .putExtra(GateActivity.EXTRA_SITE, site)
                .putExtra(GateActivity.EXTRA_ADDRESS, address)
                .putExtra(GateActivity.EXTRA_HEADLINE, headline)
                .putExtra(GateActivity.EXTRA_DETAIL, detail);
        launch(i, key);
    }
}
