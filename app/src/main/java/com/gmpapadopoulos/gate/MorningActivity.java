package com.gmpapadopoulos.gate;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Before the phone opens up, one step after the other. Half an hour without the phone, on a clock
 * that starts when you press Start and runs on wherever the phone is. Then write 120 words and save
 * them. Then sit for five minutes, with Headspace, Calm or nothing. Each step only exists once the
 * one before it is done.
 */
public class MorningActivity extends Activity {

    static final int START = 1;
    static final int WAIT = 2;
    static final int WRITE = 3;
    static final int SIT = 4;
    static final int OPEN = 5;

    /** Which step it is. All it depends on is passed in, so it can be tested. */
    static int stepAt(boolean morning, boolean wakeOver, boolean wakeStarted, boolean journalDone) {
        if (!morning) return OPEN;
        if (!wakeOver) return wakeStarted ? WAIT : START;
        return journalDone ? SIT : WRITE;
    }

    /** The screen while it is in front, so it can follow what happens in {@link Sit}. */
    static MorningActivity instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences st;
    private String day = "";
    private int step;
    private EditText journal;
    private TextView journalCount;
    private Button next;
    private TextView timer;
    private Button startBtn;
    private LinearLayout keepBox;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (step == SIT) {
                if (Sit.done(MorningActivity.this)) Sit.finish(MorningActivity.this);
                else refreshSit();
            } else if (step == WAIT) {
                if (Rules.wakeOver(MorningActivity.this) || !Rules.wakeStarted(MorningActivity.this)) {
                    show(); // on to writing, or midnight has passed
                    return;
                }
                countDown(Locks.left(MorningActivity.this, Locks.WAKE));
            } else {
                return;
            }
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        st = Rules.st(this);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        instance = this;
        show();
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(tick);
        instance = null;
        // Screen switched off: still sitting. A meditation app: GateService keeps the time running.
        if (Sit.running() && getSystemService(PowerManager.class).isInteractive()) Sit.pause(this);
        dark(false);
        super.onPause();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        Ui.home(this);
        finish();
    }

    /** Draws the step you are at. Called whenever that may have changed. */
    void show() {
        int now = stepAt(Rules.morningActive(this), Rules.wakeOver(this), Rules.wakeStarted(this),
                Rules.journalDone(this));
        if (now == OPEN && step != SIT && step != OPEN) { // nothing to do here any more
            finish();
            return;
        }
        boolean newDay = !day.equals(Clock.today());
        if (now != step || newDay) {
            step = now;
            day = Clock.today();
            if (newDay) Notes.rescueDrafts(this);
            handler.removeCallbacks(tick);
            LinearLayout col = Ui.column(this);
            col.addView(Ui.text(this, Clock.day().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)),
                    15, false, true));
            if (step == START) startStep(col);
            else if (step == WAIT) waitStep(col);
            else if (step == WRITE) writeStep(col);
            else if (step == SIT) sitStep(col);
            else openStep(col);
            setContentView(Ui.screen(this, col));
        }
        if (step == WRITE) {
            refreshWrite();
        } else if (step == SIT || step == WAIT) {
            handler.removeCallbacks(tick);
            tick.run();
        } else {
            dark(false);
            if (step == OPEN) KeepLink.show(this, keepBox);
        }
    }

    // ---- First, half an hour without the phone

    private void startStep(LinearLayout col) {
        col.addView(Ui.text(this, "Good morning.", 28, true, false));
        col.addView(Ui.text(this, "Press Start and put the phone down for " + Rules.WAKE_MIN + " minutes. The clock "
                + "runs on with the screen off, in another room, wherever the phone is. After that you write, "
                + "then you sit, then it opens.", 16, false, false));
        Button start = Ui.primary(this, "Start the " + Rules.WAKE_MIN + " minutes");
        start.setOnClickListener(v -> {
            Rules.startWake(this);
            show();
        });
        col.addView(start, Ui.lp(this, 24));
        bypass(col);
        others(col);
    }

    private void waitStep(LinearLayout col) {
        col.addView(Ui.text(this, "Put the phone down.", 28, true, false));
        timer = Ui.text(this, "", 56, true, false);
        col.addView(timer, Ui.lp(this, 12));
        col.addView(Ui.text(this, "Then you write. The clock runs without you looking at it, and the phone won't "
                + "call you back. Calls, SMS, alarms, calendar, maps and camera work.", 16, false, false));
        String instead = Ui.instead(this);
        if (!instead.isEmpty()) col.addView(Ui.text(this, "Meanwhile: " + instead, 16, false, false), Ui.lp(this, 8));
        bypass(col);
        others(col);
    }

    /** Three times a week the writing can start right away. */
    private void bypass(LinearLayout col) {
        int left = Rules.wakeSkipsLeft(this);
        Button b = Ui.secondary(this, left == 0 ? "No more early starts this week. Three new ones on Monday."
                : "Write now instead (" + left + " of " + Rules.WAKE_SKIPS + " left this week)");
        b.setEnabled(left > 0);
        b.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Skip the " + Rules.WAKE_MIN + " minutes today?")
                .setMessage("Writing and sitting still come first. After this you have " + (left - 1)
                        + " left this week.")
                .setPositiveButton("Write now", (d, w) -> {
                    if (Rules.skipWake(this)) GateLog.add(this, GateLog.WAKE_SKIP, "Morning", null, 0);
                    show();
                })
                .setNegativeButton("Keep waiting", null)
                .show());
        col.addView(b, Ui.lp(this, 28));
    }

    private void countDown(long ms) {
        long sec = Math.max(0, ms + 999) / 1000;
        timer.setText(String.format(Locale.ROOT, "%02d:%02d", sec / 60, sec % 60));
    }

    // ---- Step 1

    private void writeStep(LinearLayout col) {
        col.addView(Ui.text(this, "Now write.", 28, true, false));
        col.addView(Ui.text(this, "First write, then sit for five minutes, then the phone opens. Calls, SMS, "
                + "alarms, calendar, maps and camera already work.", 15, false, true));

        if (OsDay.today(this) == null) {
            col.addView(Ui.header(this, "Today's one thing"));
            EditText thing = Ui.prose(Ui.field(this, "What would make today count?", false, false));
            thing.setSingleLine(true);
            thing.setText(day.equals(st.getString("pDay", "")) ? st.getString("p1", "") : "");
            thing.addTextChangedListener(new After(s ->
                    st.edit().putString("p1", s).putString("pDay", day).apply()));
            col.addView(thing);
            col.addView(Ui.text(this, "Optional. It shows on Gate's home, and when you're about to drift.", 13, false, true));
        }

        col.addView(Ui.header(this, "Step 1 of 2. Write"));
        journal = Ui.prose(Ui.field(this, "What's on your mind?", true, false));
        journal.setMinLines(6);
        journal.setGravity(Gravity.TOP | Gravity.START);
        journal.setText(st.getString("journal_" + day, ""));
        journal.addTextChangedListener(new After(s -> {
            st.edit().putString("journal_" + day, s).apply();
            refreshWrite();
        }));
        col.addView(journal);
        journalCount = Ui.text(this, "", 14, false, true);
        col.addView(journalCount);
        next = Ui.primary(this, "");
        next.setOnClickListener(v -> {
            if (save("")) show();
        });
        col.addView(next, Ui.lp(this, 12));
        others(col);
    }

    private void refreshWrite() {
        int n = Rules.journalWords(journal.getText());
        boolean enough = n >= Rules.MORNING_WORDS;
        journalCount.setText(enough ? n + " words. Enough." : n + " / " + Rules.MORNING_WORDS + " words");
        next.setEnabled(enough);
        next.setText(enough ? "Save and go on" : "Write " + (Rules.MORNING_WORDS - n) + " more words");
    }

    private boolean save(String note) {
        String text = st.getString("journal_" + day, "").trim();
        if (text.isEmpty()) return false;
        if (!Notes.saveJournal(this, day, "Morning journal" + note, text)) {
            Toast.makeText(this, "Couldn't save. Your text is still here, try again.", Toast.LENGTH_LONG).show();
            return false;
        }
        st.edit().putString("journalSaved_" + day, text).apply();
        return true;
    }

    // ---- Step 2

    private void sitStep(LinearLayout col) {
        col.addView(Ui.text(this, "Step 2 of 2. Sit.", 28, true, false));
        col.addView(Ui.text(this, "Five minutes. The phone buzzes at the end and opens by itself. In any other "
                + "app the time stands still.", 15, false, true));
        timer = Ui.text(this, "", 56, true, false);
        col.addView(timer, Ui.lp(this, 16));
        boolean meditation = false;
        for (String[] app : Config.MEDITATION) {
            if (!Ui.installed(this, app[1])) continue;
            Button b = Ui.primary(this, "Sit with " + app[0]);
            b.setOnClickListener(v -> {
                Intent i = getPackageManager().getLaunchIntentForPackage(app[1]);
                if (i == null || !Ui.start(this, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
                    Toast.makeText(this, app[0] + " didn't open.", Toast.LENGTH_LONG).show();
                }
            });
            col.addView(b);
            meditation = true;
        }
        if (meditation) {
            col.addView(Ui.text(this, "Not logged in there yet? Do that during the day. Its login page opens in the "
                    + "browser, and that is still shut.", 13, false, true));
        }
        startBtn = Ui.secondary(this, "");
        startBtn.setOnClickListener(v -> {
            if (Sit.running()) Sit.pause(this);
            else Sit.run(this);
            refreshSit();
        });
        col.addView(startBtn);
        col.addView(Ui.text(this, "Your journal is saved in Gate."
                + (KeepLink.on(this) ? " You can send it to Keep at the end." : ""), 13, false, true), Ui.lp(this, 12));
        others(col);
    }

    private void refreshSit() {
        countDown(Rules.MEDITATION_MS - Sit.ms(this));
        boolean on = Sit.running();
        startBtn.setText(on ? "Pause" : Sit.ms(this) > 0 ? "Go on in silence" : "Sit in silence");
        dark(on);
    }

    /** Keeps the screen on while you sit in silence, as dim as it goes. */
    private void dark(boolean on) {
        WindowManager.LayoutParams p = getWindow().getAttributes();
        float want = on ? 0.01f : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        if (p.screenBrightness == want) return;
        p.screenBrightness = want;
        getWindow().setAttributes(p);
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    // ---- Done

    private void openStep(LinearLayout col) {
        col.setGravity(Gravity.CENTER_VERTICAL);
        col.addView(Ui.text(this, "That's it. Your phone is open.", 28, true, false));
        String thing = Rules.oneThing(this);
        if (!thing.isEmpty()) col.addView(Ui.text(this, "Today's one thing: " + thing, 17, false, false), Ui.lp(this, 12));
        Button go = Ui.primary(this, "Start the day");
        go.setOnClickListener(v -> {
            Ui.home(this);
            finish();
        });
        col.addView(go, Ui.lp(this, 24));
        keepBox = new LinearLayout(this);
        keepBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(keepBox, Ui.lp(this, 8));
    }

    // ---- In every step

    private void others(LinearLayout col) {
        Button phone = Ui.secondary(this, "Phone");
        phone.setOnClickListener(v -> Ui.dial(this, null));
        col.addView(phone, Ui.lp(this, 28));
        Button skip = Ui.secondary(this, Rules.canSkip(this) ? "Skip all of it today (one skip per week)"
                : "This week's skip is used. The next one comes on Monday.");
        skip.setEnabled(Rules.canSkip(this));
        skip.setOnClickListener(v -> askSkip());
        col.addView(skip);
    }

    private void askSkip() {
        String[] reasons = {"Running late", "Sick or exhausted", "Travelling"};
        new AlertDialog.Builder(this)
                .setTitle("Skip this morning?")
                .setItems(reasons, (d, which) -> {
                    Rules.useSkip(this);
                    GateLog.add(this, GateLog.MORNING_SKIP, "Morning", reasons[which], 0);
                    step = 0; // nothing left to show here
                    // Saved already, or nothing written: nothing left to save.
                    String text = st.getString("journal_" + day, "").trim();
                    if (!text.equals(st.getString("journalSaved_" + day, ""))) save(" (skipped: " + reasons[which] + ")");
                    Ui.home(this);
                    finish();
                })
                .setNegativeButton("Cancel", null)
                .show();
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
