package com.gmpapadopoulos.gate;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/** Shown when the loop detector fires: a three-minute break. */
public class CooldownActivity extends Activity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView timer;
    private Button done;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            long left = Rules.cooldownUntil(CooldownActivity.this) - System.currentTimeMillis();
            if (left <= 0) {
                timer.setText("00:00");
                done.setText("Done");
                return;
            }
            long sec = (left + 999) / 1000;
            timer.setText(String.format(Locale.ROOT, "%02d:%02d", sec / 60, sec % 60));
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout col = Ui.column(this);
        col.addView(Ui.text(this, "Loop spotted.", 28, true, false));
        col.addView(Ui.text(this,
                "You've been jumping between the same apps for the last minute. The phone takes a "
                        + Rules.COOLDOWN_MIN + "-minute break. These stay open meanwhile:",
                16, false, false));
        timer = Ui.text(this, "", 44, true, false);
        col.addView(timer, Ui.lp(this, 12));

        LinearLayout quick = new LinearLayout(this);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        for (String[] q : Config.QUICK) {
            String pkg = null;
            for (int i = 1; i < q.length && pkg == null; i++) if (Ui.installed(this, q[i])) pkg = q[i];
            if (pkg == null) continue;
            final String target = pkg;
            Button b = Ui.secondary(this, q[0]);
            b.setOnClickListener(v -> {
                Intent li = getPackageManager().getLaunchIntentForPackage(target);
                if (li == null) return;
                try {
                    startActivity(li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Throwable ignored) {
                }
            });
            quick.addView(b, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        col.addView(quick, Ui.lp(this, 4));

        col.addView(Ui.text(this, "What were you trying to get away from? (optional, only you see it)",
                14, false, true), Ui.lp(this, 16));
        EditText note = Ui.field(this, "Studying, a message, being tired...", false, false);
        col.addView(note);
        Button save = Ui.secondary(this, "Save note");
        save.setOnClickListener(v -> {
            String t = note.getText().toString().trim();
            if (t.isEmpty()) return;
            GateLog.add(this, GateLog.LOOP_NOTE, "Loop", t, 0);
            Notes.add(this, "Break after a loop", t);
            note.setText("");
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
        });
        col.addView(save);
        Button sendNotes = Ui.secondary(this, "Notes: send to my Google Doc");
        sendNotes.setOnClickListener(v -> Notes.showDialog(this, null));
        col.addView(sendNotes);

        done = Ui.primary(this, "Put the phone down");
        done.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Throwable ignored) {
            }
            finish();
        });
        col.addView(done, Ui.lp(this, 24));
        setContentView(Ui.screen(this, col));
    }

    @Override
    protected void onResume() {
        super.onResume();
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
        done.performClick();
    }
}
