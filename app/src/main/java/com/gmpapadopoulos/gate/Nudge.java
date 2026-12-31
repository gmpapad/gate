package com.gmpapadopoulos.gate;

import android.accessibilityservice.AccessibilityService;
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
        if (Locks.on(svc, Locks.EMERGENCY) || inCall()) return;
        remove();
        lastAt = now;
        try {
            LinearLayout col = Ui.column(svc);
            int p = Ui.dp(svc, 18);
            col.setPadding(p, p, p, Ui.dp(svc, 12));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(svc.getColor(R.color.paper));
            bg.setCornerRadius(Ui.dp(svc, 18));
            bg.setStroke(Ui.dp(svc, 1), svc.getColor(R.color.accent));
            col.setBackground(bg);
            col.setElevation(Ui.dp(svc, 8));
            col.addView(Ui.text(svc, title, 18, true, false));
            if (!body.isEmpty()) col.addView(Ui.text(svc, body, 15, false, false));
            String thing = Rules.oneThing(svc);
            if (!thing.isEmpty()) col.addView(Ui.text(svc, "Today's one thing: " + thing, 15, false, false));

            LinearLayout row = new LinearLayout(svc);
            Button close = Ui.primary(svc, "Close it");
            close.setTextSize(15);
            close.setMinHeight(Ui.dp(svc, 54));
            close.setOnClickListener(v -> {
                GateLog.add(svc, GateLog.NUDGE_CLOSED, target, null, 0);
                remove();
                svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
            });
            row.addView(close, new LinearLayout.LayoutParams(0, -2, 1f));
            if (offerCall) {
                Button call = Ui.secondary(svc, "Call");
                call.setOnClickListener(v -> {
                    remove();
                    Ui.dial(svc, null);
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
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL; // never over the keyboard
            lp.y = Ui.dp(svc, 56);
            svc.getSystemService(WindowManager.class).addView(col, lp);
            card = col;
            GateLog.add(svc, GateLog.NUDGE, target, title, 0);
            handler.postDelayed(hide, SHOW_MS);
        } catch (Throwable t) {
            card = null;
            Diag.e(svc, "show popup", t);
        }
    }

    boolean showing() {
        return card != null;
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

    private boolean inCall() {
        AudioManager am = svc.getSystemService(AudioManager.class);
        int m = am == null ? AudioManager.MODE_NORMAL : am.getMode();
        return m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_IN_COMMUNICATION
                || m == AudioManager.MODE_RINGTONE;
    }
}
