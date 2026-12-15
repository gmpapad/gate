package com.gmpapadopoulos.gate;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.time.LocalDate;
import java.time.LocalDateTime;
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
        for (int i = 1; i <= 3; i++) {
            String key = "p" + i;
            EditText e = Ui.field(this, i == 1 ? "The one thing" : "Then", false, false);
            e.setSingleLine(true);
            e.setText(st.getString(key, ""));
            e.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void afterTextChanged(Editable s) {
                    st.edit().putString(key, s.toString()).apply();
                }
            });
            col.addView(e);
        }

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
            addCapture(t);
            capture.setText("");
            refreshInbox();
        });
        inbox = Ui.secondary(this, "");
        inbox.setOnClickListener(v -> showInbox());
        capRow.addView(saveCap, new LinearLayout.LayoutParams(0, -2, 1f));
        capRow.addView(inbox, new LinearLayout.LayoutParams(0, -2, 1f));
        col.addView(capRow);

        // People
        col.addView(Ui.header(this, "People"));
        vipRow = new LinearLayout(this);
        vipRow.setOrientation(LinearLayout.VERTICAL);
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
        else if (Rules.cooldownActive(this)) s = "Short break after a loop.";
        else if (Config.get(this).grayOn && Rules.grayWindow()) s = "Wind-down. Grey until 07:00.";
        else s = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH));
        status.setText(s);
    }

    private void refreshVips() {
        vipRow.removeAllViews();
        List<String[]> vips = Config.get(this).vips;
        if (vips.isEmpty()) {
            vipRow.addView(Ui.text(this,
                    "Add up to five people in Gate settings. Their chats open straight away, with no gate.",
                    14, false, true));
            return;
        }
        for (int i = 0; i < vips.size() && i < 5; i++) {
            String[] v = vips.get(i);
            Button b = Ui.secondary(this, v[0]);
            b.setOnClickListener(x -> openChat(v[1]));
            vipRow.addView(b);
        }
    }

    private void openChat(String digits) {
        GateService.passOnce.put("com.whatsapp", System.currentTimeMillis() + 8000);
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + digits))
                .setPackage("com.whatsapp").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (Throwable t) {
            try {
                startActivity(i.setPackage(null));
            } catch (Throwable ignored) {
            }
        }
    }

    private void loadApps() {
        PackageManager pm = getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : pm.queryIntentActivities(launcher, 0)) {
            String p = ri.activityInfo.packageName;
            if (!seen.add(p)) continue;
            String label = ri.loadLabel(pm).toString();
            apps.add(new String[]{p, label, Config.norm(label)});
        }
        apps.sort((a, b) -> a[1].compareToIgnoreCase(b[1]));
    }

    private void refreshResults() {
        results.removeAllViews();
        String q = Config.norm(search.getText());
        if (q.length() < 2) return;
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

    // Capture inbox, kept in a file on the phone.

    private File capFile() {
        return new File(getFilesDir(), "captures.txt");
    }

    private void addCapture(String t) {
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
        try (FileWriter w = new FileWriter(capFile(), true)) {
            w.write(stamp + "  " + t.replace('\n', ' ') + "\n");
        } catch (Exception ignored) {
        }
    }

    private List<String> captures() {
        List<String> out = new ArrayList<>();
        if (!capFile().exists()) return out;
        try (BufferedReader r = new BufferedReader(new FileReader(capFile()))) {
            String line;
            while ((line = r.readLine()) != null) if (!line.trim().isEmpty()) out.add(line);
        } catch (Exception ignored) {
        }
        return out;
    }

    private void refreshInbox() {
        inbox.setText("Inbox (" + captures().size() + ")");
    }

    private void showInbox() {
        List<String> c = captures();
        String body = c.isEmpty() ? "Nothing captured yet." : String.join("\n", c);
        new AlertDialog.Builder(this)
                .setTitle("Inbox")
                .setMessage(body)
                .setPositiveButton("Send all", (d, w) -> {
                    Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, "Gate inbox")
                            .putExtra(Intent.EXTRA_TEXT, body);
                    try {
                        startActivity(Intent.createChooser(send, "Send inbox to"));
                    } catch (Throwable ignored) {
                    }
                })
                .setNeutralButton("Clear", (d, w) -> new AlertDialog.Builder(this)
                        .setMessage("Clear the inbox? Send it somewhere first if you need it.")
                        .setPositiveButton("Clear", (d2, w2) -> {
                            //noinspection ResultOfMethodCallIgnored
                            capFile().delete();
                            refreshInbox();
                        })
                        .setNegativeButton("Keep", null)
                        .show())
                .setNegativeButton("Close", null)
                .show();
    }

    @SuppressWarnings("unused")
    private static void hide(View v) {
        v.setVisibility(View.GONE);
    }
}
