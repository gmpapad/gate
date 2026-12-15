package com.gmpapadopoulos.gate;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.AlarmClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.ActionMode;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/** 03:00 to 07:00. Calls and alarms work. Anything else needs 150 typed words. */
public class NightActivity extends Activity {

    /** More characters than this arriving at once counts as a paste. */
    private static final int PASTE_BURST = 30;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView clock;
    private TextView counter;
    private TextView warn;
    private EditText box;
    private Button unlock;
    private String last = "";
    private boolean pasted;
    private boolean reverting;

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            clock.setText(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")));
            if (!Rules.nightActive(NightActivity.this)) {
                finish();
                return;
            }
            handler.postDelayed(this, 15_000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout col = Ui.column(this);

        clock = Ui.text(this, "", 48, false, true);
        col.addView(clock);
        col.addView(Ui.text(this, "Night lock until 07:00", 24, true, false));
        col.addView(Ui.text(this,
                "Calls, alarms, maps and the phone app still work. If something really can't wait "
                        + "until morning, write at least " + Rules.NIGHT_WORDS + " words about what it is "
                        + "and why. Pasting doesn't count.", 15, false, true));

        box = Ui.field(this, "Type here. Short words and repeats don't count.", true, false);
        box.setMinLines(8);
        box.setGravity(Gravity.TOP | Gravity.START);
        box.setLongClickable(false);
        ActionMode.Callback noMenu = new ActionMode.Callback() {
            @Override public boolean onCreateActionMode(ActionMode m, Menu menu) { return false; }
            @Override public boolean onPrepareActionMode(ActionMode m, Menu menu) { return false; }
            @Override public boolean onActionItemClicked(ActionMode m, MenuItem item) { return false; }
            @Override public void onDestroyActionMode(ActionMode m) { }
        };
        box.setCustomSelectionActionModeCallback(noMenu);
        box.setCustomInsertionActionModeCallback(noMenu);
        last = Rules.st(this).getString("nightDraft_" + Rules.today(), "");
        box.setText(last);
        box.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (!reverting && count - before > PASTE_BURST) pasted = true;
            }

            @Override
            public void afterTextChanged(Editable e) {
                if (reverting) return;
                if (pasted) {
                    pasted = false;
                    reverting = true;
                    e.replace(0, e.length(), last);
                    reverting = false;
                    warn.setText("Pasting doesn't count. Type it.");
                } else {
                    last = e.toString();
                    warn.setText("");
                    Rules.st(NightActivity.this).edit()
                            .putString("nightDraft_" + Rules.today(), last).apply();
                }
                refresh();
            }
        });
        col.addView(box, Ui.lp(this, 12));

        counter = Ui.text(this, "", 14, false, true);
        col.addView(counter);
        warn = Ui.text(this, "", 14, false, false);
        col.addView(warn);

        unlock = Ui.primary(this, "Unlock until 07:00");
        unlock.setOnClickListener(v -> {
            Rules.markNightOverride(this);
            GateLog.add(this, GateLog.NIGHT_OVERRIDE, "Night lock", box.getText().toString(), 0);
            Rules.st(this).edit().remove("nightDraft_" + Rules.today()).apply();
            goHome();
        });
        col.addView(unlock, Ui.lp(this, 12));

        Button phone = Ui.secondary(this, "Phone");
        phone.setOnClickListener(v -> safeStart(new Intent(Intent.ACTION_DIAL)));
        col.addView(phone, Ui.lp(this, 8));
        Button alarms = Ui.secondary(this, "Alarms");
        alarms.setOnClickListener(v -> safeStart(new Intent(AlarmClock.ACTION_SHOW_ALARMS)));
        col.addView(alarms);
        Button home = Ui.secondary(this, "Put the phone down");
        home.setOnClickListener(v -> goHome());
        col.addView(home);

        setContentView(Ui.screen(this, col));
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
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
        goHome();
    }

    private void refresh() {
        int n = Rules.words(box.getText());
        counter.setText(n + " / " + Rules.NIGHT_WORDS + " words");
        unlock.setEnabled(n >= Rules.NIGHT_WORDS);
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
