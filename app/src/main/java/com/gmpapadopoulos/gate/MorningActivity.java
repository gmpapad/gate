package com.gmpapadopoulos.gate;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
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

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Before the phone opens up in the morning: write 120 words and save them, then sit for 7 minutes. */
public class MorningActivity extends Activity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences st;
    private String day;

    private EditText journal;
    private TextView journalCount;
    private Button save;
    private TextView saveState;
    private TextView timer;
    private Button startBtn;
    private Button openBtn;
    private int lastBuzzMinute = -1;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refreshTimer();
            if (running()) handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        st = Rules.st(this);
        day = Rules.today();

        LinearLayout col = Ui.column(this);
        col.addView(Ui.text(this,
                LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)),
                15, false, true));
        col.addView(Ui.text(this, "Good morning.", 28, true, false));
        col.addView(Ui.text(this,
                "Two things before the phone opens up. Write at least 120 words and save them, then sit "
                        + "for 7 minutes. Calls, alarms, calendar, maps and camera already work.", 15, false, true));

        // 1. Write
        col.addView(Ui.header(this, "1. Write"));
        journal = Ui.field(this,
                "What's on your mind? What's the one thing that would make today count?", true, false);
        journal.setMinLines(6);
        journal.setGravity(Gravity.TOP | Gravity.START);
        journal.setText(st.getString("journal_" + day, ""));
        journal.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }

            @Override
            public void afterTextChanged(Editable e) {
                st.edit().putString("journal_" + day, e.toString()).apply();
                refresh();
            }
        });
        col.addView(journal);
        journalCount = Ui.text(this, "", 14, false, true);
        col.addView(journalCount);
        save = Ui.secondary(this, "Save to Notes");
        save.setOnClickListener(v -> saveToNotes(""));
        col.addView(save);
        saveState = Ui.text(this, "", 13, false, true);
        col.addView(saveState);

        // 2. Sit, on Gate's own timer
        col.addView(Ui.header(this, "2. Sit still for seven minutes"));
        col.addView(Ui.text(this,
                "Put the phone face down. It buzzes softly every minute and longer at the end. Use any "
                        + "meditation you like, the timer here is what counts.", 14, false, true));
        timer = Ui.text(this, "07:00", 40, true, false);
        col.addView(timer);
        startBtn = Ui.secondary(this, "Start");
        startBtn.setOnClickListener(v -> {
            st.edit().putLong("medStart_" + day, System.currentTimeMillis()).apply();
            lastBuzzMinute = 0;
            handler.removeCallbacks(tick);
            handler.post(tick);
            refresh();
        });
        col.addView(startBtn);

        openBtn = Ui.primary(this, "Open my phone");
        openBtn.setOnClickListener(v -> finishRitual());
        col.addView(openBtn, Ui.lp(this, 28));

        Button phone = Ui.secondary(this, "Phone");
        phone.setOnClickListener(v -> safeStart(new Intent(Intent.ACTION_DIAL)));
        col.addView(phone, Ui.lp(this, 8));

        Button skip = Ui.secondary(this, Rules.canSkip(this)
                ? "Skip today (one skip per week)"
                : "This week's skip is used. The next one comes on Monday.");
        skip.setEnabled(Rules.canSkip(this));
        skip.setOnClickListener(v -> askSkip());
        col.addView(skip);

        setContentView(Ui.screen(this, col));
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!Rules.morningActive(this)) {
            finish();
            return;
        }
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(tick);
        super.onPause();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        safeStart(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME));
        finish();
    }

    private long medStart() {
        return st.getLong("medStart_" + day, 0);
    }

    private boolean meditationDone() {
        return st.getBoolean("medDone_" + day, false);
    }

    private boolean running() {
        return medStart() > 0 && !meditationDone();
    }

    /** True when exactly what is in the box now has been saved to Notes. */
    private boolean saved() {
        String now = journal.getText().toString().trim();
        return !now.isEmpty() && now.equals(st.getString("journalSaved_" + day, null));
    }

    private void saveToNotes(String note) {
        String text = journal.getText().toString().trim();
        if (text.isEmpty() && note.isEmpty()) return;
        boolean ok = Notes.saveJournal(this, day, "Morning journal" + note,
                text.isEmpty() ? "(nothing written)" : text);
        if (ok) {
            st.edit().putString("journalSaved_" + day, text).apply();
            if (note.isEmpty() && KeepLink.auto(this) && KeepLink.sendNew(this)) {
                refresh();
                return;
            }
            android.widget.Toast.makeText(this, "Saved to Notes", android.widget.Toast.LENGTH_SHORT).show();
        } else {
            android.widget.Toast.makeText(this, "Couldn't save. Your text is still here, try again.",
                    android.widget.Toast.LENGTH_LONG).show();
        }
        refresh();
    }

    private void refreshTimer() {
        long start = medStart();
        long left = Rules.MEDITATION_MS;
        if (meditationDone()) {
            left = 0;
        } else if (start > 0) {
            long elapsed = System.currentTimeMillis() - start;
            left = Math.max(0, Rules.MEDITATION_MS - elapsed);
            int minute = (int) (elapsed / 60_000);
            if (left == 0) {
                st.edit().putBoolean("medDone_" + day, true).apply();
                buzz(600);
            } else if (minute > lastBuzzMinute && minute > 0) {
                if (lastBuzzMinute >= 0) buzz(120);
                lastBuzzMinute = minute;
            } else if (lastBuzzMinute < 0) {
                lastBuzzMinute = minute;
            }
        }
        long sec = (left + 999) / 1000;
        timer.setText(String.format(Locale.ROOT, "%02d:%02d", sec / 60, sec % 60));
        if (running()) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        refresh();
    }

    private void refresh() {
        int n = Rules.journalWords(journal.getText());
        boolean enough = n >= Rules.MORNING_WORDS;
        boolean isSaved = saved();
        boolean wrote = enough && isSaved;
        journalCount.setText(enough ? n + " words. Enough." : n + " / " + Rules.MORNING_WORDS + " words");
        save.setEnabled(!journal.getText().toString().trim().isEmpty() && !isSaved);
        save.setText(isSaved ? "Saved to Notes" : st.getString("journalSaved_" + day, null) != null
                ? "Save changes to Notes" : "Save to Notes");
        saveState.setText(isSaved ? KeepLink.auto(this) ? "Saved in Gate and sent to Keep." : "In Gate Notes as today's journal." : "");
        boolean sat = meditationDone();
        if (sat) {
            startBtn.setText("Done");
            startBtn.setEnabled(false);
        } else if (medStart() > 0) {
            startBtn.setText("Start over");
            startBtn.setEnabled(true);
        } else {
            startBtn.setText("Start");
            startBtn.setEnabled(true);
        }
        openBtn.setEnabled(wrote && sat);
        openBtn.setText(wrote && sat ? "Open my phone"
                : !enough ? "Write first" : !isSaved ? "Save to Notes first" : "Then sit for seven minutes");
    }

    private void finishRitual() {
        if (!saved()) {
            refresh();
            return;
        }
        Rules.markMorningDone(this);
        GateLog.add(this, GateLog.MORNING_DONE, "Morning", null, 0);
        goHome();
    }

    private void askSkip() {
        String[] reasons = {"Running late", "Sick or exhausted", "Travelling"};
        new AlertDialog.Builder(this)
                .setTitle("Skip this morning?")
                .setItems(reasons, (d, which) -> {
                    saveToNotes(" (skipped: " + reasons[which] + ")");
                    Rules.useSkip(this);
                    GateLog.add(this, GateLog.MORNING_SKIP, "Morning", reasons[which], 0);
                    goHome();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void buzz(long ms) {
        try {
            Vibrator v = getSystemService(Vibrator.class);
            if (v != null) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (Throwable ignored) {
        }
    }

    private void safeStart(Intent i) {
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable ignored) {
        }
    }

    private void goHome() {
        safeStart(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME));
        finish();
    }
}
