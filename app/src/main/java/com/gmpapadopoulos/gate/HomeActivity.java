package com.gmpapadopoulos.gate;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The home screen: today's priorities, a capture box, your people, and apps you open by typing.
 * No icons, no feeds, no screen-time numbers.
 */
public class HomeActivity extends Activity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<String[]> apps = new ArrayList<>(); // {package, label, normalized label}

    private TextView clock;
    private TextView status;
    private Button inbox;
    private LinearLayout vipRow;
    private LinearLayout todayBox;
    private LinearLayout results;
    private EditText search;

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            refreshClock();
            handler.postDelayed(this, 20_000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SharedPreferences st = Rules.st(this);
        LinearLayout col = Ui.column(this);

        clock = Ui.text(this, "", 52, false, false);
        col.addView(clock);
        status = Ui.text(this, "", 14, false, true);
        status.setOnClickListener(v -> {
            String rule = Rules.blockFor(this, "home.check");
            if (Rules.MORNING.equals(rule)) startActivity(new Intent(this, MorningActivity.class));
        });
        col.addView(status);

        // Today
        col.addView(Ui.header(this, "Today"));
        todayBox = new LinearLayout(this);
        todayBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(todayBox);

        // Capture
        col.addView(Ui.header(this, "Capture"));
        col.addView(Ui.text(this, "Had a thought? Put it here instead of opening an app.", 14, false, true));
        EditText capture = Ui.field(this, "A thought, a task, an idea", false, false);
        col.addView(capture);
        LinearLayout capRow = new LinearLayout(this);
        capRow.setOrientation(LinearLayout.HORIZONTAL);
        Button saveCap = Ui.secondary(this, "Save");
        saveCap.setOnClickListener(v -> {
            String t = capture.getText().toString().trim();
            if (t.isEmpty()) return;
            if (!Notes.add(this, "Capture", t)) {
                android.widget.Toast.makeText(this, "Couldn't save. Try again.", android.widget.Toast.LENGTH_LONG).show();
                return;
            }
            capture.setText("");
            if (KeepLink.auto(this)) KeepLink.sendNew(this);
            refreshInbox();
        });
        inbox = Ui.secondary(this, "");
        inbox.setOnClickListener(v -> showInbox());
        capRow.addView(saveCap, new LinearLayout.LayoutParams(0, -2, 1f));
        capRow.addView(inbox, new LinearLayout.LayoutParams(0, -2, 1f));
        col.addView(capRow);

        // Basics
        col.addView(Ui.header(this, "Basics"));
        vipRow = new LinearLayout(this);
        vipRow.setOrientation(LinearLayout.HORIZONTAL);
        col.addView(vipRow);

        // Apps
        col.addView(Ui.header(this, "Open an app"));
        search = Ui.field(this, "Type its name", false, false);
        search.setSingleLine(true);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { refreshResults(); }
        });
        col.addView(search);
        results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        col.addView(results);

        Button settings = Ui.secondary(this, "Gate settings");
        settings.setOnClickListener(v -> startActivity(new Intent(this, MainActivity.class)));
        col.addView(settings, Ui.lp(this, 32));

        setContentView(Ui.screen(this, col));
        loadApps();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshToday();
        refreshVips();
        refreshInbox();
        handler.post(clockTick);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(clockTick);
        super.onPause();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        // This is home. There's nowhere further back to go.
    }

    private void refreshClock() {
        clock.setText(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")));
        String s;
        if (Rules.nightActive(this)) s = "Night lock until 07:00.";
        else if (Rules.morningActive(this)) s = "Morning ritual waiting. Tap here to start.";
        else if (Rules.cooldownActive(this)) s = "Short break, " + Rules.minutes(Rules.cooldownLeft(this)) + " min left.";
        else if (Config.get(this).grayOn && Rules.grayWindow()) s = "Wind-down. Grey until 08:30.";
        else s = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH));
        status.setText(s);
    }

    /** Today from Michalis OS if the calendar has it, otherwise three lines you type yourself. */
    private void refreshToday() {
        todayBox.removeAllViews();
        OsDay os = OsDay.today(this);
        if (os != null) {
            todayBox.addView(Ui.text(this, os.outcome, 21, true, false));
            for (String t : os.tasks) todayBox.addView(Ui.text(this, "\u2022  " + t, 16, false, false));
            if (!os.first.isEmpty()) {
                todayBox.addView(Ui.text(this, "First step: " + os.first, 15, false, true), Ui.lp(this, 4));
            }
        } else {
            SharedPreferences st = Rules.st(this);
            for (int i = 1; i <= 3; i++) {
                String key = "p" + i;
                EditText e = Ui.field(this, i == 1 ? "The one thing" : "Then", false, false);
                e.setSingleLine(true);
                e.setText(st.getString(key, ""));
                e.addTextChangedListener(new TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                    @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
                    @Override public void afterTextChanged(Editable s) {
                        st.edit().putString(key, s.toString()).putString("pDay", Rules.today()).apply();
                    }
                });
                todayBox.addView(e);
            }
            if (!OsDay.allowed(this)) {
                todayBox.addView(Ui.text(this,
                        "To see your Michalis OS day here, allow calendar access in Gate settings.",
                        13, false, true));
            }
        }
        long foc = Rules.focusLeft(this);
        if (foc > 0) {
            todayBox.addView(Ui.text(this, "Study focus: " + ((foc + 59_999) / 60_000)
                    + " min left. Feeds shut, messages only when someone writes or calls.", 15, true, false),
                    Ui.lp(this, 8));
        } else {
            Button focus = Ui.primary(this, "Start study focus");
            focus.setOnClickListener(v -> new android.app.AlertDialog.Builder(this)
                    .setTitle("How long can you hold it?")
                    .setMessage("Instagram, YouTube and your other gated apps and sites shut. WhatsApp and "
                            + "Messenger open only if someone on your list writes, or anyone calls. Do Not Disturb lets starred "
                            + "contacts, priority chats and repeat callers through. It can't be ended early, "
                            + "except with the emergency exit.")
                    .setPositiveButton("50 min", (d, w) -> focus(50))
                    .setNeutralButton("25 min", (d, w) -> focus(25))
                    .setNegativeButton("Not now", null).show());
            todayBox.addView(focus, Ui.lp(this, 8));
        }
        if (!Config.osUrl(this).isEmpty()) {
            Button openOs = Ui.secondary(this, "Open Michalis OS");
            openOs.setOnClickListener(v -> Chats.openOs(this));
            todayBox.addView(openOs, Ui.lp(this, 6));
        }
    }

    private void focus(int minutes) {
        Rules.startFocus(this, minutes);
        Quiet.apply(this, true);
        refreshToday();
    }

    private void refreshVips() {
        // Chat shortcuts are gone: they skipped the gate. This row holds the basics instead.
        vipRow.removeAllViews();
        for (String[] q : Config.QUICK) {
            String pkg = null;
            for (int i = 1; i < q.length && pkg == null; i++) if (Ui.installed(this, q[i])) pkg = q[i];
            if (pkg == null) continue;
            final String target = pkg;
            Button b = Ui.secondary(this, q[0]);
            b.setOnClickListener(v -> {
                Intent li = getPackageManager().getLaunchIntentForPackage(target);
                if (li != null) {
                    try {
                        startActivity(li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (Throwable ignored) {
                    }
                }
            });
            vipRow.addView(b, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
    }

    private volatile boolean appsLoading;

    /** Reads the app list in the background, so the home screen never freezes on it. */
    private void loadApps() {
        if (appsLoading) return;
        appsLoading = true;
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            java.util.List<String[]> found = new java.util.ArrayList<>();
            try {
                PackageManager pm = app.getPackageManager();
                Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                Set<String> seen = new HashSet<>();
                for (ResolveInfo ri : pm.queryIntentActivities(launcher, 0)) {
                    String p = ri.activityInfo.packageName;
                    if (!seen.add(p)) continue;
                    String label = ri.loadLabel(pm).toString();
                    found.add(new String[]{p, label, Config.norm(label)});
                }
                found.sort((a, b) -> a[1].compareToIgnoreCase(b[1]));
            } catch (Throwable t) {
                Diag.e(app, "list apps for search", t);
            }
            runOnUiThread(() -> {
                appsLoading = false;
                if (isFinishing() || isDestroyed()) return;
                apps.clear();
                apps.addAll(found);
                refreshResults();
            });
        }, "gate-apps").start();
    }

    private void refreshResults() {
        results.removeAllViews();
        String q = Config.norm(search.getText());
        if (q.length() < 2) return;
        if (apps.isEmpty()) {
            results.addView(Ui.text(this, appsLoading ? "Loading apps…" : "Couldn't read the app list.", 14, false, true));
            if (!appsLoading) loadApps();
            return;
        }
        int shown = 0;
        for (String[] a : apps) {
            if (!a[2].contains(q)) continue;
            Button b = Ui.secondary(this, a[1]);
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setOnClickListener(v -> {
                Intent li = getPackageManager().getLaunchIntentForPackage(a[0]);
                if (li == null) return;
                search.setText("");
                try {
                    startActivity(li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Throwable ignored) {
                }
            });
            results.addView(b);
            if (++shown >= 8) break;
        }
        if (shown == 0) results.addView(Ui.text(this, "No app by that name.", 14, false, true));
    }

    // Capture inbox: notes go to the shared notes log, with a timestamp.

    private void refreshInbox() {
        int n = Notes.unsent(this).size();
        inbox.setText(n == 0 ? "Notes" : "Notes (" + n + " to send)");
    }

    private void showInbox() {
        Notes.showDialog(this, this::refreshInbox);
    }
}
