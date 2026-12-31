package com.gmpapadopoulos.gate;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/** The break: three minutes, or twenty when it is the third within an hour. It closes by itself. */
public class CooldownActivity extends Activity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView timer;
    private EditText note;
    private TextView walk;
    private Button allowSteps;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            long left = Locks.left(CooldownActivity.this, Locks.BREAK);
            if (left <= 0) {
                // Not back into whatever you were going round in, and not in the middle of a sentence.
                if (note.getText().length() == 0) leave();
                else timer.setText("Break over");
                return;
            }
            long sec = (left + 999) / 1000;
            timer.setText(String.format(Locale.ROOT, "%02d:%02d", sec / 60, sec % 60));
            refreshWalk();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        build();
    }

    @Override
    protected void onNewIntent(Intent in) {
        super.onNewIntent(in);
        build(); // this may be a new break with a new reason
    }

    private void build() {
        boolean longer = Rules.longBreak(this);
        int min = longer ? Rules.LONG_BREAK_MIN : Rules.BREAK_MIN;
        LinearLayout col = Ui.column(this);
        col.addView(Ui.text(this, longer ? "Long break." : "Short break.", 28, true, false));
        col.addView(Ui.text(this, Rules.st(this).getString("breakWhy", "A lot of openings in a short time.")
                + " The phone rests for " + min + " minutes. These stay open:", 16, false, false));
        timer = Ui.text(this, "", 44, true, false);
        col.addView(timer, Ui.lp(this, 12));
        walk = Ui.text(this, "", 16, true, false);
        col.addView(walk);
        allowSteps = Ui.secondary(this, "Let Gate count your steps");
        allowSteps.setOnClickListener(v ->
                requestPermissions(new String[]{Manifest.permission.ACTIVITY_RECOGNITION}, 5));
        col.addView(allowSteps);
        refreshWalk();
        col.addView(Ui.basics(this), Ui.lp(this, 4));

        String instead = Ui.instead(this);
        if (!instead.isEmpty()) {
            col.addView(Ui.text(this, (longer ? "Enough time to: " : "Three minutes is enough to: ") + instead,
                    16, false, false), Ui.lp(this, 12));
        }

        col.addView(Ui.text(this, "What were you trying to get away from? Only if you want to.",
                14, false, true), Ui.lp(this, 16));
        String typed = note == null ? "" : note.getText().toString();
        note = Ui.prose(Ui.field(this, "Studying, a message, being tired...", false, false));
        note.setText(typed);
        col.addView(note);
        Button save = Ui.secondary(this, "Save note");
        save.setOnClickListener(v -> {
            if (keep()) Toast.makeText(this, "Saved in Gate", Toast.LENGTH_SHORT).show();
        });
        col.addView(save);

        Button done = Ui.primary(this, "Put the phone down");
        done.setOnClickListener(v -> leave());
        col.addView(done, Ui.lp(this, 24));
        setContentView(Ui.screen(this, col));
    }

    /** Only in the long break. A walk ends it sooner, if Gate may count steps. */
    private void refreshWalk() {
        boolean longer = Rules.longBreak(this);
        boolean ask = longer && Steps.canAsk(this);
        int done = Steps.done(this);
        walk.setVisibility(longer && (ask || done >= 0) ? View.VISIBLE : View.GONE);
        walk.setText("Or walk " + Steps.ENOUGH + " steps, that ends it sooner."
                + (done > 0 ? " " + done + " so far." : ""));
        allowSteps.setVisibility(ask ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        Steps.watch(this);
        refreshWalk();
    }

    /** Puts what is typed into Gate's notes. False when there was nothing, or it failed. */
    private boolean keep() {
        String t = note.getText().toString().trim();
        if (t.isEmpty()) return false;
        if (!Notes.add(this, "Break", t)) {
            Toast.makeText(this, "Couldn't save. Try again.", Toast.LENGTH_LONG).show();
            return false;
        }
        GateLog.add(this, GateLog.LOOP_NOTE, "Break", t, 0);
        note.setText("");
        return true;
    }

    private void leave() {
        Ui.home(this);
        finish();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(tick);
        if (keep()) { // whatever is typed isn't lost by leaving
            Toast.makeText(this, "Your note is saved in Gate.", Toast.LENGTH_LONG).show();
        }
        super.onPause();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        leave();
    }
}
