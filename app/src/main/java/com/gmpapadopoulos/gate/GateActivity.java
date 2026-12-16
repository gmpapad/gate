package com.gmpapadopoulos.gate;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;

/** The screen you see instead of the app or site. */
public class GateActivity extends Activity {

    static final String EXTRA_KIND = "kind";
    static final String EXTRA_PKG = "pkg";
    static final String EXTRA_SITE = "site";
    static final String EXTRA_ADDRESS = "address";
    static final String EXTRA_HEADLINE = "headline";
    static final String EXTRA_DETAIL = "detail";

    static final String KIND_PEOPLE = "people";
    static final String KIND_WAIT = "wait";
    static final String KIND_TIMEUP = "timeup";
    static final String KIND_LOCKED = "locked";

    private final Handler handler = new Handler(Looper.getMainLooper());

    private String kind;
    private String pkg;
    private String site;
    private String address;
    private String label;
    private String reason;
    private int minutes;
    private int secondsLeft;
    private Button openBtn;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            secondsLeft--;
            refreshOpen();
            if (secondsLeft > 0) handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        build(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        build(intent);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        goBack();
    }

    private void build(Intent in) {
        handler.removeCallbacksAndMessages(null);
        kind = in.getStringExtra(EXTRA_KIND);
        if (kind == null) kind = KIND_WAIT;
        pkg = in.getStringExtra(EXTRA_PKG);
        site = in.getStringExtra(EXTRA_SITE);
        address = in.getStringExtra(EXTRA_ADDRESS);
        label = site != null ? site : Ui.label(this, pkg);
        reason = null;
        minutes = KIND_TIMEUP.equals(kind) ? 5 : 10;
        Config.Snapshot s = Config.get(this);
        secondsLeft = s.waitSec;

        LinearLayout col = Ui.column(this);
        col.setGravity(Gravity.CENTER_VERTICAL);
        col.setMinimumHeight(getResources().getDisplayMetrics().heightPixels - Ui.dp(this, 120));

        String headline;
        String detail;
        String[] reasons;
        if (KIND_PEOPLE.equals(kind)) {
            headline = orElse(in.getStringExtra(EXTRA_HEADLINE), "Nothing from your people.");
            detail = orElse(in.getStringExtra(EXTRA_DETAIL), "");
            int left = Rules.writeFirstLeft(this);
            detail = detail + (detail.isEmpty() ? "" : "\n\n") + (left > 0
                    ? "You can still write to someone first: " + left + " visit" + (left == 1 ? "" : "s")
                    + " of 3 minutes left today. Checking doesn't count as writing."
                    : Rules.protectedNow(this)
                    ? "Between 23:00 and 08:30 messages open only when someone writes or calls."
                    : "Your three write-first visits for today are used. Messages open when someone writes or calls.");
            reasons = left > 0 ? new String[]{"Write to someone specific", "Reply to something I remember",
                    "Just checking", "Avoiding something"} : null;
        } else if (KIND_LOCKED.equals(kind)) {
            headline = orElse(in.getStringExtra(EXTRA_HEADLINE), label + " is shut for now.");
            detail = orElse(in.getStringExtra(EXTRA_DETAIL), "");
            reasons = null;
        } else if (KIND_TIMEUP.equals(kind)) {
            headline = "Your time on " + label + " is up.";
            detail = "Close it, or take five more minutes.";
            reasons = null;
        } else {
            headline = "What are you here for?";
            detail = "You can still go in. It takes " + s.waitSec + " seconds.";
            reasons = new String[]{"Post or reply", "Look something up",
                    "Bored or avoiding something", "Not sure"};
        }

        col.addView(Ui.text(this, label, 15, false, true));
        col.addView(Ui.text(this, headline, 27, true, false), Ui.lp(this, 4));
        if (!detail.isEmpty()) col.addView(Ui.text(this, detail, 16, false, false), Ui.lp(this, 4));

        if (reasons != null) {
            RadioGroup rg = new RadioGroup(this);
            for (String r : reasons) {
                RadioButton rb = new RadioButton(this);
                rb.setId(View.generateViewId());
                rb.setText(r);
                rb.setTextSize(16);
                rb.setPadding(Ui.dp(this, 6), Ui.dp(this, 10), 0, Ui.dp(this, 10));
                rg.addView(rb);
            }
            rg.setOnCheckedChangeListener((group, checkedId) -> {
                RadioButton rb = group.findViewById(checkedId);
                reason = rb == null ? null : rb.getText().toString();
                refreshOpen();
            });
            col.addView(rg, Ui.lp(this, 16));
        }

        if (KIND_WAIT.equals(kind)) {
            col.addView(Ui.text(this, "For how long?", 15, false, true), Ui.lp(this, 12));
            RadioGroup mg = new RadioGroup(this);
            mg.setOrientation(LinearLayout.HORIZONTAL);
            int[] options = {5, 10, 20};
            int checked = View.NO_ID;
            for (int m : options) {
                RadioButton rb = new RadioButton(this);
                rb.setId(View.generateViewId());
                rb.setText(m + " min");
                rb.setTextSize(16);
                rb.setTag(m);
                rb.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 18), 0);
                mg.addView(rb);
                if (m == minutes) checked = rb.getId();
            }
            mg.check(checked);
            mg.setOnCheckedChangeListener((group, checkedId) -> {
                RadioButton rb = group.findViewById(checkedId);
                if (rb != null && rb.getTag() instanceof Integer) minutes = (Integer) rb.getTag();
            });
            col.addView(mg);
        }

        Button back = Ui.primary(this, KIND_TIMEUP.equals(kind) ? "Done" : "Back to what I was doing");
        back.setOnClickListener(v -> goBack());
        col.addView(back, Ui.lp(this, 28));

        openBtn = Ui.secondary(this, "");
        openBtn.setOnClickListener(v -> open());
        col.addView(openBtn, Ui.lp(this, 8));

        refreshOpen();
        handler.postDelayed(tick, 1000);
        setContentView(Ui.screen(this, col));
    }

    private void refreshOpen() {
        if (openBtn == null) return;
        boolean timeUp = KIND_TIMEUP.equals(kind);
        boolean people = KIND_PEOPLE.equals(kind);
        if (KIND_LOCKED.equals(kind)
                || (timeUp && Rules.protectedNow(this))
                || (people && Rules.writeFirstLeft(this) == 0)) {
            openBtn.setVisibility(View.GONE);
            return;
        }
        String verb = timeUp ? "Five more minutes"
                : people ? "Write to someone (" + Rules.writeFirstLeft(this) + " left today)"
                : "Open anyway";
        if (secondsLeft > 0) {
            openBtn.setEnabled(false);
            openBtn.setText(verb + " (" + secondsLeft + ")");
        } else if (people && "Just checking".equals(reason)) {
            openBtn.setEnabled(false);
            openBtn.setText("Checking doesn't open it. Messages come to you.");
        } else if (!timeUp && reason == null) {
            openBtn.setEnabled(false);
            openBtn.setText("Pick a reason above");
        } else {
            openBtn.setEnabled(true);
            openBtn.setText(verb);
        }
    }

    private void goBack() {
        boolean timeUp = KIND_TIMEUP.equals(kind);
        GateLog.add(this, timeUp ? GateLog.TIMEUP_DONE : GateLog.BACK, label, reason, 0);
        if (site == null) {
            Intent home = new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                startActivity(home);
            } catch (Throwable ignored) {
            }
        }
        // For a site, the browser has already gone back a page, so just step aside.
        finish();
    }

    private void open() {
        long now = System.currentTimeMillis();
        boolean timeUp = KIND_TIMEUP.equals(kind);
        if (timeUp) {
            minutes = 5;
            GateLog.add(this, GateLog.EXTENDED, label, null, 5);
        } else {
            GateLog.add(this, GateLog.OPENED, label, reason, KIND_WAIT.equals(kind) ? minutes : 0);
        }

        if (site != null) {
            GateService.openUntil.put("site:" + site, now + minutes * 60_000L);
            String a = address != null ? address : site;
            if (!a.startsWith("http://") && !a.startsWith("https://")) a = "https://" + a;
            Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(a)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (pkg != null) view.setPackage(pkg);
            try {
                startActivity(view);
            } catch (Throwable t) {
                view.setPackage(null);
                try {
                    startActivity(view);
                } catch (Throwable ignored) {
                }
            }
        } else if (pkg != null) {
            if (KIND_PEOPLE.equals(kind)) {
                Rules.useWriteFirst(this);
                GateLog.add(this, GateLog.WRITE_FIRST, label, reason, 3);
                GateService.passOnce.put(pkg, now + 8000);
            } else {
                GateService.openUntil.put(pkg, now + minutes * 60_000L);
            }
            Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    startActivity(launch);
                } catch (Throwable ignored) {
                }
            }
        }
        finish();
    }

    private static String orElse(String s, String fallback) {
        return s == null || s.isEmpty() ? fallback : s;
    }
}
