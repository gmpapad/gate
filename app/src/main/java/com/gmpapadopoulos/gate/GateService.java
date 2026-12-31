package com.gmpapadopoulos.gate;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Toast;

import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sees which app, or which site in a browser, is on screen, asks {@link Policy} whether that is
 * all right, and puts a Gate screen in front when it isn't.
 *
 * Three things feed it: events from Android (fast, but some go missing), a look at the screen every
 * ten seconds and after anything suspicious (slow, but certain), and a check after every Gate
 * screen that it really appeared.
 */
public class GateService extends AccessibilityService {

    static volatile GateService instance;
    /** For the Health screen. */
    static volatile String lastAddress = "";

    /** A feed opened at the gate: until when, and what you said you came for. Internal timer. */
    static final class Pass {
        final long start;
        final long end;
        final String reason;
        /** When the first of several in a row began. "5 more minutes" goes on from there. */
        final long since;

        Pass(long start, long end, String reason, long since) {
            this.start = start;
            this.end = end;
            this.reason = reason;
            this.since = since;
        }

        boolean open(long now) {
            return now < end;
        }
    }

    /** Package name, or "site:" and the site -> its pass. */
    static final Map<String, Pass> passes = new ConcurrentHashMap<>();
    /** The app or site you just turned back from at the gate, and when. */
    static volatile String leavingKey;
    static volatile long leavingAt;
    /** The app just opened from the gate. Arriving there is the same opening, not a second one. */
    static volatile String arrivingPkg;
    static volatile long arrivingAt;

    /** Stands in for the address of a site that runs like an app, without a toolbar. */
    static final String WEB_APP = "A web app";

    private static final long TICK_MS = 10_000;
    private static final long SAME_VISIT_MS = 3 * 60_000;
    private static final long TALK_MS = 5 * 60_000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, Boolean> activityCache = new HashMap<>();
    private final TabPace pace = new TabPace();
    private final Toolbar toolbar = new Toolbar();
    private final Set<String> halfNudged = new HashSet<>();
    private Nudge nudge;
    private Shield shield;
    /** Holds back the next swipe in a feed. */
    private Shield brake;
    private HandlerThread brakeThread;
    private long brakeFreeAt;

    /** The app on screen, its last known activity, and whether Gate is holding a screen over it. */
    private String fg;
    private String fgCls = "";
    private boolean blocked;
    /** The app behind Gate's screen, or the last one that was. */
    private String covered;

    private long stayMs;
    private long lastTickAt;
    private int nudgedMinute;
    private int ticks;

    /** For "same visit": when each messaging app was left, and what was opened since. */
    private final Map<String, Long> leftAt = new HashMap<>();
    /** A conversation with someone on the list isn't over the moment you look away. */
    private final Map<String, Long> talkingUntil = new HashMap<>();
    private boolean sinceBasic;
    private boolean sinceHome;
    /** The app you came from, without going through the home screen. */
    private String before;

    /** The gated site Gate is holding a screen over, or null. */
    private String blockedSite;
    /** The gated page last seen in the browser. It counts as open until something else is seen. */
    private String site;
    /** The same for each browser that isn't in front now. */
    private final Map<String, String> lastSite = new HashMap<>();
    private long enteredAt;
    /** A feed that was opened and may still be playing in a corner after it was left: key -> package. */
    private final Map<String, String> maybePlaying = new HashMap<>();
    private String tabKind = "";
    private long browserCheckedAt;
    private boolean browserBusy;
    private long webAppSince;
    private int backTries;
    private long screenOffAt;
    private long lookedAt;
    private int unseen;
    /** The last app in front that isn't Gate, and when Gate last saw a different one come up. */
    private String openedPkg;
    private long changedAt;
    private String besidePkg;
    private long besideAt;
    private long recentsCheckedAt;
    private long recentsClosedAt;
    private long guardCheckedAt;
    private long guardClosedAt;
    private int guardCloses;
    private long guardToldAt;
    private boolean shortcutList;
    private long shortcutsCheckedAt;
    /** The last screen Android reported in its Settings or its installer. */
    private String guardedCls = "";

    private Intent screen;
    private String screenKey;
    private long screenAt;
    private int screenTries;
    private int screenWaits;

    private HandlerThread readerThread;
    private Handler reader;

    private final Runnable tickTask = this::tick;
    private final Runnable lookTask = () -> safely("look at the screen", () -> look(true));
    private final Runnable verifyTask = () -> safely("check the Gate screen", this::verify);
    private final Runnable browserTask = () -> safely("check the browser", this::checkBrowser);
    private final Runnable expiryTask = () -> safely("end a pass", () -> {
        countTime();
        look(false);
        checkBrowser();
    });
    private final Runnable guardTask = () -> safely("guard Gate's switches", this::guardSettings);
    private final Runnable shortcutTask = () -> safely("guard the shortcut list", this::guardShortcuts);

    private final BroadcastReceiver watcher = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            safely("handle " + i.getAction(), () -> heard(i.getAction()));
        }
    };

    // ---- Life of the service

    @Override
    protected void onServiceConnected() {
        instance = this;
        safely("start", () -> {
            Rules.init(this);
            long lastAlive = Rules.st(this).getLong("aliveA11y", 0);
            long now = System.currentTimeMillis();
            Diag.log(this, "Gate service connected" + (lastAlive > 0 && now - lastAlive > 180_000
                    ? ", last seen " + (now - lastAlive) / 60_000 + " min ago" : ""));
            nudge = new Nudge(this, handler);
            shield = new Shield(this, handler);
            // On a thread of its own, so it always comes down on time, however busy Gate is.
            brakeThread = new HandlerThread("gate-brake");
            brakeThread.start();
            brake = new Shield(this, new Handler(brakeThread.getLooper()));
            readerThread = new HandlerThread("gate-browser");
            readerThread.start();
            reader = new Handler(readerThread.getLooper());
            IntentFilter f = new IntentFilter(NotificationManager.ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED);
            f.addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED);
            f.addAction(Intent.ACTION_SCREEN_ON);
            f.addAction(Intent.ACTION_SCREEN_OFF);
            f.addAction(Intent.ACTION_USER_PRESENT);
            f.addAction(Intent.ACTION_TIME_CHANGED);
            f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
            registerReceiver(watcher, f, RECEIVER_NOT_EXPORTED);
            IntentFilter p = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
            p.addAction(Intent.ACTION_PACKAGE_REMOVED);
            p.addDataScheme("package");
            registerReceiver(watcher, p, RECEIVER_NOT_EXPORTED);
            RepairReceiver.arm(this);
            Keeper.watch(this);
            Keeper.repair(this);
            // An app that is already open is judged too, but it isn't a new opening.
            handler.postDelayed(() -> safely("first look", () -> look(false)), 400);
            restartTicks();
        });
    }

    @Override
    public void onInterrupt() {
        // Nothing to interrupt: Gate doesn't speak.
    }

    @Override
    public void onDestroy() {
        // The two modes stay as they are. The repair alarm ends them when their hours end.
        if (instance == this) instance = null;
        handler.removeCallbacksAndMessages(null);
        safely("stop", () -> {
            Diag.log(this, "Gate service stopped");
            Stats.flush(this);
            if (nudge != null) nudge.remove();
            if (shield != null) shield.down();
            if (brake != null) brake.down();
            if (brakeThread != null) brakeThread.quitSafely();
            if (readerThread != null) readerThread.quitSafely();
            unregisterReceiver(watcher);
        });
        super.onDestroy();
    }

    /** One failure must not take the whole service down. It goes to the log instead. */
    private void safely(String what, Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            Diag.e(this, what, t);
        }
    }

    private void heard(String action) {
        if (Intent.ACTION_SCREEN_OFF.equals(action)) {
            endStay();
            screenOffAt = SystemClock.elapsedRealtime();
            handler.removeCallbacks(tickTask);
            Stats.flush(this);
        } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
            restartTicks();
        } else if (Intent.ACTION_USER_PRESENT.equals(action)) {
            cameBack();
            lookSoon(300);
        } else if (Intent.ACTION_PACKAGE_ADDED.equals(action) || Intent.ACTION_PACKAGE_REMOVED.equals(action)) {
            Apps.forget();
            Config.forget();
        } else {
            handler.postDelayed(() -> safely("put the modes back", () -> Modes.apply(this)), 400);
            lookSoon(600);
        }
    }

    /** The first moment the phone is in use again after the screen was off. */
    private void cameBack() {
        if (screenOffAt == 0) return;
        long off = SystemClock.elapsedRealtime() - screenOffAt;
        screenOffAt = 0;
        Stats.add(this, Stats.UNLOCKS, 1);
        // Unlocking straight into an app is an opening too, unless the screen was off for a moment.
        if (off < 30_000 || fg == null) return;
        leave();
        before = null;
        sinceHome = true;
        fg = "";
    }

    private void restartTicks() {
        lastTickAt = SystemClock.elapsedRealtime();
        handler.removeCallbacks(tickTask);
        handler.post(tickTask);
    }

    /** Every ten seconds while the screen is on. */
    private void tick() {
        handler.removeCallbacks(tickTask);
        handler.postDelayed(tickTask, TICK_MS);
        safely("tick", () -> {
            if (ticks++ % 6 == 0) {
                Rules.st(this).edit().putLong("aliveA11y", System.currentTimeMillis()).apply();
                Stats.flush(this);
                Keeper.repair(this);
            }
            if (ticks % 60 == 0) Apps.forget();
            Modes.apply(this);
            if (!usable()) {
                endStay();
                return;
            }
            countTime();
            Sit.note(this);
            Sit.finish(this);
            look(true);
            checkBrowser(); // a still page sends no events
            if (fg != null && GuardedPages.HOSTS.contains(fg)) guardSettings();
            guardShortcuts();
            // WhatsApp shows no notification for a chat that is open, so being in it keeps it going.
            if (fg != null && !blocked && Config.get(this).messaging(fg) && talking(fg)) {
                talkingUntil.put(fg, SystemClock.elapsedRealtime() + TALK_MS);
            }
            stopLeftovers();
            midwayNudges();
        });
    }

    /** Screen on and unlocked. Nothing is judged on the lock screen. */
    private boolean usable() {
        PowerManager pm = getSystemService(PowerManager.class);
        KeyguardManager km = getSystemService(KeyguardManager.class);
        return pm.isInteractive() && !km.isKeyguardLocked();
    }

    // ---- What is on screen

    @Override
    public void onAccessibilityEvent(AccessibilityEvent ev) {
        if (ev == null || ev.getPackageName() == null) return;
        safely("handle an event", () -> handle(ev, ev.getPackageName().toString()));
    }

    private void handle(AccessibilityEvent ev, String pkg) {
        if (ev.getEventType() == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            // A tap on Gate's row in one of Android's lists. Its page is on the way.
            if (GuardedPages.HOSTS.contains(pkg) && saysGate(ev) && Keeper.protecting(this)) {
                shield.up(1_500);
                guardSettings();
            }
            return;
        }
        if (ev.getEventType() == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            drag(pkg);
            return;
        }
        boolean window = ev.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
        boolean browser = pkg.equals(fg) && Apps.browser(this, pkg);
        // Most events are an app redrawing itself. Those end here.
        if (!window && pkg.equals(fg) && !browser
                && !Apps.isHome(this, pkg) && !GuardedPages.HOSTS.contains(pkg)) return;
        if (window) {
            if (getSystemService(KeyguardManager.class).isKeyguardLocked()) return;
            cameBack(); // this can arrive before Android says the phone was unlocked
        }

        if (Apps.isHome(this, pkg) && !pkg.equals(getPackageName()) && isRecents(ev)) {
            closeRecents();
            return;
        }
        if ("android".equals(pkg)) {
            String c = window && ev.getClassName() != null ? ev.getClassName().toString() : "android.";
            if (!c.startsWith("android.")) shortcutList = GuardedPages.isShortcutList(c);
            guardShortcuts();
        } else if (window) {
            shortcutList = false;
        }
        if (GuardedPages.HOSTS.contains(pkg)) {
            String c = window && ev.getClassName() != null ? ev.getClassName().toString() : "";
            if (!c.isEmpty() && !c.startsWith("android.")) guardedCls = c;
            if (window && Keeper.protecting(this)) shield.up(500);
            guardSettings();
        }

        if (window && !Config.PASS_THROUGH.contains(pkg)) {
            String cls = ev.getClassName() == null ? "" : ev.getClassName().toString();
            if (isActivity(pkg, cls)) {
                // Gate is already in front of this app, so this is the news of its opening, late.
                if (App.screenUp && pkg.equals(covered) && getPackageName().equals(fg)) lookSoon(700);
                // Or older than what Gate has seen on the screen since. A look finds what is there now.
                else if (!pkg.equals(fg) && stale(pkg, ev.getEventTime())) lookSoon(400);
                else entered(pkg, cls, true, ev.getEventTime());
            }
            else if (!pkg.equals(fg)) lookSoon(300); // a dialog or a part of an app Gate missed
        } else if (!window && !pkg.equals(fg) && Config.get(this).mode(pkg) != Config.OFF
                && !Config.PASS_THROUGH.contains(pkg)) {
            lookSoon(500); // something moves in an app that shouldn't be there
        }

        if (browser) checkBrowserSoon(0);
    }

    private static boolean saysGate(AccessibilityEvent ev) {
        for (CharSequence t : ev.getText()) if (t != null && "Gate".contentEquals(t.toString().trim())) return true;
        return ev.getContentDescription() != null && "Gate".contentEquals(ev.getContentDescription());
    }

    private boolean isActivity(String pkg, String cls) {
        if (cls.isEmpty() || cls.startsWith("android.")) return false;
        return activityCache.computeIfAbsent(pkg + "/" + cls, k -> {
            try {
                getPackageManager().getActivityInfo(new ComponentName(pkg, cls), 0);
                return true;
            } catch (PackageManager.NameNotFoundException e) {
                return false;
            }
        });
    }

    private void lookSoon(long delay) {
        if (SystemClock.uptimeMillis() - lookedAt < 250) delay = Math.max(delay, 500);
        handler.removeCallbacks(lookTask);
        handler.postDelayed(lookTask, delay);
    }

    /** The app on screen, read from the window itself. Null while a shade, keyboard or dialog is up. */
    private String top() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || root.getPackageName() == null) return null;
        String p = root.getPackageName().toString();
        return Config.PASS_THROUGH.contains(p) ? null : p;
    }

    /** Looks at the screen and judges what is there, whatever events came or didn't. */
    private void look(boolean isOpening) {
        lookedAt = SystemClock.uptimeMillis();
        if (!usable()) return;
        cameBack();
        String top = top();
        if (top == null) {
            // A shade or keyboard is up, or Android lost track of what is in front. Not for long.
            if (fg == null || fg.isEmpty() || fg.equals(getPackageName()) || ++unseen < 2) return;
            top = fg;
        } else {
            unseen = 0;
        }
        if (!top.equals(fg)) {
            if (isOpening && fg != null && !fg.isEmpty()) Diag.log(this, "Saw " + top + " on screen without an event");
            entered(top, "", isOpening && fg != null, SystemClock.uptimeMillis());
        } else if (!top.equals(getPackageName())) {
            enforce(judge(fg), 0, false);
        }
        beside(top);
    }

    /** Split screen: the half you aren't touching counts too. */
    private void beside(String top) {
        if (top.equals(getPackageName())) return;
        for (AccessibilityWindowInfo w : getWindows()) {
            if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION || w.isActive()
                    || w.isInPictureInPictureMode()) continue;
            AccessibilityNodeInfo root = w.getRoot();
            if (root == null || root.getPackageName() == null || !root.isVisibleToUser()) continue;
            String pkg = root.getPackageName().toString();
            if (pkg.equals(top) || pkg.equals(getPackageName()) || Config.PASS_THROUGH.contains(pkg)
                    || App.screenUp || judge(pkg) == Policy.Act.ALLOW) continue;
            // An app sliding out of view looks the same for a moment. Only what stays is split screen.
            long now = SystemClock.uptimeMillis();
            boolean stayed = pkg.equals(besidePkg) && now - besideAt > 1_500 && now - besideAt < 15_000;
            if (!stayed) {
                if (!pkg.equals(besidePkg) || now - besideAt >= 15_000) besideAt = now;
                besidePkg = pkg;
                lookSoon(1_700);
                return;
            }
            besidePkg = null;
            Diag.log(this, "Closed split screen because of " + pkg);
            performGlobalAction(GLOBAL_ACTION_HOME);
            return;
        }
        besidePkg = null;
    }

    /** Events can arrive long after they happened, and out of step with what Gate saw by itself. */
    private boolean stale(String pkg, long at) {
        return at < changedAt + (pkg.equals(openedPkg) ? 300 : 0);
    }

    /** An app came to the front, or another screen of the same app did. */
    private void entered(String pkg, String cls, boolean isOpening, long at) {
        if (pkg.equals(fg)) {
            boolean moved = !cls.isEmpty() && !cls.equals(fgCls);
            if (!cls.isEmpty()) fgCls = cls;
            if (pkg.equals(getPackageName()) && HomeActivity.showing) { // from one of Gate's screens to its home
                sinceHome = true;
                before = null;
            }
            if (blocked || moved && Config.get(this).mode(pkg) == Config.PEOPLE) enforce(judge(pkg), 0, false);
            return;
        }
        leave();
        fg = pkg;
        fgCls = cls;
        blocked = false;
        changedAt = at;
        if (!GuardedPages.HOSTS.contains(pkg)) guardedCls = "";
        // Time runs in the meditation app and on Gate's own sitting screen, nowhere else.
        if (Config.meditation(pkg)) Sit.run(this);
        else if (!pkg.equals(getPackageName()) || HomeActivity.showing) {
            Sit.finish(this); // in case the time was up and its alarm is late
            Sit.pause(this);
        }
        if (pkg.equals(getPackageName())) { // Gate's own screen, the site behind it stays noted
            if (HomeActivity.showing) {
                sinceHome = true;
                before = null;
            }
            return;
        }
        blockedSite = null;
        // The browser is still on the page you left it on, until its toolbar says otherwise.
        site = lastSite.get(pkg);
        enteredAt = SystemClock.uptimeMillis();
        webAppSince = 0;
        checkBrowserSoon(150);
        openedPkg = pkg;
        int openings = isOpening ? countOpening(pkg) : 0;
        enforce(judge(pkg), openings, isOpening);
    }

    private void leave() {
        endStay();
        if (nudge != null) nudge.remove();
        if (brake != null) brake.down();
        String was = fg;
        if (was == null || was.isEmpty() || was.equals(getPackageName())) return;
        long now = SystemClock.elapsedRealtime();
        if (Apps.isHome(this, was)) before = null;
        else if (!blocked && blockedSite == null) before = was;
        String feed = openFeed();
        if (feed != null) maybePlaying.put(feed, was);
        if (!blocked && Config.MESSAGING.contains(was) && Config.get(this).mode(was) != Config.PEOPLE) {
            if (NotifWatcher.personWrote(this, was) != null) talkingUntil.put(was, now + TALK_MS);
            Rules.st(this).edit().putLong("read_" + was, System.currentTimeMillis()).apply();
        }
        if (Config.get(this).mode(was) == Config.PEOPLE) {
            if (!blocked) {
                if (NotifWatcher.personWrote(this, was) != null) talkingUntil.put(was, now + TALK_MS);
                Rules.st(this).edit().putLong("read_" + was, System.currentTimeMillis()).apply();
                leftAt.put(was, now);
                sinceBasic = false;
                sinceHome = false;
            }
        } else if (Apps.basic(this, was)) {
            sinceBasic = true;
        } else if (Apps.isHome(this, was)) {
            sinceHome = true;
        }
    }

    // ---- Judging

    private Policy.Act judge(String pkg) {
        Config.Snapshot s = Config.get(this);
        Policy.In i = new Policy.In();
        i.system = Apps.system(this, pkg);
        if (i.system) return Policy.Act.ALLOW;
        // A meeting link has to open before there is a call to recognise.
        i.nightSafe = Apps.basic(this, pkg) || Config.CALLS.contains(pkg);
        i.daySafe = i.nightSafe || Config.NEVER_GATE.contains(pkg);
        if (Config.meditation(pkg)) { // open like the basics, but in the morning only after writing
            i.nightSafe = true;
            i.daySafe = !Rules.morningActive(this) || Rules.journalDone(this);
        }
        i.mode = Config.NEVER_GATE.contains(pkg) ? Config.OFF : s.mode(pkg);
        i.inCall = inCall(pkg);
        i.emergency = Locks.on(this, Locks.EMERGENCY);
        i.night = Rules.nightActive(this);
        i.onBreak = Locks.on(this, Locks.BREAK);
        i.morning = Rules.morningActive(this);
        if (s.messaging(pkg)) i.personWrote = talking(pkg);
        if (i.mode == Config.PEOPLE) {
            i.focus = Locks.on(this, Locks.FOCUS);
            i.travel = Locks.on(this, Locks.TRAVEL);
            i.messagesShut = Locks.on(this, Locks.MESSAGES + pkg);
            i.canSeeMessages = NotifWatcher.instance != null;
        }
        if (i.mode == Config.WAIT) {
            i.feedShut = Rules.feedShut(this) != null;
            i.openNow = openNow(pkg);
        }
        return Policy.decide(i);
    }

    /** Someone on the list wrote since you were last there, or you were just talking to them. */
    private boolean talking(String pkg) {
        return NotifWatcher.personWrote(this, pkg) != null
                || talkingUntil.getOrDefault(pkg, 0L) > SystemClock.elapsedRealtime();
    }

    private static boolean openNow(String key) {
        Pass p = passes.get(key);
        return p != null && p.open(SystemClock.elapsedRealtime());
    }

    /** Ringing or talking in this app. Three signs, because each app shows it differently. */
    private boolean inCall(String pkg) {
        if (NotifWatcher.callActive(pkg)) return true;
        String c = pkg.equals(fg) ? fgCls.toLowerCase(Locale.ROOT) : "";
        if (c.contains("voip") || c.contains("incall") || c.contains("callactivity")) return true;
        if (!Config.get(this).messaging(pkg) && !Config.CALLS.contains(pkg)) return false;
        int m = getSystemService(AudioManager.class).getMode();
        return m == AudioManager.MODE_RINGTONE || m == AudioManager.MODE_IN_CALL
                || m == AudioManager.MODE_IN_COMMUNICATION;
    }

    /** What a count can say besides its number: the next opening shuts messages, or starts a break. */
    private static final int LAST_MESSAGES = -1;
    private static final int LAST_FEED = -2;
    private static final int LAST_OTHER = -3;

    /**
     * Counts an opening toward the limits, and starts the break or shuts messages when it was one
     * too many. Not counted: the basics, calls, meditation, parts of Android, arriving from the
     * gate, a message from your people, and coming back to a chat from something it led to.
     */
    private int countOpening(String pkg) {
        Config.Snapshot s = Config.get(this);
        if (Config.NEVER_GATE.contains(pkg) || Config.CALLS.contains(pkg) || Config.meditation(pkg)
                || Apps.system(this, pkg) || Apps.basic(this, pkg) || Locks.on(this, Locks.EMERGENCY)) return 0;
        long now = SystemClock.elapsedRealtime();
        if (pkg.equals(arrivingPkg) && now - arrivingAt < 10_000) {
            arrivingPkg = null;
            return 0;
        }
        int mode = s.mode(pkg);
        if (mode == Config.PEOPLE) return countMessages(pkg, now);
        // While everything is shut anyway, a try isn't an opening.
        Policy.Act act = judge(pkg);
        if (act == Policy.Act.NIGHT || act == Policy.Act.BREAK || act == Policy.Act.MORNING) return 0;
        // Back in a feed that is open for you: the same visit.
        if (mode == Config.WAIT) return act == Policy.Act.ALLOW ? 0 : countFeed(Ui.label(this, pkg));
        // Going from one app to the next, from a mail to its link and back, is how work looks. Only
        // coming from the home screen, or unlocking into an app, is an opening.
        if (Config.MESSAGING.contains(pkg) || Locks.on(this, Locks.FOCUS)
                || before != null && !before.equals(pkg)) return 0;
        return countOther(Ui.label(this, pkg));
    }

    private int countMessages(String pkg, long now) {
        if (inCall(pkg) || Locks.on(this, Locks.TRAVEL)) return 0;
        Long left = leftAt.get(pkg);
        // Back from a link, a photo, the map or the calendar: the same visit. A few times, at most.
        if (left != null && now - left < SAME_VISIT_MS && (sinceBasic || !sinceHome)
                && Rules.count(this, "back_" + pkg, Rules.MSG_WINDOW_MS, 99) <= 4) return 0;
        boolean talking = talking(pkg);
        if (!talking && judge(pkg) != Policy.Act.ALLOW) return 0;
        Stats.add(this, Stats.MESSAGES, 1);
        if (talking) return 0;
        int opens = Rules.count(this, pkg, Rules.MSG_WINDOW_MS, Rules.MSG_OPENS + 1);
        if (opens > Rules.MSG_OPENS) {
            Rules.shutMessages(this, pkg);
            GateLog.add(this, GateLog.LOOP, Ui.label(this, pkg), null, Rules.MSG_LOCK_MIN);
        }
        return opens == Rules.MSG_OPENS ? LAST_MESSAGES : 0;
    }

    /** One opening of a feed, app or site. The fourth within ten minutes starts a break. */
    private int countFeed(String label) {
        if (!Config.get(this).loopOn || Locks.on(this, Locks.EMERGENCY) || Locks.on(this, Locks.BREAK)) return 0;
        int n = Rules.count(this, "feeds", Rules.FEED_WINDOW_MS, Rules.FEED_OPENS + 1);
        Diag.log(this, "Feed " + n + " of " + Rules.FEED_OPENS + " in 10 min: " + label);
        if (n > Rules.FEED_OPENS) takeBreak("Four feeds within ten minutes.", label, null);
        return n == Rules.FEED_OPENS ? LAST_FEED : 0;
    }

    /** One opening of any other app. The sixth within three minutes starts a break. */
    private int countOther(String label) {
        if (!Config.get(this).loopOn) return 0;
        int n = Rules.count(this, "others", Rules.LOOP_WINDOW_MS, Rules.LOOP_LAUNCHES);
        if (n >= Rules.LOOP_LAUNCHES) takeBreak("Six openings within three minutes.", label, null);
        return n == Rules.LOOP_LAUNCHES - 1 ? LAST_OTHER : 0;
    }

    private void takeBreak(String why, String label, String detail) {
        int min = Rules.startBreak(this, why);
        Diag.log(this, "Break of " + min + " min: " + why);
        GateLog.add(this, GateLog.LOOP, label, detail, min);
    }

    /** After "Open" at the gate the app normally just reappears. If it doesn't, bring it back. */
    void arrive(String pkg) {
        handler.postDelayed(() -> safely("bring the app back", () -> {
            String top = top();
            if (top == null || !Apps.isHome(this, top) || !openNow(pkg)) return;
            Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null) Ui.start(this, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }), 900);
    }

    /** "Back to what I was doing": the app you came from, if that is a place to go back to. */
    boolean goBackTo(String from) {
        String pkg = before;
        if (pkg == null || pkg.equals(from) || Config.get(this).mode(pkg) == Config.WAIT
                || judge(pkg) != Policy.Act.ALLOW) return false;
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return false;
        arrivingPkg = pkg;
        arrivingAt = SystemClock.elapsedRealtime();
        return Ui.start(this, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    // ---- Acting on it

    private static String warning(int openings) {
        return openings == LAST_FEED ? "Third time in 10 minutes. The next one starts a break." : null;
    }

    /** openings: what {@link #countOpening} said, 0 when there is nothing to say. */
    private void enforce(Policy.Act act, int openings, boolean isOpening) {
        String pkg = fg;
        if (act == Policy.Act.ALLOW) {
            blocked = false;
            schedulePassEnd(pkg);
            if (isOpening) openingNudge(pkg, openings);
            return;
        }
        if (!blocked || isOpening) Diag.log(this, "Stopped " + pkg + ": " + act);
        blocked = true;
        covered = pkg;
        Config.Snapshot s = Config.get(this);
        if (s.mode(pkg) == Config.WAIT) Media.pause(this, pkg);
        String label = Ui.label(this, pkg);
        switch (act) {
            case NIGHT:
                show(new Intent(this, NightActivity.class), "night");
                return;
            case BREAK:
                show(new Intent(this, CooldownActivity.class), "break");
                return;
            case MORNING:
                show(new Intent(this, MorningActivity.class), "morning");
                return;
            case MESSAGES_FOCUS:
                showGate(GateActivity.SHUT, pkg, null, "Study focus, "
                                + Rules.minutes(Locks.left(this, Locks.FOCUS)) + " min left.",
                        label + " opens if someone on your list writes. Calls ring through.");
                break;
            case MESSAGES_SHUT:
                long left = Locks.left(this, Locks.MESSAGES + pkg);
                showGate(GateActivity.SHUT, pkg, null, label + " is shut until "
                                + Clock.local().plusSeconds(left / 1000 + 59).format(DateTimeFormatter.ofPattern("HH:mm")) + ".",
                        "That was more than " + Rules.MSG_OPENS + " openings in 10 minutes. It still opens if "
                                + "someone on your list writes, and calls ring through.");
                break;
            case FEED_SHUT:
                if (isOpening) GateLog.add(this, GateLog.ESCAPE, label, null, 0);
                showGate(GateActivity.SHUT, pkg, null, label + " is shut.", Rules.feedShut(this));
                break;
            default:
                showGate(justEnded(pkg) ? GateActivity.TIME_UP : GateActivity.ASK, pkg, null, null, warning(openings));
        }
        Locks.extend(this, Locks.STOPPED, Rules.STOPPED_MIN * 60_000L);
    }

    /** Its pass ran out while you were in it, so the screen says so instead of asking again. */
    private static boolean justEnded(String key) {
        Pass p = passes.get(key);
        long over = p == null ? Long.MAX_VALUE : SystemClock.elapsedRealtime() - p.end;
        return over >= 0 && over < 30_000;
    }

    private void schedulePassEnd(String key) {
        Pass p = passes.get(key);
        if (p == null) return;
        handler.removeCallbacks(expiryTask);
        long in = p.end - SystemClock.elapsedRealtime();
        if (in >= 0) handler.postDelayed(expiryTask, in + 200);
    }

    private void showGate(String kind, String pkg, String site, String headline, String detail) {
        show(new Intent(this, GateActivity.class)
                .putExtra(GateActivity.EXTRA_KIND, kind)
                .putExtra(GateActivity.EXTRA_PKG, pkg)
                .putExtra(GateActivity.EXTRA_SITE, site)
                .putExtra(GateActivity.EXTRA_HEADLINE, headline)
                .putExtra(GateActivity.EXTRA_DETAIL, detail), kind + " " + (site != null ? site : pkg));
    }

    /**
     * Brings up a Gate screen and checks a moment later that it is there. If the app is still on
     * top, Gate tries twice more and then goes Home. Android lets a bound accessibility service
     * start screens from the background, but a start can still get lost.
     */
    private void show(Intent i, String key) {
        long now = SystemClock.uptimeMillis();
        boolean same = key.equals(screenKey);
        if (same && now - screenAt < 600) return;
        if (!same || now - screenAt > 8000) {
            screenTries = 0;
            screenWaits = 0;
        }
        screenKey = key;
        screenAt = now;
        // "No user action" keeps a video from jumping into picture-in-picture as Gate covers it.
        screen = i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION
                | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS | Intent.FLAG_ACTIVITY_NO_USER_ACTION);
        startScreen();
    }

    private void startScreen() {
        try {
            startActivity(screen);
        } catch (Throwable t) {
            Diag.e(this, "show " + screenKey, t);
        }
        handler.removeCallbacks(verifyTask);
        handler.postDelayed(verifyTask, 1200);
    }

    /** You pressed a button on the Gate screen, so it is meant to be gone. */
    void answered() {
        handler.removeCallbacks(verifyTask);
        screen = null;
        blocked = false;
        blockedSite = null;
        checkBrowserSoon(400);
    }

    private void verify() {
        if (!blocked && blockedSite == null || fg == null || screen == null
                || fg.equals(getPackageName()) || !fg.equals(top())) return;
        if (App.screenUp && screenWaits++ < 8) { // it's in front, a busy phone just hasn't drawn it yet
            handler.postDelayed(verifyTask, 1200);
            return;
        }
        screenTries++;
        if (screenTries <= 2) {
            Diag.log(this, "The Gate screen isn't there yet, try " + (screenTries + 1));
            startScreen();
        } else {
            Diag.log(this, "The Gate screen didn't come up, going Home instead");
            screenTries = 0;
            performGlobalAction(GLOBAL_ACTION_HOME);
        }
    }

    // ---- The browser

    private void checkBrowserSoon(long delay) {
        handler.removeCallbacks(browserTask);
        long since = SystemClock.uptimeMillis() - browserCheckedAt;
        handler.postDelayed(browserTask, Math.max(delay, 500 - since));
    }

    /** Asks for a look at the toolbar. The answer arrives in {@link #read}. */
    private void checkBrowser() {
        String pkg = fg;
        if (blocked || blockedSite != null || browserBusy || reader == null || !Apps.browser(this, pkg)) return;
        browserCheckedAt = SystemClock.uptimeMillis();
        browserBusy = true;
        int h = getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds().height();
        float density = getResources().getDisplayMetrics().density;
        reader.post(() -> {
            Toolbar.Reading r = null;
            try {
                AccessibilityNodeInfo root = getRootInActiveWindow();
                if (root != null && root.getPackageName() != null && pkg.contentEquals(root.getPackageName())) {
                    r = toolbar.read(root, pkg, h, density);
                }
            } catch (Throwable t) {
                Diag.e(this, "read the browser's toolbar", t);
            }
            final Toolbar.Reading done = r;
            handler.post(() -> {
                browserBusy = false;
                if (done != null) safely("judge a page", () -> read(done));
                else if (leavingKey != null && SystemClock.uptimeMillis() - leavingAt < 8000) checkBrowserSoon(600);
            });
        });
    }

    private void read(Toolbar.Reading r) {
        if (!r.pkg.equals(fg) || blocked || blockedSite != null) return;
        if (checkPace(r)) return;
        if (r.address != null) {
            lastAddress = r.address;
            site = Config.get(this).matchSite(lastAddress);
            webAppSince = 0;
        } else if (r.noPage()) {
            lastAddress = "";
            site = null;
            webAppSince = 0;
        } else if (site == null) {
            noAddress();
        } else if (SystemClock.uptimeMillis() - enteredAt < 4000) {
            checkBrowserSoon(1000); // just came back, the toolbar may still be on its way
            return;
        } // else a video in full screen, or the toolbar scrolled away: still the same page
        lastSite.put(r.pkg, site);
        if (site == null) {
            leavingKey = null;
            return;
        }

        String key = "site:" + site;
        String shut = Rules.feedShut(this);
        if (shut == null && openNow(key)) schedulePassEnd(key);
        else stopSite(r.pkg, site, key, shut);
    }

    /**
     * A site added to the home screen from a browser runs without a toolbar, so there is no telling
     * which one it is. Gate treats it like a feed once that lasts.
     */
    private void noAddress() {
        String cls = fgCls.toLowerCase(Locale.ROOT);
        if (!cls.endsWith("externalappbrowseractivity") && !cls.contains("webapp") && !cls.contains("webapk")) return;
        long now = SystemClock.uptimeMillis();
        if (webAppSince == 0) {
            webAppSince = now;
            checkBrowserSoon(4500);
        } else if (now - webAppSince > 4000) {
            site = WEB_APP;
            lastAddress = "";
        }
    }

    private void stopSite(String pkg, String site, String key, String shut) {
        long now = SystemClock.uptimeMillis();
        Media.pause(this, pkg);
        if (key.equals(leavingKey) && now - leavingAt < 15_000) {
            // You turned back at the gate. First try the page before this one, then a new tab.
            if (backTries++ == 0) {
                performGlobalAction(GLOBAL_ACTION_BACK);
                checkBrowserSoon(1200);
            } else {
                leavingKey = null;
                newTab(pkg);
            }
            return;
        }
        backTries = 0;
        boolean ended = justEnded(key);
        int openings = ended ? 0 : countFeed(site);
        if (Locks.on(this, Locks.BREAK)) {
            enforce(judge(pkg), 0, false);
            return;
        }
        Diag.log(this, "Stopped " + site + (shut != null ? ": shut" : ended ? ": time is up" : ": asking"));
        if (shut != null) GateLog.add(this, GateLog.ESCAPE, site, null, 0);
        blockedSite = site;
        covered = pkg;
        if (shut != null) showGate(GateActivity.SHUT, pkg, site, site + " is shut.", shut);
        else showGate(ended ? GateActivity.TIME_UP : GateActivity.ASK, pkg, site, null, warning(openings));
        Locks.extend(this, Locks.STOPPED, Rules.STOPPED_MIN * 60_000L);
    }

    private void newTab(String pkg) {
        Diag.log(this, "Opened a new tab to get off the page");
        site = null;
        lastSite.remove(pkg);
        Intent i = Browsers.mozilla(pkg)
                ? new Intent("org.mozilla.fenix.OPEN_TAB").setClassName(pkg, "org.mozilla.fenix.IntentReceiverActivity")
                : null;
        if (i == null || !Ui.start(this, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
            performGlobalAction(GLOBAL_ACTION_HOME);
        }
    }

    /** A video left running in a corner stops when its time is up. */
    private void stopLeftovers() {
        maybePlaying.entrySet().removeIf(e -> {
            if (openNow(e.getKey()) && Rules.feedShut(this) == null) return false;
            if (!e.getValue().equals(fg)) Media.pause(this, e.getValue());
            return true;
        });
    }

    /** New tabs and sites per minute. Returns true if that just started a break. */
    private boolean checkPace(Toolbar.Reading r) {
        String pkg = r.pkg;
        if ("overview".equals(r.tabKind)) return false;
        if (r.tabs >= 0 && !r.tabKind.equals(tabKind)) {
            tabKind = r.tabKind;
            pace.otherTabs();
        }
        String host = r.address == null ? null : Config.cleanSite(r.address);
        int n = pace.see(host, r.tabs, SystemClock.elapsedRealtime());
        Config.Snapshot s = Config.get(this);
        if (n == 0 || !s.tabsOn || Locks.on(this, Locks.EMERGENCY) || Locks.on(this, Locks.BREAK)) return false;
        if (n >= TabPace.LIMIT) {
            pace.clear();
            takeBreak("Ten new tabs or sites within a minute.", Ui.label(this, pkg), n + " pages in a minute");
            enforce(judge(pkg), 0, false);
            return true;
        }
        if (n >= TabPace.WARN && s.nudgeOn) {
            nudge.show(Ui.label(this, pkg), n + " pages in a minute.",
                    "At " + TabPace.LIMIT + " the phone takes a break. Pick one and read it.", false, false);
        }
        return false;
    }

    // ---- Time and popups

    /** The feed you're in with a valid pass, or null. */
    private String openFeed() {
        if (fg == null || blocked) return null;
        Config.Snapshot s = Config.get(this);
        if (s.mode(fg) == Config.WAIT) return openNow(fg) ? fg : null;
        if (!Apps.browser(this, fg)) return null;
        return site != null && openNow("site:" + site) ? "site:" + site : null;
    }

    private void countTime() {
        long now = SystemClock.elapsedRealtime();
        long d = Math.min(TICK_MS + 5000, Math.max(0, now - lastTickAt));
        lastTickAt = now;
        stayMs += d;
        for (Map.Entry<String, String> e : maybePlaying.entrySet()) { // a video in a corner is feed time too
            if (!e.getValue().equals(fg) && openNow(e.getKey()) && Media.playing(this, e.getValue())) {
                Stats.add(this, Stats.FEEDS, d);
            }
        }
        if (blocked || fg == null) return;
        Stats.add(this, Stats.FEEDS, feedTime(now - d, now));
        if (blockedSite == null && Apps.browser(this, fg) && !lastAddress.isEmpty()) {
            Stats.addSite(this, Config.cleanSite(lastAddress), d);
        }
    }

    /** How much of this stretch was spent in a feed that was open. Its time may have just run out. */
    private long feedTime(long from, long to) {
        String key = Config.get(this).mode(fg) == Config.WAIT ? fg
                : site != null && Apps.browser(this, fg) ? "site:" + site : null;
        Pass p = key == null ? null : passes.get(key);
        return p == null ? 0 : Math.max(0, Math.min(to, p.end) - Math.max(from, p.start));
    }

    private void endStay() {
        if (usableTime()) countTime();
        stayMs = 0;
        nudgedMinute = 0;
        lastTickAt = SystemClock.elapsedRealtime();
    }

    /** Only while ticks are running. Otherwise the time since the last tick was screen-off time. */
    private boolean usableTime() {
        return handler.hasCallbacks(tickTask) && getSystemService(PowerManager.class).isInteractive();
    }

    private void openingNudge(String pkg, int openings) {
        if (!Config.get(this).nudgeOn) return;
        String label = Ui.label(this, pkg);
        if (openings == LAST_MESSAGES) {
            nudge.show(label, "Third time in 10 minutes.", "Opening " + label + " again shuts it for "
                    + Rules.MSG_LOCK_MIN + " minutes. If you want to talk to someone, call them.", true, true);
        } else if (openings == LAST_OTHER) {
            nudge.show(label, "Five openings in 3 minutes.",
                    "The next one starts a break. What did you pick up the phone for?", false, true);
        }
    }

    /**
     * Each swipe in a feed holds back the next one, a little longer the longer you are in it. Not
     * when you came to answer, post or look something up.
     */
    private void drag(String pkg) {
        if (!pkg.equals(fg) || blocked || brake == null || !Config.get(this).dragOn) return;
        long up = SystemClock.uptimeMillis();
        if (up < brakeFreeAt) return;
        String feed = openFeed();
        Pass p = feed == null ? null : passes.get(feed);
        if (p == null || GateActivity.onErrand(p.reason)) return;
        long wait = Drag.after(SystemClock.elapsedRealtime() - p.since);
        // Nothing may come between you and a keyboard, a popup of Gate's or a call.
        if (wait == 0 || nudge.showing() || keyboardUp()
                || getSystemService(AudioManager.class).getMode() != AudioManager.MODE_NORMAL) return;
        brakeFreeAt = up + wait + Drag.GAP_MS;
        brake.up(wait);
    }

    private boolean keyboardUp() {
        for (AccessibilityWindowInfo w : getWindows()) {
            if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) return true;
        }
        return false;
    }

    /** Halfway through a feed, and during long stays in messages, the browser and Claude. */
    private void midwayNudges() {
        Config.Snapshot s = Config.get(this);
        if (!s.nudgeOn || fg == null || blocked || fg.equals(getPackageName())) return;
        String feed = openFeed();
        String label = Ui.label(this, fg);
        if (feed != null) {
            Pass p = passes.get(feed);
            long now = SystemClock.elapsedRealtime();
            if (p == null || now - p.start < (p.end - p.start) / 2 || !halfNudged.add(feed + p.start)) return;
            String name = feed.startsWith("site:") ? feed.substring(5) : label;
            nudge.show(name, "Halfway. " + Rules.minutes(p.end - now) + " min left on " + name + ".",
                    p.reason == null ? "" : "You came to: " + p.reason.toLowerCase(Locale.ROOT) + ". Done?", false, false);
            return;
        }
        int minute = (int) (stayMs / 60_000);
        if (minute == nudgedMinute) return;
        nudgedMinute = minute;
        boolean messaging = s.mode(fg) == Config.PEOPLE;
        boolean slow = Apps.browser(this, fg) || fg.equals("com.anthropic.claude");
        if (!messaging && !slow || !Nudge.due(messaging, minute)) return;
        nudge.show(label, minute + " minutes in " + label + ".",
                messaging ? "If it's a real conversation, carry on. A call might be quicker."
                        : "Still on what you opened it for?", messaging, false);
    }

    // ---- Recents, Gate's pages in Settings

    /**
     * The recent-apps view shows a live picture of every app, chats included, and jumps straight
     * back into them. Gate closes it as soon as it appears.
     */
    private boolean isRecents(AccessibilityEvent ev) {
        CharSequence cls = ev.getClassName();
        if (cls != null && cls.toString().contains("RecentsActivity")) return true;
        long now = SystemClock.uptimeMillis();
        if (now - recentsCheckedAt < 250) return false;
        recentsCheckedAt = now;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || root.getPackageName() == null) return false;
        String p = root.getPackageName().toString();
        if (!Apps.isHome(this, p) || p.equals(getPackageName())) return false;
        for (String id : new String[]{"clear_all", "action_screenshot"}) {
            for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByViewId(p + ":id/" + id)) {
                if (n.isVisibleToUser()) return true;
            }
        }
        return false;
    }

    private void closeRecents() {
        if (Locks.on(this, Locks.EMERGENCY) || !Config.flag(this, "recentsOn")) return;
        long now = SystemClock.uptimeMillis();
        if (now - recentsClosedAt < 700) return;
        recentsClosedAt = now;
        performGlobalAction(GLOBAL_ACTION_HOME);
    }

    /** Gate's own pages in Android's Settings, and Android's question whether to uninstall it. */
    private void guardSettings() {
        long now = SystemClock.uptimeMillis();
        handler.removeCallbacks(guardTask);
        if (now - guardCheckedAt < 200) { // look again once the page has settled
            handler.postDelayed(guardTask, 220);
            return;
        }
        guardCheckedAt = now;
        AccessibilityNodeInfo root = rootOf(GuardedPages.HOSTS);
        if (root == null || !Keeper.protecting(this)) return;
        GuardedPages.Page page = GuardedPages.showing(this, root, guardedCls);
        if (page == null || GuardedPages.needed(this, page)) return;
        shield.up(800);
        closeSettings(page.toString(), false);
        handler.postDelayed(guardTask, 300);
    }

    /** The window of one of these apps, also when a pane of Gate's own or a keyboard is over it. */
    private AccessibilityNodeInfo rootOf(Set<String> pkgs) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null && root.getPackageName() != null && pkgs.contains(root.getPackageName().toString())) return root;
        // Another app is in front, and this one is at most still sliding away.
        if (root != null && root.getPackageName() != null
                && !Config.PASS_THROUGH.contains(root.getPackageName().toString())) return null;
        for (AccessibilityWindowInfo w : getWindows()) {
            root = w.getRoot();
            if (root != null && root.getPackageName() != null && pkgs.contains(root.getPackageName().toString())
                    && root.isVisibleToUser()) return root;
        }
        return null;
    }

    /** One step back, or home when that didn't help. */
    void closeSettings(String what, boolean home) {
        long now = SystemClock.uptimeMillis();
        guardCloses = now - guardClosedAt < 6_000 ? guardCloses + 1 : 1;
        guardClosedAt = now;
        Diag.log(this, "Closed Gate's page in Settings: " + what);
        performGlobalAction(home || guardCloses > 2 ? GLOBAL_ACTION_HOME : GLOBAL_ACTION_BACK);
        if (now - guardToldAt < 4_000) return;
        guardToldAt = now;
        Toast.makeText(this, "Gate is protected. To remove it on purpose: Gate, Health, Remove Gate.",
                Toast.LENGTH_LONG).show();
    }

    /** Holding both volume keys can bring up a list with Gate in it. A tap there switches it off. */
    private void guardShortcuts() {
        long now = SystemClock.uptimeMillis();
        handler.removeCallbacks(shortcutTask);
        if (now - shortcutsCheckedAt < 250) {
            handler.postDelayed(shortcutTask, 270);
            return;
        }
        shortcutsCheckedAt = now;
        AccessibilityNodeInfo root = rootOf(Collections.singleton("android"));
        if (root == null || !Keeper.protecting(this)
                || !GuardedPages.onShortcutList(this, root, shortcutList)) return;
        shield.up(800);
        closeSettings("the accessibility shortcut", false);
        handler.postDelayed(shortcutTask, 450); // until it is really gone
    }
}
