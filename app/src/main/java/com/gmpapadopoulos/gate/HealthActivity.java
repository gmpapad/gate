package com.gmpapadopoulos.gate;

import android.app.Activity;
import android.app.NotificationManager;
import android.app.admin.DevicePolicyManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Is everything Gate needs actually working, and what does it see right now? Gate relies on a few
 * permissions that Android can switch off without telling you, so this screen says it out loud.
 */
public class HealthActivity extends Activity {

    private TextView status;
    private TextView seen;
    private TextView nameResult;
    private TextView diag;
    private EditText nameField;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout col = Ui.column(this);
        col.addView(Ui.text(this, "Health and test", 28, true, false));
        col.addView(Ui.text(this,
                "Shows what is working, what Gate sees in your messaging apps right now, and what it "
                        + "would do if you opened them.", 15, false, true));

        col.addView(Ui.header(this, "Is it working?"));
        status = Ui.text(this, "", 15, false, false);
        col.addView(status);
        Button a11y = Ui.secondary(this, "Accessibility settings");
        a11y.setOnClickListener(v -> safeStart(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        col.addView(a11y);
        Button dnd = Ui.secondary(this, "Allow Do Not Disturb access");
        dnd.setOnClickListener(v -> safeStart(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)));
        col.addView(dnd);
        Button testGrey = Ui.secondary(this, "Test grey for 10 seconds");
        testGrey.setOnClickListener(v -> {
            if (!Gray.possible(this)) {
                Toast.makeText(this, "Allow Do Not Disturb access first, with the button above.", Toast.LENGTH_LONG).show();
                return;
            }
            Gray.apply(this, true);
            refreshAll();
            exitHandler.postDelayed(() -> {
                if (!Rules.grayWanted(this)) Gray.apply(this, false);
                refreshAll();
            }, 10_000);
        });
        col.addView(testGrey);
        Button notif = Ui.secondary(this, "Notification access settings");
        notif.setOnClickListener(v -> safeStart(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        col.addView(notif);

        col.addView(Ui.header(this, "What Gate sees right now"));
        col.addView(Ui.text(this,
                "Used only during study focus: who has written, and whether that would open the app.",
                14, false, true));
        seen = Ui.text(this, "", 15, false, false);
        seen.setTypeface(Typeface.MONOSPACE);
        seen.setTextSize(13);
        col.addView(seen, Ui.lp(this, 6));
        Button refresh = Ui.primary(this, "Refresh");
        refresh.setOnClickListener(v -> refreshAll());
        col.addView(refresh, Ui.lp(this, 6));

        col.addView(Ui.header(this, "Would this name count as one of your people?"));
        col.addView(Ui.text(this,
                "Type a name exactly as it shows in your WhatsApp chat list or notification.",
                14, false, true));
        nameField = Ui.field(this, "Maria", false, false);
        nameField.setSingleLine(true);
        nameField.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) { refreshName(); }
        });
        col.addView(nameField);
        nameResult = Ui.text(this, "", 15, false, false);
        col.addView(nameResult);

        col.addView(Ui.header(this, "Problems Gate noticed"));
        diag = Ui.text(this, "", 12, false, true);
        diag.setTypeface(Typeface.MONOSPACE);
        col.addView(diag);
        Button copy = Ui.secondary(this, "Copy report (names and addresses hidden)");
        copy.setOnClickListener(v -> copyReport(false));
        col.addView(copy);
        Button copyAll = Ui.secondary(this, "Copy detailed report (includes names)");
        copyAll.setOnClickListener(v -> copyReport(true));
        col.addView(copyAll);

        col.addView(Ui.header(this, "Stuck in grey?"));
        col.addView(Ui.text(this,
                "If Gate's service has stopped, the screen can stay grey. This puts your own colour "
                        + "settings back. While Gate is running, grey is on purpose until 08:30.",
                14, false, true));
        Button restore = Ui.secondary(this, "Restore my screen colours");
        restore.setOnClickListener(v -> {
            if (GateService.instance != null) {
                Toast.makeText(this, "Gate is running, so it manages the grey screen itself.",
                        Toast.LENGTH_LONG).show();
            } else {
                Gray.apply(this, false);
                Toast.makeText(this, "Colours restored", Toast.LENGTH_SHORT).show();
                refreshAll();
            }
        });
        col.addView(restore);

        col.addView(Ui.header(this, "Emergency exit"));
        col.addView(Ui.text(this,
                "For something that really can't wait, like a call you need or a setup that broke. "
                        + "It waits 60 seconds, asks you to type a word, then switches Gate's rules off for "
                        + "30 minutes. It is written in the log. Nothing else happens, no lecture.",
                14, false, true));
        exitBtn = Ui.secondary(this, "Start the emergency exit");
        exitBtn.setOnClickListener(v -> startExit());
        col.addView(exitBtn);
        exitWord = Ui.field(this, "Type: emergency", false, false);
        exitWord.setSingleLine(true);
        exitWord.setVisibility(android.view.View.GONE);
        exitWord.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) { refreshExit(); }
        });
        col.addView(exitWord);
        exitGo = Ui.primary(this, "Switch Gate off for 30 minutes");
        exitGo.setVisibility(android.view.View.GONE);
        exitGo.setEnabled(false);
        exitGo.setOnClickListener(v -> {
            Rules.startEmergency(this);
            Gray.apply(this, false);
            Toast.makeText(this, "Gate is off for 30 minutes", Toast.LENGTH_LONG).show();
            exitSecs = -1;
            exitWord.setText("");
            exitWord.setVisibility(android.view.View.GONE);
            exitGo.setVisibility(android.view.View.GONE);
            exitBtn.setEnabled(true);
            exitBtn.setText("Start the emergency exit");
            refreshAll();
        });
        col.addView(exitGo);

        setContentView(Ui.screen(this, col));
    }

    private Button exitBtn;
    private Button exitGo;
    private EditText exitWord;
    private int exitSecs = -1;
    private final android.os.Handler exitHandler = new android.os.Handler(android.os.Looper.getMainLooper());

    private void startExit() {
        if (exitSecs >= 0) return;
        exitSecs = 60;
        exitBtn.setEnabled(false);
        exitHandler.post(new Runnable() {
            @Override
            public void run() {
                if (exitSecs < 0) return;
                if (exitSecs > 0) {
                    exitBtn.setText("Wait " + exitSecs + " seconds");
                    exitSecs--;
                    exitHandler.postDelayed(this, 1000);
                } else {
                    exitBtn.setText("Now type the word below");
                    exitWord.setVisibility(android.view.View.VISIBLE);
                    exitGo.setVisibility(android.view.View.VISIBLE);
                    exitSecs = 0;
                    refreshExit();
                }
            }
        });
    }

    private void refreshExit() {
        if (exitGo == null) return;
        exitGo.setEnabled(exitSecs == 0
                && exitWord.getText().toString().trim().equalsIgnoreCase("emergency"));
    }

    @Override
    protected void onDestroy() {
        exitHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshAll();
    }

    private void copyReport(boolean detailed) {
        try {
            String text = statusText(detailed) + "\n\n" + NotifWatcher.describe(this, !detailed)
                    + "\n\n" + String.join("\n", Diag.tail(this, 25));
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Gate report", text));
            Toast.makeText(this, detailed ? "Copied, with names" : "Copied, names hidden",
                    Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Diag.e(this, "copy report", t);
        }
    }

    private void refreshAll() {
        status.setText(statusText(true));
        seen.setText(NotifWatcher.describe(this));
        refreshName();
        List<String> lines = Diag.tail(this, 25);
        diag.setText(lines.isEmpty() ? "Nothing yet." : String.join("\n", lines));
    }

    private void refreshName() {
        String n = nameField.getText().toString().trim();
        if (n.isEmpty()) {
            nameResult.setText("");
            return;
        }
        boolean yes = Config.get(this).isPerson(n);
        nameResult.setText(yes
                ? "Yes. During study focus, a message from this name opens WhatsApp."
                : "No. This name isn't on your list, so WhatsApp stays shut during study focus."
                + (Config.get(this).people.isEmpty() ? " Your list is empty." : ""));
    }

    /** One line that says whether Gate is working, and if not, what kind of problem it is. */
    private String overall() {
        String a = a11yState();
        if ("OFF".equals(a)) return "PERMISSION MISSING: the Gate service is switched off in Accessibility.";
        if ("STALLED".equals(a)) return "NOT RUNNING: the Gate service is switched on but Android isn't running it. Switch it off and on.";
        java.util.List<String> recent = Diag.tail(this, 40);
        for (String l : recent) {
            if (l.contains("Fail-safe") || l.contains("did not appear") || l.contains("FAILED") || l.contains("Exception")) {
                return "DEGRADED: something failed recently. See the log below.";
            }
        }
        if (Config.get(this).grayOn && !Gray.possible(this)) {
            return "DEGRADED: blocking works, but grey can't. Allow Do Not Disturb access below.";
        }
        return "WORKING normally.";
    }

    private String statusText(boolean detailed) {
        StringBuilder sb = new StringBuilder();
        sb.append(overall()).append("\n\n");
        sb.append(line(a11yState(), "Gate service (sees which app opens)"));
        sb.append(line(notifState(), "Notification access (sees who wrote)"));
        sb.append(line(GrayMode.state(this), "Grey through Android's Modes (no computer needed)"));
        sb.append(line(Gray.canWrite(this) ? "OK" : "OFF", "Grey through the adb permission (optional extra, "
                + "also lets Gate switch itself back on)"));
        sb.append(line(Gray.ours(this) ? "ON" : "off", "Grey screen switched on by Gate right now"));
        sb.append(line(Rules.grayWanted(this) ? "YES" : "no", "Grey should be on now (23:00 to 08:30)"));
        sb.append("     Grey setting now: filter=" + Settings.Secure.getInt(getContentResolver(),
                "accessibility_display_daltonizer_enabled", -1) + ", mode=" + Settings.Secure.getInt(
                getContentResolver(), "accessibility_display_daltonizer", -1)
                + " (grey is filter=1, mode=0). Grey switch in settings: "
                + (Config.get(this).grayOn ? "on" : "OFF") + "\n");
        sb.append(line(Quiet.allowed(this) ? "OK" : "OFF", "Do Not Disturb access (night and focus quiet)"));
        sb.append(line(Rules.emergencyActive(this) ? "ON" : "off", "Emergency exit (Gate's rules paused)"));
        sb.append(line(Gray.canWrite(this) ? "OK" : "OFF",
                "Self-repair: best effort. It works only with the adb permission, in the protected hours, "
                        + "and while Android lets Gate's wake-up alarm run. A force stop cancels it."));
        sb.append(line(OsDay.allowed(this) ? "OK" : "OFF", "Calendar access (Michalis OS on the home screen)"));
        boolean admin = false;
        try {
            admin = getSystemService(DevicePolicyManager.class)
                    .isAdminActive(new ComponentName(this, AdminReceiver.class));
        } catch (Throwable ignored) {
        }
        sb.append(line(admin ? "OK" : "OFF", "Uninstall protection"));
        sb.append(line(KeepLink.installed(this) ? "OK" : "MISSING", "Google Keep"));
        sb.append(line("v" + versionName(), "Gate version, Android " + android.os.Build.VERSION.RELEASE));
        long cd = Rules.cooldownLeft(this);
        sb.append(line(cd > 0 ? "ON" : "off", "Break after rapid use" + (cd > 0 ? ", " + (cd / 1000) + " s left" : "")));
        long ago = GateService.lastFgAt == 0 ? -1 : (System.currentTimeMillis() - GateService.lastFgAt) / 1000;
        sb.append("\nLast app Gate saw: ").append(GateService.lastFgAt == 0 ? "none yet"
                : Ui.label(this, GateService.lastFgPkg) + ", " + ago + " seconds ago");
        sb.append("\nLast browser address: ")
                .append(GateService.lastAddress.isEmpty() ? "none yet"
                        : detailed ? GateService.lastAddress : Config.cleanSite(GateService.lastAddress));
        return sb.toString();
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "?";
        }
    }

    private static String line(String state, String text) {
        return state + "   " + text + "\n";
    }

    private String a11yState() {
        if (GateService.instance != null) return "OK";
        String enabled = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        boolean on = enabled != null && enabled.contains(getPackageName());
        return on ? "STALLED" : "OFF";
    }

    private String notifState() {
        if (NotifWatcher.instance != null) return "OK";
        try {
            boolean granted = getSystemService(NotificationManager.class)
                    .isNotificationListenerAccessGranted(new ComponentName(this, NotifWatcher.class));
            return granted ? "STALLED" : "OFF";
        } catch (Throwable t) {
            return "UNKNOWN";
        }
    }

    private void safeStart(Intent i) {
        try {
            startActivity(i);
        } catch (Throwable t) {
            Diag.e(this, "open settings", t);
        }
    }
}
