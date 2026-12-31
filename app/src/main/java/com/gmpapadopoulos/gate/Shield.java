package com.gmpapadopoulos.gate;

import android.accessibilityservice.AccessibilityService;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;

/**
 * An invisible pane over Android's Settings for the moment in which Gate finds out which page has
 * just opened. Without it a quick finger can press a switch before the page is closed again. A
 * second one holds back the next swipe in a feed.
 */
final class Shield {

    private final AccessibilityService svc;
    private final Handler handler;
    private final Runnable down = this::lower;
    private View pane;

    Shield(AccessibilityService svc, Handler handler) {
        this.svc = svc;
        this.handler = handler;
    }

    /** Everything happens on the handler's own thread, because a window belongs to one thread. */
    private void there(Runnable r) {
        if (Looper.myLooper() == handler.getLooper()) r.run();
        else handler.post(r);
    }

    void up(long ms) {
        there(() -> raise(ms));
    }

    void down() {
        there(this::lower);
    }

    private void raise(long ms) {
        handler.removeCallbacks(down);
        handler.postDelayed(down, ms);
        if (pane != null) return;
        try {
            View v = new View(svc);
            v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSPARENT);
            lp.setTitle("Gate shield");
            svc.getSystemService(WindowManager.class).addView(v, lp);
            pane = v;
        } catch (Throwable t) {
            Diag.e(svc, "cover a page", t);
        }
    }

    private void lower() {
        handler.removeCallbacks(down);
        if (pane == null) return;
        try {
            svc.getSystemService(WindowManager.class).removeViewImmediate(pane);
        } catch (Throwable t) {
            Diag.e(svc, "uncover a page", t);
        }
        pane = null;
    }
}
