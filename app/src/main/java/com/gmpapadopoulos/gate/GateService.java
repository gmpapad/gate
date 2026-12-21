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
    /** The messaging app you're in on a sealed visit, and when the visit ends. */
    private String visitPkg;
    private long visitElapsedEnd;
    private android.view.WindowManager wm;
    private android.widget.TextView overlay;
    private final Runnable visitTick = new Runnable() {
        @Override
        public void run() {
            if (visitPkg == null) return;
            long left = visitLeft();
            if (left <= 0) {
                endVisit(true);
                return;
            }
            if (overlay != null) {
                long sec = (left + 999) / 1000;
                overlay.setText(Ui.label(GateService.this, visitPkg) + "  " + (sec / 60) + ":" + String.format(Locale.ROOT, "%02d", sec % 60));
            }
            handler.postDelayed(this, 1000);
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

    private long visitLeft() {
        return visitPkg == null ? 0 : visitElapsedEnd - SystemClock.elapsedRealtime();
    }

    /** A visit saved before a restart carries on with what is left of it, or ends at once. */
    private void restoreVisit() {
        Object[] v = Rules.restoreVisit(this);
        if (v == null) return;
        String pkg = (String) v[0];
        long left = (Long) v[1];
        if (left > 0) {
            visitPkg = pkg;
            visitElapsedEnd = SystemClock.elapsedRealtime() + left;
            showOverlay();
            handler.removeCallbacks(visitTick);
            handler.post(visitTick);
            Diag.log(this, "Visit restored: " + pkg + ", " + (left / 1000) + " s left");
            return;
        }
        Rules.clearVisit(this);
        Rules.markVisitEnd(this, pkg, System.currentTimeMillis());
        Diag.log(this, "Visit had run out while Gate was off: " + pkg);
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null && root.getPackageName() != null && pkg.contentEquals(root.getPackageName())) {
                performGlobalAction(GLOBAL_ACTION_HOME);
            }
        } catch (Throwable t) {
            Diag.e(this, "close an expired visit", t);
        }
    }

    @Override
    protected void onServiceConnected() {
        instance = this;
        long lastAlive = Rules.st(this).getLong("aliveA11y", 0);
        long nowWall = System.currentTimeMillis();
        if (lastAlive > 0 && nowWall - lastAlive > 90_000) {
            Diag.log(this, "Gate service was off for about " + ((nowWall - lastAlive) / 60_000) + " min");
        }
        Diag.log(this, "Gate service connected");
        restoreVisit();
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
        if (visitPkg != null && visitLeft() <= 0) endVisit(true);
        reconcile(true);
    }

    /** The app actually on screen, read from the window itself. Null for shades, keyboards, dialogs. */
    private String topPkg() {
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null || root.getPackageName() == null) return null;
            String p = root.getPackageName().toString();
            return Config.PASS_THROUGH.contains(p) ? null : p;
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
        String top = topPkg();
        if (top == null) top = fgPkg;
        if (top == null || top.equals(getPackageName())) return;
        if (!top.equals(fgPkg)) {
            Diag.log(this, "Missed a switch, now on " + top);
            onForeground(top, "", false);
            return;
        }
        if (top.equals(blockedPkg)) {
            enforceAgain("still on screen");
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
                    && !NotifWatcher.callActive(top) && !s.travel) {
                onForeground(top, "", false);
            }
        }
    }

    private void enforceGray() {
        Gray.apply(this, Rules.grayWanted(this));
    }

    void enforceGrayNow() {
        enforceGray();
    }

    /** Starts a sealed visit: a few minutes, a countdown on screen, and no way back in afterwards. */
    private void startVisit(String pkg) {
        if (visitPkg != null) endVisit(false);
        visitPkg = pkg;
        visitElapsedEnd = SystemClock.elapsedRealtime() + Rules.VISIT_MS;
        Rules.saveVisit(this, pkg, Rules.VISIT_MS);
        showOverlay();
        handler.removeCallbacks(visitTick);
        handler.post(visitTick);
        Diag.log(this, "Visit started: " + pkg);
    }

    private void endVisit(boolean expired) {
        String pkg = visitPkg;
        if (pkg == null) return;
        visitPkg = null;
        Rules.clearVisit(this);
        handler.removeCallbacks(visitTick);
        removeOverlay();
        Rules.markVisitEnd(this, pkg, System.currentTimeMillis());
        Diag.log(this, "Visit ended: " + pkg + (expired ? " (time up)" : " (left)"));
        if (expired && pkg.equals(fgPkg)) {
            performGlobalAction(GLOBAL_ACTION_HOME);
        }
    }

    private void showOverlay() {
        try {
            if (overlay != null) return;
            wm = (android.view.WindowManager) getSystemService(WINDOW_SERVICE);
            overlay = new android.widget.TextView(this);
            overlay.setTextColor(0xFFFFFFFF);
            overlay.setBackgroundColor(0xB3000000);
            overlay.setTextSize(13);
            int p = Ui.dp(this, 8);
            overlay.setPadding(p * 2, p, p * 2, p);
            android.view.WindowManager.LayoutParams lp = new android.view.WindowManager.LayoutParams(
                    android.view.WindowManager.LayoutParams.WRAP_CONTENT,
                    android.view.WindowManager.LayoutParams.WRAP_CONTENT,
                    android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    android.graphics.PixelFormat.TRANSLUCENT);
            lp.gravity = android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL;
            lp.y = Ui.dp(this, 48);
            wm.addView(overlay, lp);
        } catch (Throwable t) {
            overlay = null;
            Diag.e(this, "show countdown", t);
        }
    }

    private void removeOverlay() {
        try {
            if (overlay != null && wm != null) wm.removeView(overlay);
        } catch (Throwable t) {
            Diag.e(this, "remove countdown", t);
        }
        overlay = null;
    }

    @Override
    public void onInterrupt() {
        Diag.log(this, "Android interrupted the Gate service");
    }

    @Override
    public void onDestroy() {
        Diag.log(this, "Gate service stopped");
        removeOverlay();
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

        if (Browsers.isBrowser(pkg) && pkg.equals(fgPkg)) {
            handler.removeCallbacks(browserRecheck);
            if (SystemClock.uptimeMillis() - browserCheckedAt > 500) checkBrowserNow();
            else handler.postDelayed(browserRecheck, 600);
        }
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
            if (pkg.equals(blockedPkg)) enforceAgain("opened again");
            return;
        }
        onForeground(pkg, cls, true);
    }

    /**
     * The one place where an app on screen is judged. entry = a real switch into the app, which
     * counts toward the limits; false = a re-check after a restart or a missed event, which doesn't.
     */
    private void onForeground(String pkg, String cls, boolean entry) {
        fgPkg = pkg;
        lastFgPkg = pkg;
        lastFgAt = System.currentTimeMillis();
        boolean mine = pkg.equals(getPackageName());
        if (visitPkg != null && !pkg.equals(visitPkg)) endVisit(false); // leaving ends the visit for good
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
        Long pass = passOnce.get(pkg);
        boolean passing = pass != null && pass > System.currentTimeMillis();
        if (entry && restricted && !passing && s.loopOn && !s.paused()) {
            int n = Rules.recordLaunch(this);
            Diag.log(this, "Launch " + n + "/" + Rules.LOOP_LAUNCHES + " in 3 min: " + pkg);
            if (n >= Rules.LOOP_LAUNCHES) {
                Rules.startCooldown(this);
                GateLog.add(this, GateLog.LOOP, Ui.label(this, pkg), null, Rules.COOLDOWN_MIN);
                Diag.log(this, "Cooldown started (" + Rules.COOLDOWN_MIN + " min)");
            }
        }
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
        Long once = passOnce.remove(pkg);
        if (once != null && once > now) {
            if (mode == Config.PEOPLE) startVisit(pkg);
            return;
        }
        if (mode == Config.PEOPLE && pkg.equals(visitPkg) && visitLeft() > 0) return;

        if (mode == Config.PEOPLE) {
            if (s.travel) return;
            if (NotifWatcher.callActive(pkg)) return; // calls always get through
            long left = Rules.messagingLockLeft(this, pkg);
            if (left <= 0 && (!entry || Rules.countMessagingOpen(this, pkg))) {
                Diag.log(this, "Allowed " + pkg + ": within 3 opens in 10 min");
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

    private void checkBrowserNow() {
        browserCheckedAt = SystemClock.uptimeMillis();
        String pkg = fgPkg;
        if (!Browsers.isBrowser(pkg)) return;
        if (SystemClock.uptimeMillis() < siteCooldownUntil) return;
        Config.Snapshot s = Config.get(this);
        if (s.sites.isEmpty() || s.paused()) return;

        String addr = currentAddress(pkg);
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
        String shut = Rules.sinkShut(this);
        if (shut != null) {
            GateLog.add(this, GateLog.ESCAPE, site, null, 0);
            showGate(GateActivity.KIND_LOCKED, pkg, site, addr, site + " is shut.", shut);
            return;
        }
        showGate(GateActivity.KIND_WAIT, pkg, site, addr, null, null);
    }

    private String currentAddress(String pkg) {
        AccessibilityNodeInfo root;
        try {
            root = getRootInActiveWindow();
        } catch (Throwable t) {
            Diag.e(this, "read the browser window", t);
            return null;
        }
        if (root == null || root.getPackageName() == null) return null;
        if (!pkg.equals(root.getPackageName().toString())) return null;
        return Browsers.findAddress(root, pkg);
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
        if (key.equals(lastGateKey) && now - lastGateAt < 500) return;
        lastGateKey = key;
        lastGateAt = now;
        lastScreen = i;
        screenTries = 0;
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

    private void enforceAgain(String why) {
        if (lastScreen == null) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastGateAt < 800) return;
        lastGateAt = now;
        Diag.log(this, "Re-showing Gate over " + blockedPkg + " (" + why + ")");
        start(lastScreen, "again");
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
