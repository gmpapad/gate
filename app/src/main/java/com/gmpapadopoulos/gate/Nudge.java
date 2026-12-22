package com.gmpapadopoulos.gate;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Handler;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;

/**
 * The popup that shows up in the middle of things. It says what is happening in one line, reminds
 * you of today's one thing if you set it, and goes away by itself.
 */
final class Nudge {

    private static final long SHOW_MS = 12_000;
    private static final long GAP_MS = 90_000;

    private final AccessibilityService svc;
    private final Handler handler;
    private LinearLayout card;
    private long lastAt = -GAP_MS;
    private final Runnable hide = this::remove;

    Nudge(AccessibilityService svc, Handler handler) {
        this.svc = svc;
        this.handler = handler;
    }

    /** Continuous minutes at which a popup is due: messages at 10 then every 15, browser every 20. */
    static boolean due(boolean messaging, int minute) {
        if (messaging) return minute == 10 || (minute > 10 && (minute - 10) % 15 == 0);
        return minute > 0 && minute % 20 == 0;
    }

    /** urgent = something shuts on the next step, so the usual pause between popups doesn't apply. */
    void show(String target, String title, String body, boolean offerCall, boolean urgent) {
        long now = SystemClock.uptimeMillis();
        if (!urgent && now - lastAt < GAP_MS) return;
        if (Rules.emergencyActive(svc) || inCall()) return;
        remove();
        lastAt = now;
        try {
            LinearLayout col = Ui.column(svc);
            int p = Ui.dp(svc, 18);
            col.setPadding(p, p, p, Ui.dp(svc, 12));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFFF7F4EF);
            bg.setCornerRadius(Ui.dp(svc, 18));
            bg.setStroke(Ui.dp(svc, 1), 0xFF2F5D8A);
            col.setBackground(bg);
            col.setElevation(Ui.dp(svc, 8));
            col.addView(dark(Ui.text(svc, title, 18, true, false)));
            if (!body.isEmpty()) col.addView(dark(Ui.text(svc, body, 15, false, false)));
            String thing = oneThing();
            if (!thing.isEmpty()) col.addView(dark(Ui.text(svc, "Today's one thing: " + thing, 15, false, false)));

            LinearLayout row = new LinearLayout(svc);
            Button close = Ui.primary(svc, "Close it");
            close.setOnClickListener(v -> {
                GateLog.add(svc, GateLog.NUDGE_CLOSED, target, null, 0);
                remove();
                svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
            });
            row.addView(close, new LinearLayout.LayoutParams(0, -2, 1f));
            if (offerCall) {
                Button call = Ui.secondary(svc, "Call someone");
                call.setOnClickListener(v -> {
                    remove();
                    try {
                        svc.startActivity(new Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (Throwable t) {
                        Diag.e(svc, "open the phone app", t);
                    }
                });
                row.addView(call, new LinearLayout.LayoutParams(0, -2, 1f));
            }
            Button on = Ui.secondary(svc, "Carry on");
            on.setOnClickListener(v -> remove());
            row.addView(on, new LinearLayout.LayoutParams(0, -2, 1f));
            col.addView(row, Ui.lp(svc, 6));

            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    svc.getResources().getDisplayMetrics().widthPixels - Ui.dp(svc, 24),
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            lp.y = Ui.dp(svc, 96);
            svc.getSystemService(WindowManager.class).addView(col, lp);
            card = col;
            GateLog.add(svc, GateLog.NUDGE, target, title, 0);
            handler.postDelayed(hide, SHOW_MS);
        } catch (Throwable t) {
            card = null;
            Diag.e(svc, "show popup", t);
        }
    }

    private static android.widget.TextView dark(android.widget.TextView t) {
        t.setTextColor(0xFF2B2622); // the card is light in both themes
        return t;
    }

    void remove() {
        handler.removeCallbacks(hide);
        if (card == null) return;
        try {
            svc.getSystemService(WindowManager.class).removeView(card);
        } catch (Throwable t) {
            Diag.e(svc, "remove popup", t);
        }
        card = null;
    }

    private String oneThing() {
        OsDay d = OsDay.today(svc);
        if (d != null) return d.outcome;
        if (!Rules.today().equals(Rules.st(svc).getString("pDay", ""))) return "";
        return Rules.st(svc).getString("p1", "").trim();
    }

    private boolean inCall() {
        AudioManager am = svc.getSystemService(AudioManager.class);
        int m = am == null ? AudioManager.MODE_NORMAL : am.getMode();
        return m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_IN_COMMUNICATION
                || m == AudioManager.MODE_RINGTONE;
    }
}
