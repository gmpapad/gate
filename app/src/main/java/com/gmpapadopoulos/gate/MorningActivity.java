package com.gmpapadopoulos.gate;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Before the phone opens up: write 120 words and save them, then sit for seven minutes. */
public class MorningActivity extends Activity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences st;
    private String day;
    private EditText journal;
    private TextView journalCount;
    private TextView saveState;
    private TextView timer;
    private Button save;
    private Button startBtn;
    private Button openBtn;

    /** Internal time at which the current stretch of sitting began, 0 when not sitting. */
    private long since;
    private long lastMinute = -1;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refreshTimer();
            if (since > 0) handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        st = Rules.st(this);
        build();
    }

    private void build() {
        day = Clock.today();
        since = 0;
        Notes.rescueDrafts(this);
        LinearLayout col = Ui.column(this);
        col.addView(Ui.text(this, Clock.day().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)),
                15, false, true));
        col.addView(Ui.text(this, "Good morning.", 28, true, false));
        col.addView(Ui.text(this, "Write a little, sit a little, then the phone opens. Calls, SMS, alarms, "
                + "calendar, maps and camera already work.", 15, false, true));

        if (OsDay.today(this) == null) {
            col.addView(Ui.header(this, "Today's one thing"));
            EditText thing = Ui.field(this, "What would make today count?", false, false);
            thing.setSingleLine(true);
            thing.setText(day.equals(st.getString("pDay", "")) ? st.getString("p1", "") : "");
            thing.addTextChangedListener(new After(s ->
                    st.edit().putString("p1", s).putString("pDay", day).apply()));
            col.addView(thing);
            col.addView(Ui.text(this, "Optional. It shows on Gate's home, and when you're about to drift.", 13, false, true));
        }

        col.addView(Ui.header(this, "1. Write"));
        journal = Ui.field(this, "What's on your mind?", true, false);
        journal.setMinLines(6);
        journal.setGravity(Gravity.TOP | Gravity.START);
        journal.setText(st.getString("journal_" + day, ""));
        journal.addTextChangedListener(new After(s -> {
            st.edit().putString("journal_" + day, s).apply();
            refresh();
        }));
        col.addView(journal);
        journalCount = Ui.text(this, "", 14, false, true);
        col.addView(journalCount);
        save = Ui.secondary(this, "Save");
        save.setOnClickListener(v -> save(""));
        col.addView(save);
        saveState = Ui.text(this, "", 13, false, true);
        col.addView(saveState);

        col.addView(Ui.header(this, "2. Sit for seven minutes"));
        col.addView(Ui.text(this, "Put the phone down. The screen goes dark and the phone buzzes at the end. "
                + "The time waits if you go to another app.", 14, false, true));
        timer = Ui.text(this, "07:00", 40, true, false);
        col.addView(timer);
        startBtn = Ui.secondary(this, "Start");
        startBtn.setOnClickListener(v -> {
            if (since > 0) pause();
            else begin();
            refresh();
        });
        col.addView(startBtn);

        openBtn = Ui.primary(this, "Open my phone");
        openBtn.setOnClickListener(v -> done());
        col.addView(openBtn, Ui.lp(this, 28));

        Button phone = Ui.secondary(this, "Phone");
        phone.setOnClickListener(v -> Ui.dial(this, null));
        col.addView(phone, Ui.lp(this, 8));

        Button skip = Ui.secondary(this, Rules.canSkip(this) ? "Skip today (one skip per week)"
                : "This week's skip is used. The next one comes on Monday.");
        skip.setEnabled(Rules.canSkip(this));
        skip.setOnClickListener(v -> askSkip());
        col.addView(skip);

        setContentView(Ui.screen(this, col));
        refreshTimer();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!Rules.morningActive(this)) {
            finish();
            return;
        }
        if (!day.equals(Clock.today())) build(); // left open since yesterday
        if (since > 0) handler.post(tick);
        refresh(); // back from Keep
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(tick);
        // Screen switched off: still sitting. Another app: the time waits.
        if (since > 0 && getSystemService(PowerManager.class).isInteractive()) pause();
        super.onPause();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        Ui.home(this);
        finish();
    }

    // ---- Sitting

    private long satMs() {
        return st.getLong("medMs_" + day, 0) + (since > 0 ? SystemClock.elapsedRealtime() - since : 0);
    }

    private boolean sat() {
        return satMs() >= Rules.MEDITATION_MS;
    }

    private void begin() {
        since = SystemClock.elapsedRealtime();
        lastMinute = satMs() / 60_000;
        dark(true);
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    private void pause() {
        st.edit().putLong("medMs_" + day, satMs()).apply();
        since = 0;
        dark(false);
        handler.removeCallbacks(tick);
    }

    /** Keeps the phone awake for the buzz at the end, with the screen as dim as it goes. */
    private void dark(boolean on) {
        WindowManager.LayoutParams p = getWindow().getAttributes();
        p.screenBrightness = on ? 0.01f : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(p);
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void refreshTimer() {
        if (since > 0) {
            long minute = satMs() / 60_000;
            if (sat()) {
                pause();
                buzz(800);
            } else if (minute > lastMinute) {
                buzz(100);
            }
            lastMinute = minute;
        }
        long sec = Math.max(0, Rules.MEDITATION_MS - satMs() + 999) / 1000;
        timer.setText(String.format(Locale.ROOT, "%02d:%02d", sec / 60, sec % 60));
        refresh();
    }

    // ---- Writing

    /** True when exactly what is in the box now has been saved. */
    private boolean saved() {
        String now = journal.getText().toString().trim();
        return !now.isEmpty() && now.equals(st.getString("journalSaved_" + day, null));
    }

    private void save(String note) {
        String text = journal.getText().toString().trim();
        if (text.isEmpty() && note.isEmpty()) return;
        if (!Notes.saveJournal(this, day, "Morning journal" + note, text.isEmpty() ? "(nothing written)" : text)) {
            Toast.makeText(this, "Couldn't save. Your text is still here, try again.", Toast.LENGTH_LONG).show();
            return;
        }
        st.edit().putString("journalSaved_" + day, text).apply();
        boolean toKeep = note.isEmpty() && KeepLink.auto(this) && KeepLink.sendNew(this);
        if (!toKeep) Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
        refresh();
    }

    private void refresh() {
        int n = Rules.journalWords(journal.getText());
        boolean enough = n >= Rules.MORNING_WORDS;
        boolean isSaved = saved();
        journalCount.setText(enough ? n + " words. Enough." : n + " / " + Rules.MORNING_WORDS + " words");
        save.setEnabled(!isSaved && n > 0);
        save.setText(isSaved ? "Saved" : st.contains("journalSaved_" + day) ? "Save the changes" : "Save");
        saveState.setText(!isSaved ? "" : !KeepLink.auto(this) ? "Kept in Gate's notes."
                : Notes.unsent(this).isEmpty() ? "Kept in Gate and in Keep." : "Kept in Gate. Not in Keep yet.");
        boolean sat = sat();
        startBtn.setEnabled(!sat);
        startBtn.setText(sat ? "Done" : since > 0 ? "Pause" : satMs() > 0 ? "Go on" : "Start");
        openBtn.setEnabled(enough && isSaved && sat);
        openBtn.setText(!enough ? "Write first" : !isSaved ? "Save what you wrote" : !sat ? "Then sit for seven minutes"
                : "Open my phone");
    }

    private void done() {
        if (!saved() || !sat()) {
            refresh();
            return;
        }
        Rules.markMorningDone(this);
        GateLog.add(this, GateLog.MORNING_DONE, "Morning", null, 0);
        Ui.home(this);
        finish();
    }

    private void askSkip() {
        String[] reasons = {"Running late", "Sick or exhausted", "Travelling"};
        new AlertDialog.Builder(this)
                .setTitle("Skip this morning?")
                .setItems(reasons, (d, which) -> {
                    save(" (skipped: " + reasons[which] + ")");
                    Rules.useSkip(this);
                    GateLog.add(this, GateLog.MORNING_SKIP, "Morning", reasons[which], 0);
                    Ui.home(this);
                    finish();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void buzz(long ms) {
        Vibrator v = getSystemService(Vibrator.class);
        if (v != null) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
    }

    /** A text listener with only the part that matters. */
    static final class After implements TextWatcher {
        interface Changed { void to(String s); }

        private final Changed changed;

        After(Changed changed) {
            this.changed = changed;
        }

        @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
        @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
        @Override public void afterTextChanged(Editable s) { changed.to(s.toString()); }
    }
}
