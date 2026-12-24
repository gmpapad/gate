package com.gmpapadopoulos.driver;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.graphics.Rect;
import android.os.Bundle;
import android.util.Base64;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import org.json.JSONArray;
import org.json.JSONObject;

/** Prints every visible node of every window as JSON. */
public class Dump extends Instrumentation {
    private final JSONArray out = new JSONArray();

    @Override
    public void onCreate(Bundle args) {
        super.onCreate(args);
        start();
    }

    @Override
    public void onStart() {
        Bundle r = new Bundle();
        try {
            UiAutomation ua = getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
            AccessibilityServiceInfo info = ua.getServiceInfo();
            info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                    | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                    | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
            ua.setServiceInfo(info);
            Thread.sleep(250);
            for (AccessibilityWindowInfo w : ua.getWindows()) {
                walk(w.getRoot(), w.getType(), 0);
            }
            r.putString("dump", Base64.encodeToString(out.toString().getBytes("UTF-8"), Base64.NO_WRAP));
        } catch (Throwable t) {
            r.putString("error", t.toString());
        }
        finish(Activity.RESULT_OK, r);
    }

    private void walk(AccessibilityNodeInfo n, int win, int depth) throws Exception {
        if (n == null || depth > 45 || out.length() > 1500) return;
        Rect b = new Rect();
        n.getBoundsInScreen(b);
        if (n.getText() != null || n.getContentDescription() != null || n.isClickable()) {
            JSONObject o = new JSONObject();
            o.put("p", String.valueOf(n.getPackageName()));
            o.put("w", win);
            o.put("c", String.valueOf(n.getClassName()));
            if (n.getText() != null) o.put("t", n.getText().toString());
            if (n.getContentDescription() != null) o.put("d", n.getContentDescription().toString());
            if (n.getViewIdResourceName() != null) o.put("i", n.getViewIdResourceName());
            o.put("k", n.isClickable());
            o.put("e", n.isEnabled());
            o.put("v", n.isVisibleToUser());
            o.put("b", new JSONArray(new int[]{b.left, b.top, b.right, b.bottom}));
            out.put(o);
        }
        for (int i = 0; i < n.getChildCount(); i++) walk(n.getChild(i), win, depth + 1);
    }
}
