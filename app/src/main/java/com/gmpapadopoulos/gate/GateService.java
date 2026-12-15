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

import java.util.ArrayDeque;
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
    private String visitAllowed;
    private long browserCheckedAt;
    private long siteCooldownUntil;
    private long lastGateAt;
    /** When the current stay in Calm began, or 0. Counts toward the morning ritual. */
    private long calmMark;
    private String lastGateKey;

    /** Recent app opens for the loop detector: {package, time}. */
    private final ArrayDeque<Object[]> opens = new ArrayDeque<>();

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
        Diag.log(this, "Gate service connected");
        Rules.init(this);
        handler.removeCallbacks(tickTask);
        handler.post(tickTask);
    }

    /** Every 10 seconds: keep grayscale in line, and catch a rule that starts while you're in an app. */
    private void tick() {
        enforceGray();
        if (calmMark > 0 && isCalm(fgPkg)) flushCalm(true);
        String pkg = fgPkg;
        if (pkg == null || pkg.equals(getPackageName())) return;
        String rule = Rules.blockFor(this, pkg);
        if (rule != null) showRule(rule);
    }

    private void enforceGray() {
        if (!canGray(this)) return;
        boolean want = Config.get(this).grayOn && Rules.grayWindow();
        SharedPreferences st = Rules.st(this);
        boolean ours = st.getBoolean("grayByGate", false);
        ContentResolver cr = getContentResolver();
        try {
            if (want) {
                int on = Settings.Secure.getInt(cr, "accessibility_display_daltonizer_enabled", 0);
                int mode = Settings.Secure.getInt(cr, "accessibility_display_daltonizer", -1);
                if (!ours) {
                    // Remember how the screen was set, so it can be put back exactly.
                    st.edit().putInt("grayPrevOn", on).putInt("grayPrevMode", mode)
                            .putBoolean("grayByGate", true).apply();
                }
                if (mode != 0) Settings.Secure.putInt(cr, "accessibility_display_daltonizer", 0);
                if (on != 1) Settings.Secure.putInt(cr, "accessibility_display_daltonizer_enabled", 1);
            } else if (ours) {
                int prevOn = st.getInt("grayPrevOn", 0);
                int prevMode = st.getInt("grayPrevMode", -1);
                if (prevMode != -1) Settings.Secure.putInt(cr, "accessibility_display_daltonizer", prevMode);
                Settings.Secure.putInt(cr, "accessibility_display_daltonizer_enabled", prevOn);
                st.edit().putBoolean("grayByGate", false).apply();
            }
        } catch (Throwable t) {
            Diag.e(this, "grey screen", t);
        }
    }

    private static boolean isCalm(String pkg) {
        if (pkg == null) return false;
        for (String c : Rules.CALM_PKGS) if (c.equals(pkg)) return true;
        return false;
    }

    /** Adds the time since the last mark to today's Calm total. Only counts from 07:00. */
    private void flushCalm(boolean keepGoing) {
        if (calmMark <= 0) return;
        long now = System.currentTimeMillis();
        if (Rules.hour() >= Rules.NIGHT_END) Rules.addCalm(this, Math.min(now - calmMark, 180_000));
        calmMark = keepGoing ? now : 0;
    }

    static boolean canGray(android.content.Context c) {
        return c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                == PackageManager.PERMISSION_GRANTED;
    }

    /** Three opens of the same gated app in a minute, or four different apps in 90 seconds. */
    private boolean loopDetected(String pkg, Config.Snapshot s) {
        if (!s.loopOn || Rules.daySafe(this, pkg)) return false;
        long now = System.currentTimeMillis();
        opens.addLast(new Object[]{pkg, now});
        Iterator<Object[]> it = opens.iterator();
        while (it.hasNext()) {
            if (now - (Long) it.next()[1] > 90_000) it.remove();
        }
        int same = 0;
        Set<String> distinct = new HashSet<>();
        for (Object[] o : opens) {
            distinct.add((String) o[0]);
            if (pkg.equals(o[0]) && now - (Long) o[1] <= 60_000) same++;
        }
        boolean watched = s.mode(pkg) == Config.WAIT || s.mode(pkg) == Config.PEOPLE || Browsers.isBrowser(pkg);
        if ((watched && same >= 3) || distinct.size() >= 4) {
            opens.clear();
            return true;
        }
        return false;
    }

    @Override
    public void onInterrupt() {
        Diag.log(this, "Android interrupted the Gate service");
    }

    @Override
    public void onDestroy() {
        Diag.log(this, "Gate service stopped");
        if (instance == this) instance = null;
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent ev) {
        if (ev == null || ev.getPackageName() == null) return;
        String pkg = ev.getPackageName().toString();
        int type = ev.getEventType();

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
        if (pkg.equals(fgPkg)) return;
        flushCalm(false);
        fgPkg = pkg;
        lastFgPkg = pkg;
        lastFgAt = System.currentTimeMillis();
        if (isCalm(pkg)) calmMark = System.currentTimeMillis();
        boolean mine = pkg.equals(getPackageName());
        if (!mine && visitAllowed != null && !visitAllowed.equals(pkg)) visitAllowed = null;
        if (mine) return;

        // Calls always ring through, in every mode, at every hour.
        if (Config.MESSAGING.contains(pkg)) {
            String lc = cls.toLowerCase(Locale.ROOT);
            if (lc.contains("voip") || lc.contains("call")) return;
        }

        Config.Snapshot s = Config.get(this);
        if (!s.paused() && loopDetected(pkg, s)) {
            Rules.startCooldown(this);
            GateLog.add(this, GateLog.LOOP, Ui.label(this, pkg), null, Rules.COOLDOWN_MIN);
        }
        String rule = Rules.blockFor(this, pkg);
        if (rule != null) {
            showRule(rule);
            return;
        }
        if (Config.NEVER_GATE.contains(pkg)) return;

        int mode = s.mode(pkg);
        if (mode == Config.OFF || mode == Config.ALWAYS || s.paused()) return;

        long now = System.currentTimeMillis();
        Long until = openUntil.get(pkg);
        if (until != null && until > now) {
            scheduleExpiry(pkg, until);
            return;
        }
        Long once = passOnce.remove(pkg);
        if ((once != null && once > now) || pkg.equals(visitAllowed)) {
            visitAllowed = pkg;
            return;
        }

        if (mode == Config.PEOPLE) {
            if (s.travel) return;
            NotifWatcher.Decision d = NotifWatcher.evaluate(this, pkg);
            if (d.allow) {
                visitAllowed = pkg;
                GateLog.add(this, GateLog.THROUGH, Ui.label(this, pkg), d.headline, 0);
                return;
            }
            showGate(GateActivity.KIND_PEOPLE, pkg, null, null, d.headline, d.detail);
        } else {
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
        if (until != null && until > System.currentTimeMillis()) {
            scheduleExpiry(key, until);
            return;
        }
        siteCooldownUntil = SystemClock.uptimeMillis() + 2500;
        performGlobalAction(GLOBAL_ACTION_BACK);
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
        long now = SystemClock.uptimeMillis();
        String key = "rule:" + rule;
        if (key.equals(lastGateKey) && now - lastGateAt < 3000) return;
        lastGateKey = key;
        lastGateAt = now;
        Class<?> target = Rules.NIGHT.equals(rule) ? NightActivity.class
                : Rules.MORNING.equals(rule) ? MorningActivity.class : CooldownActivity.class;
        Intent i = new Intent(this, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try {
            startActivity(i);
        } catch (Throwable t) {
            Diag.e(this, "show " + rule, t);
        }
    }

    private void showGate(String kind, String pkg, String site, String address,
                          String headline, String detail) {
        String key = site != null ? "site:" + site : pkg;
        long now = SystemClock.uptimeMillis();
        if (key.equals(lastGateKey) && now - lastGateAt < 1500) return;
        lastGateKey = key;
        lastGateAt = now;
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
        try {
            startActivity(i);
        } catch (Throwable t) {
            Diag.e(this, "show gate for " + key, t);
        }
    }
}
