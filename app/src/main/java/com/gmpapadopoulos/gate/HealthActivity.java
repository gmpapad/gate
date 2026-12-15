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
        Button notif = Ui.secondary(this, "Notification access settings");
        notif.setOnClickListener(v -> safeStart(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        col.addView(notif);

        col.addView(Ui.header(this, "What Gate sees right now"));
        col.addView(Ui.text(this,
                "To test the WhatsApp gate: ask someone on your list to message you and leave the "
                        + "notification showing. Come back here and refresh. You should see their name and "
                        + "ON YOUR LIST, and \"it opens\". With nothing showing, you should see \"the gate "
                        + "screen\". Open WhatsApp from its icon in both cases to confirm.",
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

        setContentView(Ui.screen(this, col));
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
                ? "Yes. A chat with this name opens WhatsApp."
                : "No. This name isn't on your list, so it wouldn't open WhatsApp on its own."
                + (Config.get(this).people.isEmpty() ? " Your list is empty." : ""));
    }

    private String statusText(boolean detailed) {
        StringBuilder sb = new StringBuilder();
        sb.append(line(a11yState(), "Gate service (sees which app opens)"));
        sb.append(line(notifState(), "Notification access (sees who wrote)"));
        sb.append(line(GateService.canGray(this) ? "OK" : "OFF", "Grey screen permission"
                + (GateService.canGray(this) ? "" : " (needs the adb command once)")));
        sb.append(line(Gray.ours(this) ? "ON" : "off", "Grey screen switched on by Gate right now"));
        sb.append(line(OsDay.allowed(this) ? "OK" : "OFF", "Calendar access (Michalis OS on the home screen)"));
        boolean admin = false;
        try {
            admin = getSystemService(DevicePolicyManager.class)
                    .isAdminActive(new ComponentName(this, AdminReceiver.class));
        } catch (Throwable ignored) {
        }
        sb.append(line(admin ? "OK" : "OFF", "Uninstall protection"));
        String calm = Rules.calmPkg(this);
        sb.append(line(calm != null ? "OK" : "MISSING", calm != null
                ? "Calm found. Today so far: " + (Rules.calmMs(this) / 60_000) + " min"
                : "Calm not installed, so the morning ritual uses Gate's own timer"));
        long ago = GateService.lastFgAt == 0 ? -1 : (System.currentTimeMillis() - GateService.lastFgAt) / 1000;
        sb.append("\nLast app Gate saw: ").append(GateService.lastFgAt == 0 ? "none yet"
                : Ui.label(this, GateService.lastFgPkg) + ", " + ago + " seconds ago");
        sb.append("\nLast browser address: ")
                .append(GateService.lastAddress.isEmpty() ? "none yet"
                        : detailed ? GateService.lastAddress : Config.cleanSite(GateService.lastAddress));
        return sb.toString();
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
