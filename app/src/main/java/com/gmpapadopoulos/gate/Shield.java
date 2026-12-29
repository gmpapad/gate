package com.gmpapadopoulos.gate;

import android.accessibilityservice.AccessibilityService;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.view.View;
import android.view.WindowManager;

/**
 * An invisible pane over Android's Settings for the moment in which Gate finds out which page has
 * just opened. Without it a quick finger can press a switch before the page is closed again.
 */
final class Shield {

    private final AccessibilityService svc;
    private final Handler handler;
    private final Runnable down = this::down;
    private View pane;

    Shield(AccessibilityService svc, Handler handler) {
        this.svc = svc;
        this.handler = handler;
    }

    void up(long ms) {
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
            Diag.e(svc, "cover a page of Settings", t);
        }
    }

    void down() {
        handler.removeCallbacks(down);
        if (pane == null) return;
        try {
            svc.getSystemService(WindowManager.class).removeViewImmediate(pane);
        } catch (Throwable t) {
            Diag.e(svc, "uncover Settings", t);
        }
        pane = null;
    }
}
