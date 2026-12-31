package com.gmpapadopoulos.gate;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** How the last week went, and all settings. Closed during Gate's own hours, with a way in that takes ten minutes. */
public class MainActivity extends Activity {

    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("EEE HH:mm", Locale.ENGLISH);

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Runnable> refreshers = new ArrayList<>();

    private View openRoot;
    private View closedRoot;
    private boolean showingOpen;
    private TextView closedInfo;
    private Button closedBtn;

    private LinearLayout setup;
    private LinearLayout siteTime;
    private TextView week;
    private TextView log;
    private TextView travelInfo;
    private Switch travel;
    private TextView appsSummary;
    private Button notesBtn;
    private TextView osStatus;
    private EditText sites;
    private EditText feedMin;
    private EditText waitSec;
    private EditText people;
    private EditText threshold;
    private EditText instead;
    private EditText docUrl;
    private EditText osUrl;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Rules.init(this);
        if (getIntent().hasCategory(Intent.CATEGORY_LAUNCHER)) { // Gate's icon opens its home
            Ui.start(this, new Intent(this, HomeActivity.class));
            finish();
            return;
        }
        closedRoot = closedScreen();
    }

    // ---- Open or closed

    @Override
    protected void onResume() {
        super.onResume();
        showingOpen = false; // draw it fresh, other parts of Gate may have changed something
        openRoot = null;
        clock.run();
    }

    @Override
    protected void onPause() {
        handler.removeCallbacksAndMessages(null);
        if (showingOpen) saveFields();
        super.onPause();
    }

    /** Checks every second whether the settings may be open. 23:00 can come while you are in here. */
    private final Runnable clock = new Runnable() {
        @Override
        public void run() {
            boolean closed = Rules.settingsClosed(MainActivity.this);
            if (!closed && !showingOpen) {
                openRoot = openScreen();
                setContentView(openRoot);
                showingOpen = true;
                refresh();
                OsDay.load(MainActivity.this, MainActivity.this::refresh);
            } else if (closed && (showingOpen || openRoot == null && closedRoot.getParent() == null)) {
                if (showingOpen) saveFields();
                showingOpen = false;
                setContentView(closedRoot);
            }
            if (closed) refreshClosed();
            handler.postDelayed(this, 1000);
        }
    };

    private View closedScreen() {
        LinearLayout col = Ui.column(this);
        col.setGravity(Gravity.CENTER_VERTICAL);
        col.addView(Ui.text(this, "Gate's settings are closed.", 26, true, false));
        closedInfo = Ui.text(this, "", 16, false, false);
        col.addView(closedInfo, Ui.lp(this, 8));
        closedBtn = Ui.primary(this, "Ask to open them (10 minute wait)");
        closedBtn.setOnClickListener(v -> {
            Rules.askSettings(this);
            refreshClosed();
        });
        col.addView(closedBtn, Ui.lp(this, 20));
        Button notes = Ui.secondary(this, "Notes");
        notes.setOnClickListener(v -> Notes.showDialog(this, null));
        col.addView(notes, Ui.lp(this, 8));
        Button health = Ui.secondary(this, "Health and emergency exit");
        health.setOnClickListener(v -> Ui.start(this, new Intent(this, HealthActivity.class)));
        col.addView(health);
        return Ui.screen(this, col);
    }

    private void refreshClosed() {
        long sec = (Rules.settingsOpenIn(this) + 999) / 1000;
        closedBtn.setEnabled(sec == 0);
        closedInfo.setText(sec > 0
                ? String.format(Locale.ROOT, "Opening in %d:%02d. They stay open for 5 minutes after that. "
                + "You can leave this screen.", sec / 60, sec % 60)
                : "From 23:00 to 08:30, until the morning ritual is done, during a break, focus or shut messages, and for 10 minutes after "
                + "Gate stopped you, changes wait 10 minutes. The wait outlasts most urges.");
    }

    // ---- The settings themselves

    private View openScreen() {
        refreshers.clear();
        LinearLayout col = Ui.column(this);
        col.addView(Ui.text(this, "Gate", 32, true, false));
        setup = new LinearLayout(this);
        setup.setOrientation(LinearLayout.VERTICAL);
        col.addView(setup);

        col.addView(Ui.header(this, "Your week"));
        week = Ui.text(this, "", 15, false, false);
        col.addView(week);

        col.addView(Ui.header(this, "Where your browser time went"));
        siteTime = new LinearLayout(this);
        siteTime.setOrientation(LinearLayout.VERTICAL);
        col.addView(siteTime);

        col.addView(Ui.header(this, "Feeds"));
        col.addView(note("Instagram, YouTube, LinkedIn, Vinted and the like, as apps and as sites. The gate asks what you "
                + "came for and opens for a few minutes. They are shut from 23:00 to 08:30, during focus, and "
                + "when the day's minutes are used."));
        col.addView(note("Minutes per day for all feeds together. It goes down at any time, and up by 10 once a week. 0 switches them off."));
        feedMin = number(Config.get(this).feedMin);
        col.addView(feedMin);
        col.addView(note("Seconds to wait before a feed opens"));
        waitSec = number(Config.get(this).waitSec);
        col.addView(waitSec);
        col.addView(note("Sites, one per line. A name without a dot, like vinted, covers every country."));
        sites = Ui.field(this, "instagram.com", true, false);
        sites.setText(Config.sitesRaw(this));
        col.addView(sites);
        appsSummary = Ui.text(this, "", 14, false, false);
        col.addView(appsSummary, Ui.lp(this, 8));
        Button choose = Ui.secondary(this, "Choose apps");
        choose.setOnClickListener(v -> Ui.start(this, new Intent(this, AppsActivity.class)));
        col.addView(choose);

        col.addView(Ui.header(this, "Messages"));
        col.addView(note("WhatsApp and Messenger open freely, 3 times in 10 minutes. The 4th time shuts them for "
                + Rules.MSG_LOCK_MIN + " minutes, and feeds with them. Calls always ring. A message from one of your people "
                + "opens the chat at any time but the night, and never counts."));
        col.addView(note("Your people, one per line, spelled like in your chat list. Add a number with its country "
                + "code for a call button on Gate's screens."));
        people = Ui.field(this, "Mum, +30 69...\nMaria", true, false);
        people.setText(Config.peopleCombinedRaw(this));
        col.addView(people);
        col.addView(note("A chat also gets through once it has this many new messages"));
        threshold = number(Config.get(this).threshold);
        col.addView(threshold);

        col.addView(Ui.header(this, "What to do instead"));
        col.addView(note("One per line. Gate shows one of these when it stops you."));
        instead = Ui.field(this, "Walk around the block", true, false);
        instead.setText(Config.insteadRaw(this));
        col.addView(instead);

        Button save = Ui.primary(this, "Save");
        save.setOnClickListener(v -> {
            saveFields();
            if (saveFeedMin()) Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
            refresh();
        });
        col.addView(save, Ui.lp(this, 16));

        col.addView(Ui.header(this, "Rules"));
        rule(col, "Night lock, 03:00 to 07:00. 150 typed words open it early", "nightOn", () -> !Rules.nightActive(this));
        rule(col, "Morning ritual, 07:00: write 120 words, then sit for 5 minutes", "morningOn", () -> !Rules.morningActive(this));
        rule(col, "Before that, 30 minutes without the phone. 3 early starts a week", "wakeOn", () -> !Rules.morningActive(this));
        rule(col, "Breaks: the 4th feed in 10 minutes, or the 6th opening of other apps from the home screen in 3 minutes, rests the phone "
                + "for 3 minutes. The 3rd break in an hour takes 20", "loopOn", () -> !Locks.on(this, Locks.BREAK));
        rule(col, "Fast browsing: 10 new tabs or sites in a minute start the same break", "tabsOn", () -> !Locks.on(this, Locks.BREAK));
        rule(col, "Close the recent apps view, which shows every chat and jumps back into it", "recentsOn", () -> true);
        rule(col, "Feeds get heavier: after 3 minutes each swipe waits a little longer than the last", "dragOn", () -> true);
        rule(col, "Notifications of feed apps come together at 9:00, 13:00 and 18:00", "batchOn", () -> true);
        rule(col, "Popups while you're in it", "nudgeOn", () -> true);
        rule(col, "Grey screen, 23:00 to 08:30", "grayOn", () -> true);
        rule(col, "Quiet nights, 23:00 to 07:00: notifications stay silent, calls ring", "quietOn", () -> true);

        col.addView(Ui.header(this, "Travel"));
        travel = new Switch(this);
        travel.setText("No message limits for 24 hours");
        travel.setTextSize(15);
        travel.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        travel.setOnClickListener(v -> toggleTravel());
        col.addView(travel);
        travelInfo = note("");
        col.addView(travelInfo);

        col.addView(Ui.header(this, "Notes"));
        rule(col, "Offer new notes to Google Keep. You press Save there", "keepOn", () -> true);
        notesBtn = Ui.secondary(this, "");
        notesBtn.setOnClickListener(v -> Notes.showDialog(this, this::refresh));
        col.addView(notesBtn);
        col.addView(note("Prefer a Google Doc? Its link, for copy and paste:"));
        docUrl = Ui.field(this, "https://docs.google.com/document/d/...", false, false);
        docUrl.setText(Config.docUrl(this));
        col.addView(docUrl);

        col.addView(Ui.header(this, "Michalis OS"));
        col.addView(note("Gate's home shows today's outcome from a calendar event that starts with [OS]."));
        osUrl = Ui.field(this, "https://claude.ai/artifact/...", false, false);
        osUrl.setText(Config.osUrl(this));
        col.addView(osUrl);
        osStatus = note("");
        col.addView(osStatus);
        if (!OsDay.allowed(this)) {
            Button cal = Ui.secondary(this, "Allow calendar access");
            cal.setOnClickListener(v -> requestPermissions(new String[]{Manifest.permission.READ_CALENDAR}, 7));
            col.addView(cal);
        }

        col.addView(Ui.header(this, "Protection"));
        col.addView(note("Android refuses to uninstall or stop Gate, and its pages in Android's Settings stay closed. "
                + "Removing it on purpose takes a day and starts in Health."
                + (Keeper.able(this) ? "" : " Safe mode can still leave it off, until you do the one-time computer step.")));
        Button home = Ui.secondary(this, "Use Gate as my home screen");
        home.setOnClickListener(v -> Ui.start(this, new Intent(Settings.ACTION_HOME_SETTINGS)));
        col.addView(home);
        Button health = Ui.secondary(this, "Health and emergency exit");
        health.setOnClickListener(v -> Ui.start(this, new Intent(this, HealthActivity.class)));
        col.addView(health);

        col.addView(Ui.header(this, "Log"));
        log = Ui.text(this, "", 14, false, true);
        col.addView(log);
        col.addView(Ui.text(this, "Gate has no internet access. Notes and reports leave this phone only when you "
                + "send them.", 12, false, true), Ui.lp(this, 24));
        return Ui.screen(this, col);
    }

    private TextView note(String s) {
        return Ui.text(this, s, 14, false, true);
    }

    private EditText number(int value) {
        EditText e = Ui.field(this, "", false, true);
        e.setText(String.valueOf(value));
        return e;
    }

    private void rule(LinearLayout col, String label, String key, BooleanSupplier canTurnOff) {
        Switch sw = new Switch(this);
        sw.setText(label);
        sw.setTextSize(15);
        sw.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        sw.setOnClickListener(v -> {
            boolean on = sw.isChecked();
            if (!on && !canTurnOff.getAsBoolean()) {
                sw.setChecked(true);
                Toast.makeText(this, "Not while it is active.", Toast.LENGTH_LONG).show();
                return;
            }
            if (on && key.equals("morningOn")) Rules.markMorningDone(this); // starts tomorrow
            Config.setFlag(this, key, on);
            Modes.apply(this);
            refresh();
        });
        refreshers.add(() -> sw.setChecked(Config.flag(this, key)));
        col.addView(sw);
    }

    private void toggleTravel() {
        if (!travel.isChecked()) {
            Locks.clear(this, Locks.TRAVEL);
        } else {
            String no = Rules.travelBlocked(this);
            if (no == null) Rules.startTravel(this);
            else Toast.makeText(this, no, Toast.LENGTH_LONG).show();
        }
        refresh();
    }

    private void saveFields() {
        if (people == null) return;
        Config.savePeopleCombined(this, people.getText().toString());
        Config.setDocUrl(this, docUrl.getText().toString());
        Config.setOsUrl(this, osUrl.getText().toString());
        Config.save(this, sites.getText().toString(), instead.getText().toString(),
                Math.max(2, Ui.parseInt(threshold.getText().toString(), 10)),
                Math.max(3, Math.min(120, Ui.parseInt(waitSec.getText().toString(), 15))),
                Config.get(this).feedMin);
    }

    /** Only with the Save button, never a half-typed number. False when it couldn't be all of it. */
    private boolean saveFeedMin() {
        int cur = Config.get(this).feedMin;
        int want = Math.max(0, Math.min(240, Ui.parseInt(feedMin.getText().toString(), cur)));
        if (cur - want > Rules.RAISE_MIN) { // perhaps a digit is missing, and the way back is slow
            new AlertDialog.Builder(this).setTitle("From " + cur + " to " + want + " minutes a day?")
                    .setMessage("It only goes back up by " + Rules.RAISE_MIN + " minutes a week.")
                    .setPositiveButton("Yes, " + want, (d, w) -> Config.setFeedMin(this, want))
                    .setNegativeButton("Keep " + cur, (d, w) -> feedMin.setText(String.valueOf(cur))).show();
            return false;
        }
        int min = want <= cur ? want : Rules.canRaise(this) ? Math.min(want, cur + Rules.RAISE_MIN) : cur;
        if (min > cur) Rules.raised(this);
        if (min != cur) Config.setFeedMin(this, min);
        feedMin.setText(String.valueOf(min));
        if (min == want) return true;
        Toast.makeText(this, min == cur ? "Feed time went up this week already. Next time from Monday."
                : "Up by " + Rules.RAISE_MIN + " minutes, that's the most in one week.", Toast.LENGTH_LONG).show();
        return false;
    }

    // ---- Keeping it up to date

    private void refresh() {
        if (!showingOpen) return;
        for (Runnable r : refreshers) r.run();

        setup.removeAllViews();
        List<Setup.Item> missing = Setup.missing(this);
        for (Setup.Item i : missing) {
            setup.addView(Ui.text(this, i.what, 15, true, false), Ui.lp(this, 8));
            Button fix = Ui.primary(this, i.button);
            fix.setOnClickListener(v -> Ui.start(this, i.fix));
            setup.addView(fix);
        }
        if (!missing.isEmpty()) {
            setup.addView(note("If Android calls a setting restricted: App info, three dots at the top right, "
                    + "\"Allow restricted settings\", then try again."));
            Button info = Ui.secondary(this, "Open App info");
            info.setOnClickListener(v -> openAppInfo());
            setup.addView(info);
        } else {
            setup.addView(note("Everything Gate needs is on."));
        }

        StringBuilder apps = new StringBuilder();
        for (String p : AppsActivity.gated(this)) {
            if (apps.length() > 0) apps.append(", ");
            apps.append(Ui.label(this, p));
        }
        appsSummary.setText(apps.length() == 0 ? "No feed apps installed." : "Feed apps: " + apps);

        long left = Locks.left(this, Locks.TRAVEL);
        String no = Rules.travelBlocked(this);
        travel.setChecked(left > 0);
        travelInfo.setText(left > 0 ? "On until " + Clock.local().plusSeconds(left / 1000).format(DAY_TIME) + "."
                : no != null ? no : "4 times a month, at most twice in 14 days.");

        int unsent = Notes.unsent(this).size();
        notesBtn.setText(unsent == 0 ? "Notes" : "Notes (" + unsent + " waiting)");

        OsDay od = OsDay.today(this);
        osStatus.setText(!OsDay.allowed(this) ? "Calendar access is off."
                : od != null ? "Today: " + od.outcome : "No [OS] event in the calendar for today.");
        refreshWeek();
        refreshSiteTime();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (results.length > 0 && results[0] != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Android didn't allow it. Tap Permissions, Calendar here.", Toast.LENGTH_LONG).show();
            openAppInfo();
        }
        OsDay.load(this, this::refresh);
        refresh();
    }

    private void openAppInfo() {
        GuardedPages.askAppInfo();
        Ui.start(this, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName())));
    }

    private void refreshWeek() {
        List<JSONObject> events = GateLog.since(this, System.currentTimeMillis() - 7L * 24 * 3600_000);
        Map<String, Integer> n = new HashMap<>();
        Map<String, Integer> reasons = new HashMap<>();
        int focus = 0;
        for (JSONObject o : events) {
            String k = o.optString("k");
            n.merge(k, 1, Integer::sum);
            if (GateLog.OPENED.equals(k)) reasons.merge(o.optString("r", "No reason"), 1, Integer::sum);
            if (GateLog.FOCUS.equals(k)) focus += o.optInt("m");
        }
        int back = n.getOrDefault(GateLog.BACK, 0);
        int opened = n.getOrDefault(GateLog.OPENED, 0);
        StringBuilder sb = new StringBuilder();
        perDay(sb, "Unlocks", Stats.UNLOCKS, 1);
        perDay(sb, "Message openings", Stats.MESSAGES, 1);
        perDay(sb, "Minutes in feeds", Stats.FEEDS, 60_000);
        if (back + opened > 0) {
            sb.append("\nAt the gate you turned back ").append(back).append(" of ").append(back + opened).append(" times.");
        }
        if (!reasons.isEmpty()) sb.append(" You mostly opened for: ").append(top(reasons)).append('.');
        sb.append("\nMorning rituals: ").append(n.getOrDefault(GateLog.MORNING_DONE, 0)).append(" of 7");
        sb.append("\nStudy focus: ").append(focus).append(" minutes");
        sb.append("\nBreaks and shut messages: ").append(n.getOrDefault(GateLog.LOOP, 0));
        week.setText(sb.toString());

        List<String> lines = new ArrayList<>();
        for (int i = events.size() - 1; i >= 0 && lines.size() < 20; i--) {
            JSONObject o = events.get(i);
            String what = name(o.optString("k"));
            if (what == null) continue;
            String r = o.optString("r", "");
            if (r.length() > 60) r = r.substring(0, 57) + "...";
            lines.add(Instant.ofEpochMilli(o.optLong("t")).atZone(ZoneId.systemDefault()).format(DAY_TIME)
                    + "  " + what + " · " + o.optString("target") + (r.isEmpty() ? "" : " · " + r));
        }
        log.setText(lines.isEmpty() ? "Nothing yet." : String.join("\n", lines));
    }

    /** "Unlocks: 84 a day, 97 the week before". */
    private void perDay(StringBuilder sb, String label, String what, long unit) {
        long now = Stats.average(this, what, 0);
        long before = Stats.average(this, what, 7);
        sb.append(label).append(": ").append(Stats.today(this, what) / unit).append(" today");
        if (now >= 0) sb.append(", ").append(now / unit).append(" a day");
        if (before >= 0) sb.append(", ").append(before / unit).append(" the week before");
        sb.append('\n');
    }

    private void refreshSiteTime() {
        siteTime.removeAllViews();
        Config.Snapshot s = Config.get(this);
        List<Map.Entry<String, Long>> top = Stats.topSites(this, 8);
        for (Map.Entry<String, Long> e : top) {
            long min = e.getValue() / 60_000;
            if (min < 2) continue;
            String site = e.getKey();
            boolean gated = s.matchSite(site) != null;
            siteTime.addView(Ui.text(this, site + ", " + min + " min" + (gated ? " (behind the gate)" : ""), 15, false, gated));
            if (gated || min < 10) continue;
            Button b = Ui.secondary(this, "Put " + site + " behind the gate");
            b.setOnClickListener(v -> {
                saveFields();
                Config.addSite(this, site);
                sites.setText(Config.sitesRaw(this));
                refresh();
            });
            siteTime.addView(b);
        }
        if (siteTime.getChildCount() == 0) {
            siteTime.addView(note("Nothing yet. After a day or two this shows the sites that take most of your "
                    + "time, so the list below fits you."));
            return;
        }
        Button forget = Ui.secondary(this, "Forget these sites");
        forget.setOnClickListener(v -> {
            Stats.forgetSites(this);
            refresh();
        });
        siteTime.addView(forget);
    }

    private static String name(String kind) {
        switch (kind) {
            case GateLog.BACK: return "Turned back";
            case GateLog.OPENED: return "Opened";
            case GateLog.TIMEUP_DONE: return "Closed when time was up";
            case GateLog.EXTENDED: return "Five more minutes";
            case GateLog.LOOP: return "Break or shut";
            case GateLog.LOOP_NOTE: return "Note";
            case GateLog.NIGHT_OVERRIDE: return "Night lock opened early";
            case GateLog.MORNING_DONE: return "Morning ritual done";
            case GateLog.MORNING_SKIP: return "Morning skipped";
            case GateLog.WAKE_SKIP: return "Skipped the 30 minutes";
            case GateLog.EMERGENCY: return "Emergency exit";
            case GateLog.ESCAPE: return "Tried while shut";
            case GateLog.FOCUS: return "Study focus";
            case GateLog.NUDGE: return "Popup";
            case GateLog.NUDGE_CLOSED: return "Closed after a popup";
            default: return null; // written by an earlier version
        }
    }

    private static String top(Map<String, Integer> m) {
        String best = "";
        int n = 0;
        for (Map.Entry<String, Integer> e : m.entrySet()) {
            if (e.getValue() > n) {
                n = e.getValue();
                best = e.getKey();
            }
        }
        return best.isEmpty() ? "no reason given" : best;
    }
}
