package com.gmpapadopoulos.gate;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;

import java.util.Objects;

/** The screen in front of an app or site: what are you here for, it's shut, or time is up. */
public class GateActivity extends Activity {

    static final String EXTRA_KIND = "kind";
    static final String EXTRA_PKG = "pkg";
    static final String EXTRA_SITE = "site";
    static final String EXTRA_HEADLINE = "headline";
    static final String EXTRA_DETAIL = "detail";

    static final String ASK = "ask";
    static final String SHUT = "shut";
    static final String TIME_UP = "time up";

    /** The three errands. Where the place has a link for them, Gate opens that instead of the feed. */
    private static final String ANSWER = "Answer someone";
    private static final String POST = "Post something";
    private static final String LOOK_UP = "Look something up";
    /** Often the real reason, and a feed is a poor answer to it. */
    private static final String COMPANY = "Want some company";

    static boolean onErrand(String reason) {
        return ANSWER.equals(reason) || POST.equals(reason) || LOOK_UP.equals(reason);
    }

    private final Handler handler = new Handler(Looper.getMainLooper());

    private String kind;
    private String pkg;
    private String site;
    private String label;
    private String reason;
    private int minutes;
    private int secondsLeft;
    private long shownAt;
    private Button openBtn;
    private EditText what;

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
    protected void onNewIntent(Intent in) {
        super.onNewIntent(in);
        boolean same = Objects.equals(in.getStringExtra(EXTRA_KIND), kind)
                && Objects.equals(in.getStringExtra(EXTRA_PKG), pkg)
                && Objects.equals(in.getStringExtra(EXTRA_SITE), site)
                && !SHUT.equals(kind);
        setIntent(in);
        if (!same) build(in); // asked again for the same thing: keep the countdown and your answer
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        // A "back" meant for the page behind can still arrive here in the first moment.
        if (SystemClock.uptimeMillis() - shownAt > 700) goBack();
    }

    private void build(Intent in) {
        handler.removeCallbacksAndMessages(null);
        shownAt = SystemClock.uptimeMillis();
        kind = in.getStringExtra(EXTRA_KIND);
        if (kind == null) kind = ASK;
        pkg = in.getStringExtra(EXTRA_PKG);
        site = in.getStringExtra(EXTRA_SITE);
        label = site != null ? site : Ui.label(this, pkg);
        reason = null;
        what = null;
        secondsLeft = Config.get(this).waitSec;
        long left = Rules.minutes(Rules.feedLeft(this));
        minutes = (int) Math.min(5, left);

        LinearLayout col = Ui.column(this);
        col.setGravity(Gravity.CENTER_VERTICAL);
        col.setMinimumHeight(getResources().getDisplayMetrics().heightPixels - Ui.dp(this, 120));
        col.addView(Ui.text(this, label, 15, false, true));

        boolean messaging = site == null && Config.get(this).messaging(pkg);
        if (SHUT.equals(kind)) {
            String headline = in.getStringExtra(EXTRA_HEADLINE);
            String detail = in.getStringExtra(EXTRA_DETAIL);
            col.addView(Ui.text(this, headline == null ? label + " is shut for now." : headline, 27, true, false), Ui.lp(this, 4));
            if (detail != null) col.addView(Ui.text(this, detail, 16, false, false), Ui.lp(this, 4));
        } else if (TIME_UP.equals(kind)) {
            GateService.Pass p = GateService.passes.get(key());
            reason = p == null ? null : p.reason; // still the same errand
            col.addView(Ui.text(this, "Your time on " + label + " is up.", 27, true, false), Ui.lp(this, 4));
            col.addView(Ui.text(this, left > 0 ? left + " min of feeds left today." : "That was all of today's feed time.",
                    16, false, false), Ui.lp(this, 4));
        } else {
            col.addView(Ui.text(this, "What are you here for?", 27, true, false), Ui.lp(this, 4));
            col.addView(Ui.text(this, left + " of " + Config.get(this).feedMin + " min of feeds left today.",
                    16, false, false), Ui.lp(this, 4));
            String warning = in.getStringExtra(EXTRA_DETAIL);
            if (warning != null) col.addView(Ui.text(this, warning, 16, true, false), Ui.lp(this, 4));
            addQuestions(col, left);
        }

        String thing = Rules.oneThing(this);
        String instead = Ui.instead(this);
        if (!thing.isEmpty()) {
            col.addView(Ui.text(this, "Today's one thing: " + thing, 16, false, false), Ui.lp(this, 16));
        }
        if (!instead.isEmpty() && !messaging) {
            col.addView(Ui.text(this, "Or: " + instead, 16, false, false), Ui.lp(this, thing.isEmpty() ? 16 : 0));
        }

        Button back = Ui.primary(this, TIME_UP.equals(kind) ? "Done" : "Back to what I was doing");
        back.setOnClickListener(v -> goBack());
        col.addView(back, Ui.lp(this, 24));

        if (messaging) {
            Ui.addCallButtons(this, col, this::finish);
        } else if (!TIME_UP.equals(kind) && !Locks.on(this, Locks.FOCUS) && !Rules.late()) {
            Button focus = Ui.secondary(this, "Start 25 minutes of study focus instead");
            focus.setOnClickListener(v -> {
                Rules.startFocus(this, 25);
                goBack();
            });
            col.addView(focus, Ui.lp(this, 8));
        }

        openBtn = Ui.secondary(this, "");
        openBtn.setOnClickListener(v -> open());
        col.addView(openBtn, Ui.lp(this, 8));

        refreshOpen();
        if (!SHUT.equals(kind)) handler.postDelayed(tick, 1000);
        setContentView(Ui.screen(this, col));
    }

    private void addQuestions(LinearLayout col, long left) {
        LinearLayout calls = new LinearLayout(this);
        calls.setOrientation(LinearLayout.VERTICAL);
        RadioGroup why = new RadioGroup(this);
        for (String r : new String[]{ANSWER, POST, LOOK_UP, COMPANY, "Avoiding something", "Not sure"}) {
            RadioButton rb = new RadioButton(this);
            rb.setId(View.generateViewId());
            rb.setText(r);
            rb.setTextSize(16);
            rb.setPadding(Ui.dp(this, 6), Ui.dp(this, 9), 0, Ui.dp(this, 9));
            why.addView(rb);
        }
        why.setOnCheckedChangeListener((group, id) -> {
            RadioButton rb = group.findViewById(id);
            reason = rb == null ? null : rb.getText().toString();
            calls.setVisibility(COMPANY.equals(reason) ? View.VISIBLE : View.GONE);
            what.setVisibility(LOOK_UP.equals(reason) && Config.direct(site, pkg, Config.DIRECT_SEARCH) != null
                    ? View.VISIBLE : View.GONE);
            refreshOpen();
        });
        col.addView(why, Ui.lp(this, 12));
        what = Ui.field(this, "What exactly?", false, false);
        what.setSingleLine(true);
        what.setVisibility(View.GONE);
        what.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        what.setOnEditorActionListener((v, action, ev) -> {
            if (openBtn.isEnabled() && openBtn.getVisibility() == View.VISIBLE) open();
            return true;
        });
        what.addTextChangedListener(new MorningActivity.After(t -> refreshOpen()));
        col.addView(what);
        Ui.addCallButtons(this, calls, this::finish);
        calls.setVisibility(View.GONE);
        col.addView(calls);

        RadioGroup time = new RadioGroup(this);
        time.setOrientation(LinearLayout.HORIZONTAL);
        for (int m : new int[]{5, 10, 20}) {
            if (m > 5 && m > left) break;
            RadioButton rb = new RadioButton(this);
            rb.setId(View.generateViewId());
            rb.setText(Math.min(m, left) + " min");
            rb.setTextSize(16);
            rb.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 18), 0);
            time.addView(rb);
            if (m == 5) time.check(rb.getId());
            rb.setOnClickListener(v -> minutes = (int) Math.min(m, left));
        }
        col.addView(time, Ui.lp(this, 8));
    }

    private void refreshOpen() {
        boolean timeUp = TIME_UP.equals(kind);
        if (SHUT.equals(kind) || Rules.feedShut(this) != null) {
            openBtn.setVisibility(View.GONE);
            return;
        }
        String verb = timeUp ? minutes + " more minutes"
                : (link() != null ? ANSWER.equals(reason) ? "Go to messages, " : POST.equals(reason) ? "Write a post, "
                : "Search, " : "Open for ") + minutes + " min";
        boolean blank = what != null && what.getVisibility() == View.VISIBLE && what.getText().toString().trim().isEmpty();
        openBtn.setEnabled(secondsLeft <= 0 && (timeUp || reason != null && !blank));
        openBtn.setText(secondsLeft > 0 ? "Open (" + secondsLeft + ")"
                : !timeUp && reason == null ? "Pick a reason above" : blank ? "Type what you're looking for" : verb);
    }

    /** Straight to messages, a new post or the search results, or null when there is no such way. */
    private String link() {
        if (ANSWER.equals(reason)) return Config.direct(site, pkg, Config.DIRECT_MESSAGES);
        if (POST.equals(reason)) return Config.direct(site, pkg, Config.DIRECT_POST);
        String q = what == null ? "" : what.getText().toString().trim();
        if (!LOOK_UP.equals(reason) || q.isEmpty()) return null;
        String search = Config.direct(site, pkg, Config.DIRECT_SEARCH);
        return search == null ? null : search + Uri.encode(q);
    }

    private void goBack() {
        GateLog.add(this, TIME_UP.equals(kind) ? GateLog.TIMEUP_DONE : GateLog.BACK, label, reason, 0);
        if (site != null && !site.equals(GateService.WEB_APP)) {
            // Gate now takes the browser off this page: back, or a new tab if that isn't enough.
            GateService.leavingKey = "site:" + site;
            GateService.leavingAt = SystemClock.uptimeMillis();
            GateService.arrivingPkg = pkg; // the browser coming back isn't an opening
            GateService.arrivingAt = SystemClock.elapsedRealtime();
        } else if (TIME_UP.equals(kind) || GateService.instance == null || !GateService.instance.goBackTo(pkg)) {
            Ui.home(this);
        }
        finish();
        if (GateService.instance != null) GateService.instance.answered();
    }

    private String key() {
        return site != null ? "site:" + site : pkg;
    }

    private void open() {
        if (isFinishing()) return; // a double tap
        if (Rules.feedShut(this) != null) { // it closed while this screen was open
            refreshOpen();
            return;
        }
        GateLog.add(this, TIME_UP.equals(kind) ? GateLog.EXTENDED : GateLog.OPENED, label, reason, minutes);
        long now = SystemClock.elapsedRealtime();
        GateService.Pass was = TIME_UP.equals(kind) ? GateService.passes.get(key()) : null;
        long ms = Math.min(minutes * 60_000L, Rules.feedLeft(this));
        GateService.passes.put(key(), new GateService.Pass(now, now + ms, reason, was == null ? now : was.since));

        // The app or page is still there behind this screen, exactly as you left it. For an errand
        // Gate goes past it, straight to the place.
        GateService.arrivingPkg = pkg;
        GateService.arrivingAt = now;
        String link = TIME_UP.equals(kind) ? null : link();
        boolean straight = link != null && Ui.start(this, new Intent(Intent.ACTION_VIEW, Uri.parse(link))
                .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
        GateService g = GateService.instance;
        if (g == null) return;
        g.answered();
        if (site == null && !straight) g.arrive(pkg);
    }
}
