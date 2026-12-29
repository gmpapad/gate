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
 * Before the phone opens up, one step after the other. First write 120 words and save them. Then
 * sit for five minutes, with Headspace, Calm or nothing. The second step doesn't exist until the
 * first is done, so the time can't run while you write.
 */
public class MorningActivity extends Activity {

    private static final int WRITE = 1;
    private static final int SIT = 2;
    private static final int OPEN = 3;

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
    private TextView keepState;
    private Button startBtn;
    private Button again;
    private LinearLayout ask;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (step != SIT) return;
            if (Sit.done(MorningActivity.this)) Sit.finish(MorningActivity.this);
            else refreshSit();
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
        int now = !Rules.morningActive(this) ? OPEN : Rules.journalDone(this) ? SIT : WRITE;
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
            if (step == WRITE) writeStep(col);
            else if (step == SIT) sitStep(col);
            else openStep(col);
            setContentView(Ui.screen(this, col));
        }
        if (step == WRITE) {
            refreshWrite();
        } else if (step == SIT) {
            handler.removeCallbacks(tick);
            tick.run();
        } else {
            dark(false);
        }
    }

    // ---- Step 1

    private void writeStep(LinearLayout col) {
        col.addView(Ui.text(this, "Good morning.", 28, true, false));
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
        if (KeepLink.auto(this)) KeepLink.sendNew(this);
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
        keepState = Ui.text(this, "", 13, false, true);
        col.addView(keepState, Ui.lp(this, 12));
        again = Ui.secondary(this, "Send it to Keep again");
        again.setOnClickListener(v -> KeepLink.sendNew(this));
        col.addView(again);
        ask = new LinearLayout(this);
        ask.setOrientation(LinearLayout.VERTICAL);
        col.addView(ask);
        others(col);
    }

    private void refreshSit() {
        long sec = Math.max(0, Rules.MEDITATION_MS - Sit.ms(this) + 999) / 1000;
        timer.setText(String.format(Locale.ROOT, "%02d:%02d", sec / 60, sec % 60));
        boolean on = Sit.running();
        startBtn.setText(on ? "Pause" : Sit.ms(this) > 0 ? "Go on in silence" : "Sit in silence");
        dark(on);
        boolean waiting = KeepLink.auto(this) && !Notes.unsent(this).isEmpty();
        keepState.setText(!KeepLink.auto(this) ? "Your journal is in Gate's notes."
                : KeepLink.pending() ? "Your journal is on its way to Keep."
                : waiting ? "Your journal is in Gate, but not in Keep yet."
                : st.getBoolean(Notes.PREF_IN_DOC, false) ? "Your journal is in Gate and on your clipboard for the doc."
                : "Your journal is in Gate and in Keep.");
        boolean unsure = KeepLink.unsure(this) != null;
        keepState.setVisibility(unsure ? View.GONE : View.VISIBLE);
        again.setVisibility(waiting && !unsure && !on && !KeepLink.pending() ? View.VISIBLE : View.GONE);
        if (unsure && ask.getChildCount() == 0) ask.addView(KeepLink.question(this, this::refreshSit));
        if (!unsure) ask.removeAllViews();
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
    }

    // ---- In both steps

    private void others(LinearLayout col) {
        Button phone = Ui.secondary(this, "Phone");
        phone.setOnClickListener(v -> Ui.dial(this, null));
        col.addView(phone, Ui.lp(this, 28));
        Button skip = Ui.secondary(this, Rules.canSkip(this) ? "Skip today (one skip per week)"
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
                    if (!KeepLink.pending()) Ui.home(this);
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
