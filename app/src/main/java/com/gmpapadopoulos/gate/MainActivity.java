package com.gmpapadopoulos.gate;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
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

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Settings and the weekly view. */
public class MainActivity extends Activity {

    private final Handler handler = new Handler(Looper.getMainLooper());

    private TextView notifStatus;
    private TextView a11yStatus;
    private TextView appsSummary;
    private TextView addrText;
    private TextView weekText;
    private TextView recentText;
    private EditText people;
    private EditText threshold;
    private EditText sites;
    private EditText waitSec;
    private Switch travel;
    private TextView travelInfo;
    private Button pauseBtn;
    private EditText docUrl;
    private EditText osUrl;
    private TextView osStatus;
    private Button notesBtn;
    private TextView grayStatus;
    private TextView adminStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Rules.init(this);
        LinearLayout col = Ui.column(this);
        mainRoot = Ui.screen(this, col);
        setContentView(mainRoot);

        col.addView(Ui.text(this, "Gate", 32, true, false));
        col.addView(Ui.text(this, "Your phone asks what you came for.", 16, false, true));

        // Setup
        col.addView(Ui.header(this, "Setup"));
        notifStatus = Ui.text(this, "", 15, false, false);
        col.addView(notifStatus);
        Button nb = Ui.secondary(this, "Open notification access");
        nb.setOnClickListener(v -> openNotificationAccess());
        col.addView(nb);

        a11yStatus = Ui.text(this, "", 15, false, false);
        col.addView(a11yStatus, Ui.lp(this, 8));
        Button ab = Ui.secondary(this, "Open accessibility settings");
        ab.setOnClickListener(v -> safeStart(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        col.addView(ab);

        col.addView(Ui.text(this,
                "If Android says a setting is restricted: open App info, tap the three dots in the top "
                        + "right corner, choose \"Allow restricted settings\", then try again.",
                13, false, true), Ui.lp(this, 8));
        Button info = Ui.secondary(this, "Open App info");
        info.setOnClickListener(v -> safeStart(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName()))));
        col.addView(info);

        // Daily rules
        col.addView(Ui.header(this, "Daily rules"));
        col.addView(Ui.text(this,
                "You can switch a rule off only outside its own hours, so 3 a.m. you can't undo it.",
                14, false, true));
        col.addView(ruleSwitch("Night lock, 03:00 to 07:00 (150 typed words to unlock)", "nightOn",
                () -> !Rules.nightWindow()));
        col.addView(ruleSwitch("Morning ritual: write 120 words, sit for 7 minutes", "morningOn",
                () -> !Rules.morningActive(this)));
        col.addView(ruleSwitch("Rapid use: 5 openings in 3 minutes start a 3 minute break", "loopOn",
                () -> !Rules.cooldownActive(this)));
        col.addView(ruleSwitch("Browser pace: 10 new tabs or sites in a minute start the same break", "tabsOn",
                () -> !Rules.cooldownActive(this)));
        col.addView(ruleSwitch("Popups while you're in it, before a limit and on long stays", "nudgeOn",
                () -> true));
        col.addView(ruleSwitch("Grey screen, 23:00 to 08:30", "grayOn", () -> !Rules.grayWindow()));
        grayStatus = Ui.text(this, "", 13, false, true);
        grayStatus.setTextIsSelectable(true);
        col.addView(grayStatus);

        adminStatus = Ui.text(this, "", 14, false, false);
        col.addView(adminStatus, Ui.lp(this, 8));
        Button admin = Ui.secondary(this, "Turn on uninstall protection");
        admin.setOnClickListener(v -> safeStart(new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, new ComponentName(this, AdminReceiver.class))
                .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        "Stops Gate from being uninstalled on impulse. You can still turn this off in Settings.")));
        col.addView(admin);
        Button homeBtn = Ui.secondary(this, "Use Gate as my home screen");
        homeBtn.setOnClickListener(v -> safeStart(new Intent(Settings.ACTION_HOME_SETTINGS)));
        col.addView(homeBtn);
        Button healthBtn = Ui.secondary(this, "Health and test: what Gate sees right now");
        healthBtn.setOnClickListener(v -> startActivity(new Intent(this, HealthActivity.class)));
        col.addView(healthBtn);

        // People
        col.addView(Ui.header(this, "Your people"));
        col.addView(Ui.text(this,
                "One person per line, spelled the way the name shows in your chat list. During study "
                        + "focus, WhatsApp and Messenger open only when one of them has written.",
                14, false, true));
        col.addView(Ui.text(this,
                "WhatsApp and Messenger open freely, up to 3 times in 10 minutes each. The 4th open shuts "
                        + "that app for 20 minutes, and Instagram, YouTube and your other gated apps and sites "
                        + "shut with it. Calls always ring through.",
                14, false, true), Ui.lp(this, 6));
        people = Ui.field(this, "Maria\nMom", true, false);
        people.setText(Config.peopleCombinedRaw(this));
        col.addView(people);
        col.addView(Ui.text(this, "Or when a single chat has at least this many new messages:",
                14, false, true), Ui.lp(this, 8));
        threshold = Ui.field(this, "10", false, true);
        threshold.setText(String.valueOf(Config.get(this).threshold));
        col.addView(threshold);

        // Notes
        col.addView(Ui.header(this, "Notes"));
        col.addView(Ui.text(this,
                "Notes from breaks, the Gate home screen and the morning journal are collected here, "
                        + "each with the time and where it came from. With the switch on, each one also "
                        + "goes to Google Keep: Gate opens Keep's new note and presses Save for you.",
                14, false, true));
        col.addView(ruleSwitch("Send every note to Google Keep", "keepOn", () -> true));
        col.addView(Ui.text(this, "Prefer a Google Doc? Its link, for copy and paste:", 14, false, true), Ui.lp(this, 6));
        docUrl = Ui.field(this, "https://docs.google.com/document/d/...", false, false);
        docUrl.setText(Config.docUrl(this));
        col.addView(docUrl);
        notesBtn = Ui.secondary(this, "");
        notesBtn.setOnClickListener(v -> Notes.showDialog(this, this::refreshNotesBtn));
        col.addView(notesBtn, Ui.lp(this, 6));
        refreshNotesBtn();

        // Michalis OS
        col.addView(Ui.header(this, "Michalis OS"));
        col.addView(Ui.text(this,
                "Gate's home screen can show today's outcome and tasks from your Michalis OS brief, and "
                        + "open the dashboard. The brief leaves a calendar event starting with [OS]. Gate "
                        + "reads it from the calendar on your phone, so Gate still needs no internet.",
                14, false, true));
        osUrl = Ui.field(this, "https://claude.ai/artifact/...", false, false);
        osUrl.setText(Config.osUrl(this));
        col.addView(osUrl, Ui.lp(this, 6));
        osStatus = Ui.text(this, "", 14, false, false);
        col.addView(osStatus, Ui.lp(this, 6));
        Button osAllow = Ui.secondary(this, "Allow calendar access");
        osAllow.setOnClickListener(v -> requestPermissions(
                new String[]{android.Manifest.permission.READ_CALENDAR}, 7));
        col.addView(osAllow);

        // Apps
        col.addView(Ui.header(this, "Apps behind the gate"));
        appsSummary = Ui.text(this, "", 14, false, false);
        col.addView(appsSummary);
        Button choose = Ui.secondary(this, "Choose apps");
        choose.setOnClickListener(v -> startActivity(new Intent(this, AppsActivity.class)));
        col.addView(choose);

        // Sites
        col.addView(Ui.header(this, "Sites in your browser"));
        col.addView(Ui.text(this,
                "One per line. A name without a dot, like vinted, covers every country version. "
                        + "Add the news sites you drift to.",
                14, false, true));
        sites = Ui.field(this, "instagram.com", true, false);
        sites.setText(Config.sitesRaw(this));
        col.addView(sites);
        addrText = Ui.text(this, "", 13, false, true);
        col.addView(addrText);

        // Wait
        col.addView(Ui.header(this, "The wait"));
        col.addView(Ui.text(this, "Seconds before \"Open anyway\" works:", 14, false, true));
        waitSec = Ui.field(this, "15", false, true);
        waitSec.setText(String.valueOf(Config.get(this).waitSec));
        col.addView(waitSec);

        Button save = Ui.primary(this, "Save");
        save.setOnClickListener(v -> {
            saveFields();
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
            refresh();
        });
        col.addView(save, Ui.lp(this, 20));

        // Modes
        col.addView(Ui.header(this, "Modes"));
        travel = new Switch(this);
        travel.setText("Travel mode: no message limits for 24 hours");
        travel.setTextSize(15);
        travel.setChecked(System.currentTimeMillis() < Rules.travelUntil(this));
        travel.setOnCheckedChangeListener((b, on) -> {
            boolean active = System.currentTimeMillis() < Rules.travelUntil(this);
            if (on == active) return;
            if (!on) {
                Rules.endTravel(this);
            } else {
                String no = Rules.travelBlocked(this);
                if (no != null) {
                    b.setChecked(false);
                    Toast.makeText(this, no, Toast.LENGTH_LONG).show();
                } else {
                    Rules.startTravel(this);
                }
            }
            refresh();
        });
        col.addView(travel, Ui.lp(this, 4));
        travelInfo = Ui.text(this, "", 13, false, true);
        col.addView(travelInfo);
        pauseBtn = Ui.secondary(this, "");
        pauseBtn.setOnClickListener(v -> onPauseClicked());
        col.addView(pauseBtn, Ui.lp(this, 8));

        // Week
        col.addView(Ui.header(this, "Last 7 days"));
        weekText = Ui.text(this, "", 15, false, false);
        col.addView(weekText);
        col.addView(Ui.header(this, "Recent"));
        recentText = Ui.text(this, "", 14, false, true);
        col.addView(recentText);

        col.addView(Ui.text(this,
                "Gate has no internet access. Notes and reports leave this phone only when you copy or send them yourself.", 12, false, true),
                Ui.lp(this, 24));
    }

    private View mainRoot;
    private TextView lockInfo;
    private Button lockBtn;
    private View lockRoot;

    private void buildLockScreen() {
        LinearLayout lc = Ui.column(this);
        lc.setGravity(Gravity.CENTER_VERTICAL);
        lc.setMinimumHeight(getResources().getDisplayMetrics().heightPixels - Ui.dp(this, 120));
        lc.addView(Ui.text(this, "Gate's settings are closed.", 26, true, false));
        lockInfo = Ui.text(this, "", 16, false, false);
        lc.addView(lockInfo, Ui.lp(this, 8));
        lockBtn = Ui.primary(this, "Ask to open them (10 minute wait)");
        lockBtn.setOnClickListener(v -> {
            Rules.requestSettingsUnlock(this);
            updateLock();
        });
        lc.addView(lockBtn, Ui.lp(this, 20));
        Button health = Ui.secondary(this, "Health and test");
        health.setOnClickListener(v -> startActivity(new Intent(this, HealthActivity.class)));
        lc.addView(health, Ui.lp(this, 8));
        lockRoot = Ui.screen(this, lc);
    }

    private void updateLock() {
        long now = System.currentTimeMillis();
        boolean locked = Rules.settingsLocked(this, now);
        if (!locked) {
            if (mainRoot != null && lockRoot != null && lockRoot.getParent() != null) {
                setContentView(mainRoot);
                refresh();
            }
            return;
        }
        if (lockRoot == null) buildLockScreen();
        if (lockRoot.getParent() == null) {
            saveFieldsIfPossible();
            setContentView(lockRoot);
        }
        long opens = Rules.settingsOpensAt(this);
        if (opens > 0) {
            long sec = Math.max(0, (opens - now) / 1000);
            lockInfo.setText("Opening in " + (sec / 60) + ":" + String.format(java.util.Locale.ROOT, "%02d", sec % 60)
                    + ". They stay open for 5 minutes after that.");
            lockBtn.setEnabled(false);
        } else {
            lockInfo.setText("Between 23:00 and 08:30, and during a break, changes wait 10 minutes. "
                    + "That is on purpose.");
            lockBtn.setEnabled(true);
        }
        handler.removeCallbacks(lockTick);
        handler.postDelayed(lockTick, 1000);
    }

    private final Runnable lockTick = this::updateLock;

    private void saveFieldsIfPossible() {
        try {
            saveFields();
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        updateLock();
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(lockTick);
        saveFields();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private Switch ruleSwitch(String label, String key, java.util.function.BooleanSupplier canTurnOff) {
        Switch sw = new Switch(this);
        sw.setText(label);
        sw.setTextSize(15);
        sw.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        sw.setChecked(Rules.st(this) != null && isOn(key));
        sw.setOnCheckedChangeListener((b, on) -> {
            if (!on && !canTurnOff.getAsBoolean()) {
                b.setChecked(true);
                Toast.makeText(this, "Not during its own hours. Try again later.", Toast.LENGTH_LONG).show();
                return;
            }
            if (on && key.equals("morningOn") && !isOn(key)) Rules.markMorningDone(this);
            Config.setFlag(this, key, on);
            refresh();
        });
        return sw;
    }

    private boolean isOn(String key) {
        Config.Snapshot s = Config.get(this);
        switch (key) {
            case "nightOn": return s.nightOn;
            case "morningOn": return s.morningOn;
            case "loopOn": return s.loopOn;
            case "tabsOn": return s.tabsOn;
            case "nudgeOn": return s.nudgeOn;
            case "keepOn": return s.keepOn;
            default: return s.grayOn;
        }
    }

    private void refreshNotesBtn() {
        if (notesBtn == null) return;
        int n = Notes.unsent(this).size();
        notesBtn.setText(n == 0 ? "Notes" : "Notes (" + n + " to send)");
    }

    private void saveFields() {
        if (people == null) return;
        Config.savePeopleCombined(this, people.getText().toString());
        Config.setDocUrl(this, docUrl.getText().toString());
        Config.setOsUrl(this, osUrl.getText().toString());
        Config.save(this,
                Config.peopleRaw(this),
                sites.getText().toString(),
                Math.max(2, Ui.parseInt(threshold.getText().toString(), 10)),
                Math.max(3, Ui.parseInt(waitSec.getText().toString(), 15)));
    }

    private void refresh() {
        refreshNotesBtn();
        if (osStatus != null) {
            OsDay od = OsDay.allowed(this) ? OsDay.today(this) : null;
            osStatus.setText(!OsDay.allowed(this)
                    ? "Calendar access: off."
                    : od != null ? "Calendar access: on. Found today's brief: " + od.outcome
                    : "Calendar access: on. No [OS] event for today yet.");
        }
        boolean notifOn = false;
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            notifOn = nm.isNotificationListenerAccessGranted(new ComponentName(this, NotifWatcher.class));
        } catch (Throwable ignored) {
        }
        notifStatus.setText(notifOn
                ? "Notification access: on"
                : "Notification access: off. Gate can't see who wrote until you turn it on.");

        boolean a11yOn = isAccessibilityOn();
        a11yStatus.setText(a11yOn
                ? "Gate service: on"
                : "Gate service: off. Turn on \"Gate\" under Accessibility, in Downloaded apps.");

        // Apps summary
        Config.Snapshot s = Config.get(this);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> e : s.modes.entrySet()) {
            if (!Ui.installed(this, e.getKey())) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(Ui.label(this, e.getKey())).append(": ")
                    .append(e.getValue() == Config.PEOPLE ? "3 opens in 10 minutes" : e.getValue() == Config.ALWAYS ? "always open" : "wait and say why");
        }
        appsSummary.setText(sb.length() == 0 ? "No apps yet." : sb.toString());

        String addr = GateService.lastAddress;
        addrText.setText(addr == null || addr.isEmpty()
                ? "Gate hasn't read a browser address yet. Open a site and come back here to check."
                : "Last address Gate saw in your browser: " + addr);

        grayStatus.setText(Gray.possible(this)
                ? "Grey screen: ready."
                : android.os.Build.VERSION.SDK_INT >= 35
                ? "Grey screen: off until you allow Do Not Disturb access for Gate, under Health and test."
                : "Grey screen needs a one-time permission from a computer. With the phone plugged in "
                        + "and USB debugging on, run:\nadb shell pm grant " + getPackageName()
                        + " android.permission.WRITE_SECURE_SETTINGS");
        DevicePolicyManager dpm = getSystemService(DevicePolicyManager.class);
        boolean admin = dpm != null && dpm.isAdminActive(new ComponentName(this, AdminReceiver.class));
        adminStatus.setText(admin ? "Uninstall protection: on" : "Uninstall protection: off");

        String noTravel = Rules.travelBlocked(this);
        boolean onTrip = System.currentTimeMillis() < Rules.travelUntil(this);
        travel.setChecked(onTrip);
        travelInfo.setText(onTrip ? "On until " + new SimpleDateFormat("EEE HH:mm", Locale.getDefault())
                .format(new Date(Rules.travelUntil(this))) + "."
                : noTravel != null ? noTravel
                : "4 times a month, at most twice in 14 days. Two travel days in a row are fine.");
        refreshPause();
        refreshWeek();
    }

    private boolean isAccessibilityOn() {
        String enabled = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        ComponentName cn = new ComponentName(this, GateService.class);
        return enabled.contains(cn.flattenToString()) || enabled.contains(cn.flattenToShortString());
    }

    private void openNotificationAccess() {
        Intent i = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        new ComponentName(this, NotifWatcher.class).flattenToString());
        if (!safeStart(i)) safeStart(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
    }

    private boolean safeStart(Intent i) {
        try {
            startActivity(i);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private void refreshPause() {
        Config.Snapshot s = Config.get(this);
        if (s.paused()) {
            String until = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(s.pauseUntil));
            pauseBtn.setText("Paused until " + until + ". Tap to resume now.");
        } else {
            int left = Rules.pausesLeft(this);
            pauseBtn.setText(left > 0 ? "Pause for 30 minutes (" + left + " left today)"
                    : "Both pauses for today are used");
        }
    }

    private void onPauseClicked() {
        Config.Snapshot s = Config.get(this);
        if (s.paused()) {
            Config.setPauseUntil(this, 0);
            refreshPause();
            return;
        }
        if (Rules.pausesLeft(this) == 0) return;
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("Pause Gate for 30 minutes?")
                .setMessage("Apps and sites open freely until then. WhatsApp and Messenger keep their limits, and the night lock and the morning ritual stay on. For a real emergency use Health and test.")
                .setPositiveButton("Pause", (di, w) -> {
                    Rules.usePause(this);
                    Config.setPauseUntil(this, System.currentTimeMillis() + 30 * 60_000L);
                    GateLog.add(this, GateLog.PAUSED, "Gate", null, 30);
                    refreshPause();
                })
                .setNegativeButton("Cancel", null)
                .create();
        d.setOnShowListener(di -> {
            Button p = d.getButton(AlertDialog.BUTTON_POSITIVE);
            final int[] left = {s.waitSec};
            p.setEnabled(false);
            p.setText("Pause (" + left[0] + ")");
            Runnable[] r = new Runnable[1];
            r[0] = () -> {
                if (!d.isShowing()) return;
                left[0]--;
                if (left[0] <= 0) {
                    p.setEnabled(true);
                    p.setText("Pause");
                } else {
                    p.setText("Pause (" + left[0] + ")");
                    handler.postDelayed(r[0], 1000);
                }
            };
            handler.postDelayed(r[0], 1000);
        });
        d.show();
    }

    private void refreshWeek() {
        long from = System.currentTimeMillis() - 7L * 24 * 3600_000L;
        List<JSONObject> events = GateLog.since(this, from);
        int back = 0, opened = 0, through = 0, timeupDone = 0, extended = 0, paused = 0;
        int nudges = 0, nudgesClosed = 0, focus = 0;
        int loops = 0, nightOverrides = 0, mornings = 0, skips = 0;
        Map<String, Integer> openReasons = new HashMap<>();
        Map<String, Integer> openTargets = new HashMap<>();
        int[] openHours = new int[24];
        for (JSONObject o : events) {
            String k = o.optString("k");
            switch (k) {
                case GateLog.BACK:
                    back++;
                    break;
                case GateLog.OPENED:
                    opened++;
                    bump(openReasons, o.optString("r", "No reason"));
                    bump(openTargets, o.optString("target"));
                    openHours[hourOf(o.optLong("t"))]++;
                    break;
                case GateLog.THROUGH:
                    through++;
                    break;
                case GateLog.TIMEUP_DONE:
                    timeupDone++;
                    break;
                case GateLog.EXTENDED:
                    extended++;
                    break;
                case GateLog.PAUSED:
                    paused++;
                    break;
                case GateLog.NUDGE:
                    nudges++;
                    break;
                case GateLog.NUDGE_CLOSED:
                    nudgesClosed++;
                    break;
                case GateLog.FOCUS:
                    focus += o.optInt("m");
                    break;
                case GateLog.LOOP:
                    loops++;
                    break;
                case GateLog.NIGHT_OVERRIDE:
                    nightOverrides++;
                    break;
                case GateLog.MORNING_DONE:
                    mornings++;
                    break;
                case GateLog.MORNING_SKIP:
                    skips++;
                    break;
                default:
                    break;
            }
        }
        if (events.isEmpty()) {
            weekText.setText("Nothing yet. This fills up as you use your phone.");
        } else {
            StringBuilder sb = new StringBuilder();
            sb.append("Turned back at the gate: ").append(back);
            sb.append("\nOpened anyway: ").append(opened);
            if (opened > 0) {
                sb.append("\n    most often for: ").append(top(openReasons));
                sb.append("\n    mostly: ").append(top(openTargets));
                sb.append("\n    usually around ").append(String.format(Locale.ROOT, "%02d:00", topHour(openHours)));
            }
            sb.append("\nClosed when time was up: ").append(timeupDone);
            sb.append("\nTook five more minutes: ").append(extended);
            if (paused > 0) sb.append("\nPaused: ").append(paused);
            sb.append("\nMorning rituals done: ").append(mornings);
            if (skips > 0) sb.append(" (plus ").append(skips).append(" skipped)");
            sb.append("\nBreaks and shut messages: ").append(loops);
            sb.append("\nPopups: ").append(nudges).append(", closed it ").append(nudgesClosed).append(" times");
            sb.append("\nStudy focus: ").append(focus).append(" minutes");
            sb.append("\nNight lock opened early: ").append(nightOverrides);
            weekText.setText(sb.toString());
        }

        List<String> lines = new ArrayList<>();
        SimpleDateFormat f = new SimpleDateFormat("EEE HH:mm", Locale.getDefault());
        for (int i = events.size() - 1; i >= 0 && lines.size() < 15; i--) {
            JSONObject o = events.get(i);
            String k = o.optString("k");
            if (GateLog.THROUGH.equals(k)) continue;
            String what;
            switch (k) {
                case GateLog.BACK: what = "Turned back"; break;
                case GateLog.OPENED: what = "Opened anyway"; break;
                case GateLog.TIMEUP_DONE: what = "Closed at time up"; break;
                case GateLog.EXTENDED: what = "Five more minutes"; break;
                case GateLog.PAUSED: what = "Paused"; break;
                case GateLog.LOOP: what = "Loop caught"; break;
                case GateLog.LOOP_NOTE: what = "Note"; break;
                case GateLog.NIGHT_OVERRIDE: what = "Night lock opened early"; break;
                case GateLog.MORNING_DONE: what = "Morning ritual done"; break;
                case GateLog.MORNING_SKIP: what = "Morning skipped"; break;
                case GateLog.EMERGENCY: what = "Emergency exit used"; break;
                case GateLog.ESCAPE: what = "Tried another exit"; break;
                case GateLog.FOCUS: what = "Study focus started"; break;
                case GateLog.NUDGE: what = "Popup"; break;
                case GateLog.NUDGE_CLOSED: what = "Closed it after a popup"; break;
                case GateLog.RECENTS: continue;
                default: what = k;
            }
            StringBuilder l = new StringBuilder();
            l.append(f.format(new Date(o.optLong("t")))).append("  ").append(what)
                    .append(" · ").append(o.optString("target"));
            String r = o.optString("r", "");
            if (r.length() > 60) r = r.substring(0, 57) + "...";
            if (!r.isEmpty()) l.append(" · ").append(r);
            lines.add(l.toString());
        }
        recentText.setText(lines.isEmpty() ? "Nothing yet." : String.join("\n", lines));
    }

    private static void bump(Map<String, Integer> m, String k) {
        m.merge(k == null || k.isEmpty() ? "?" : k, 1, Integer::sum);
    }

    private static String top(Map<String, Integer> m) {
        String best = "";
        int n = -1;
        for (Map.Entry<String, Integer> e : m.entrySet()) {
            if (e.getValue() > n) {
                n = e.getValue();
                best = e.getKey();
            }
        }
        return best + " (" + n + ")";
    }

    private static int hourOf(long t) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(t);
        return c.get(java.util.Calendar.HOUR_OF_DAY);
    }

    private static int topHour(int[] hours) {
        int best = 0;
        for (int i = 1; i < 24; i++) if (hours[i] > hours[best]) best = i;
        return best;
    }
}
