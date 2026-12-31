package com.gmpapadopoulos.gate;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;

/**
 * Is everything Gate needs actually working, and what does it see right now? Android can switch a
 * permission off without telling you, so this screen says it out loud. The emergency exit is here
 * too, because this screen always opens.
 */
public class HealthActivity extends Activity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView status;
    private TextView seen;
    private TextView nameResult;
    private TextView diag;
    private EditText nameField;
    private LinearLayout setup;

    /** Internal time at which the exit's wait is over. Keeps counting when you leave this screen. */
    private static long exitReadyAt;
    private Button exitBtn;
    private Button exitGo;
    private EditText exitWord;
    private Button removeBtn;
    private Button keepBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout col = Ui.column(this);
        col.addView(Ui.text(this, "Health", 28, true, false));
        status = Ui.text(this, "", 15, false, false);
        col.addView(status);
        setup = new LinearLayout(this);
        setup.setOrientation(LinearLayout.VERTICAL);
        col.addView(setup);
        Button testGrey = Ui.secondary(this, "Test grey for 10 seconds");
        testGrey.setOnClickListener(v -> {
            if (!Modes.allowed(this)) {
                Toast.makeText(this, "Allow Do Not Disturb access first.", Toast.LENGTH_LONG).show();
                return;
            }
            Locks.start(this, Locks.GREY_TEST, 10_000);
            Modes.apply(this);
            new Handler(Looper.getMainLooper()).postDelayed(() -> Modes.apply(App.ctx), 10_300);
        });
        col.addView(testGrey);

        col.addView(Ui.header(this, "Emergency exit"));
        col.addView(Ui.text(this,
                "For something that can't wait. Everything but feeds opens for 30 minutes. The wait is 1 minute "
                        + "the first time in a day, then 5, then 10, and 10 during the morning's half hour. Calls, SMS, alarms and maps never "
                        + "need this.", 14, false, true));
        exitBtn = Ui.secondary(this, "");
        exitBtn.setOnClickListener(v -> {
            exitReadyAt = SystemClock.elapsedRealtime() + Rules.exitWait(this) * 1000L;
            exitTick.run();
        });
        col.addView(exitBtn);
        exitWord = Ui.field(this, "Type: emergency", false, false);
        exitWord.setSingleLine(true);
        exitWord.addTextChangedListener(new MorningActivity.After(s -> refreshExit()));
        col.addView(exitWord);
        exitGo = Ui.primary(this, "Open everything but feeds for 30 minutes");
        exitGo.setOnClickListener(v -> {
            exitReadyAt = 0;
            exitWord.setText("");
            Rules.startEmergency(this);
            Toast.makeText(this, "Open for 30 minutes", Toast.LENGTH_LONG).show();
            refreshAll();
        });
        col.addView(exitGo);

        col.addView(Ui.header(this, "Remove Gate"));
        col.addView(Ui.text(this, "Asking takes 24 hours. After that you have 30 minutes to remove Gate, or to switch "
                + "it off in Android's Settings. Closing this screen doesn't stop the wait.", 14, false, true));
        removeBtn = Ui.secondary(this, "");
        removeBtn.setOnClickListener(v -> {
            if (Keeper.removalOpen(this)) Keeper.remove(this);
            else Keeper.askRemoval(this);
            refreshAll();
        });
        col.addView(removeBtn);
        keepBtn = Ui.secondary(this, "I changed my mind, keep Gate");
        keepBtn.setOnClickListener(v -> {
            Locks.clear(this, Locks.REMOVAL);
            refreshAll();
        });
        col.addView(keepBtn);

        col.addView(Ui.header(this, "What Gate sees in your messages"));
        seen = Ui.text(this, "", 13, false, false);
        seen.setTypeface(Typeface.MONOSPACE);
        col.addView(seen, Ui.lp(this, 6));
        col.addView(Ui.text(this, "Is this name one of your people? Type it as your chat list shows it.",
                14, false, true));
        nameField = Ui.field(this, "Maria", false, false);
        nameField.setSingleLine(true);
        nameField.addTextChangedListener(new MorningActivity.After(s -> refreshName()));
        col.addView(nameField);
        nameResult = Ui.text(this, "", 15, false, false);
        col.addView(nameResult);

        col.addView(Ui.header(this, "What happened"));
        diag = Ui.text(this, "", 12, false, true);
        diag.setTypeface(Typeface.MONOSPACE);
        col.addView(diag);
        Button copy = Ui.secondary(this, "Copy a report (names and addresses hidden)");
        copy.setOnClickListener(v -> copyReport(false));
        col.addView(copy);
        Button copyAll = Ui.secondary(this, "Copy a detailed report (includes names)");
        copyAll.setOnClickListener(v -> copyReport(true));
        col.addView(copyAll);
        setContentView(Ui.screen(this, col));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshAll();
        exitTick.run();
    }

    @Override
    protected void onPause() {
        handler.removeCallbacksAndMessages(null);
        super.onPause();
    }

    // ---- Emergency exit

    private final Runnable exitTick = new Runnable() {
        @Override
        public void run() {
            handler.removeCallbacks(this);
            refreshExit();
            if (exitReadyAt > SystemClock.elapsedRealtime()) handler.postDelayed(this, 500);
        }
    };

    private void refreshExit() {
        long left = Locks.left(this, Locks.EMERGENCY);
        long wait = exitReadyAt - SystemClock.elapsedRealtime();
        if (exitReadyAt > 0 && wait < -5 * 60_000L) exitReadyAt = 0; // ready for five minutes, not for later
        boolean ready = exitReadyAt > 0 && wait <= 0;
        exitWord.setVisibility(ready ? View.VISIBLE : View.GONE);
        exitGo.setVisibility(ready ? View.VISIBLE : View.GONE);
        exitGo.setEnabled(ready && exitWord.getText().toString().trim().equalsIgnoreCase("emergency"));
        exitBtn.setEnabled(left == 0 && exitReadyAt == 0);
        if (left > 0) {
            exitBtn.setText("Open for " + Rules.minutes(left) + " more minutes");
        } else if (exitReadyAt == 0) {
            exitBtn.setText("Start the emergency exit");
        } else if (ready) {
            exitBtn.setText("Now type the word below");
        } else {
            long s = (wait + 999) / 1000;
            exitBtn.setText(String.format(Locale.ROOT, "Wait %d:%02d. You can leave this screen.", s / 60, s % 60));
        }
    }

    private void refreshRemoval() {
        long in = Rules.minutes(Keeper.removalOpensIn(this));
        boolean open = Keeper.removalOpen(this);
        removeBtn.setEnabled(open || in == 0);
        removeBtn.setText(open ? "Remove Gate now" : in == 0 ? "Ask to remove Gate"
                : "Possible in " + (in >= 60 ? in / 60 + " h " : "") + in % 60 + " min, for 30 minutes");
        keepBtn.setVisibility(open || in > 0 ? View.VISIBLE : View.GONE);
    }

    // ---- What works

    private void refreshAll() {
        status.setText(statusText(true));
        setup.removeAllViews();
        for (Setup.Item i : Setup.missing(this)) {
            Button b = Ui.primary(this, i.button);
            b.setOnClickListener(v -> Ui.start(this, i.fix));
            setup.addView(b, Ui.lp(this, 6));
        }
        seen.setText(NotifWatcher.describe(this, false));
        refreshName();
        refreshExit();
        refreshRemoval();
        List<String> lines = Diag.tail(this, 30);
        diag.setText(lines.isEmpty() ? "Nothing yet." : String.join("\n", lines));
    }

    private void refreshName() {
        String n = nameField.getText().toString().trim();
        nameResult.setText(n.isEmpty() ? "" : Config.get(this).isPerson(n)
                ? "Yes. A message from this name always opens the chat."
                : Config.get(this).people.isEmpty() ? "No, your list is still empty."
                : "No, this name isn't on your list.");
    }

    private String overall() {
        List<Setup.Item> missing = Setup.missing(this);
        if (!missing.isEmpty()) return missing.get(0).what;
        for (String l : Diag.tail(this, 40)) {
            if (l.contains("FAILED") || l.contains("didn't come up") || l.contains("didn't follow")) {
                return "Working, but something failed recently. The log below says what.";
            }
        }
        return "Everything works.";
    }

    private String statusText(boolean detailed) {
        StringBuilder sb = new StringBuilder(overall()).append("\n\n");
        line(sb, "Sees apps and sites", GateService.instance != null ? "yes" : Setup.service(this) ? "STALLED" : "NO");
        line(sb, "Sees who writes and calls", NotifWatcher.instance != null ? "yes" : Setup.notifications(this) ? "STALLED" : "NO");
        line(sb, "Grey and quiet allowed", Modes.allowed(this) ? "yes" : "NO");
        line(sb, "Grey now", state(Modes.GREY.on(this), Rules.greyWanted(this)));
        line(sb, "Quiet now", state(Modes.QUIET.on(this), Rules.quietWanted(this)));
        line(sb, "Google Keep", KeepLink.state(this));
        line(sb, "Calendar for Michalis OS", OsDay.allowed(this) ? "yes" : "no");
        line(sb, "Uninstall protection", Setup.admin(this) ? "on" : "OFF");
        line(sb, "Gate's pages in Settings", Keeper.removalOpen(this) ? "open, as you asked"
                : Keeper.protecting(this) ? "closed" : "open until everything is set up");
        line(sb, "Calls", Modes.allCallsRing(this) ? "all ring"
                : "only some ring, because another mode on your phone, like Bedtime, is stricter");
        if (Keeper.onShortcut(this)) line(sb, "Accessibility shortcut", "ON FOR GATE, one tap switches it off");
        line(sb, "Switches itself back on", Keeper.able(this) ? "yes" : "no, needs the one-time computer step");
        sb.append('\n');
        String shut = Rules.feedShut(this);
        line(sb, "Feeds", shut != null ? shut : Rules.minutes(Rules.feedLeft(this)) + " min left today");
        for (String[] l : new String[][]{{Locks.BREAK, "Break"}, {Locks.FOCUS, "Focus"}, {Locks.EMERGENCY, "Emergency exit"},
                {Locks.TRAVEL, "Travel"}}) {
            long left = Locks.left(this, l[0]);
            if (left > 0) line(sb, l[1], Rules.minutes(left) + " min left");
        }
        String a = GateService.lastAddress;
        line(sb, "Last page in the browser", a.isEmpty() ? "none yet" : detailed ? a : "hidden");
        sb.append("Gate ").append(version()).append(" on Android ").append(Build.VERSION.RELEASE);
        return sb.toString().trim();
    }

    private static String state(boolean on, boolean wanted) {
        return on == wanted ? on ? "on" : "off" : wanted ? "OFF, but should be on" : "ON, but should be off";
    }

    private static void line(StringBuilder sb, String what, String state) {
        sb.append(what).append(": ").append(state).append('\n');
    }

    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "?";
        }
    }

    private void copyReport(boolean detailed) {
        try {
            String text = statusText(detailed) + "\n\n" + NotifWatcher.describe(this, !detailed)
                    + "\n\n" + String.join("\n", Diag.tail(this, 40));
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Gate report", text));
            Toast.makeText(this, detailed ? "Copied, with names" : "Copied, names hidden", Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Diag.e(this, "copy the report", t);
        }
    }
}
