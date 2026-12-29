package com.gmpapadopoulos.gate;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.text.InputType;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Small helpers so the screens can be built in code, with no layout files. */
final class Ui {

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(c, 24);
        l.setPadding(pad, pad, pad, pad);
        return l;
    }

    /** A scrolling screen that keeps clear of the status bar, navigation bar and keyboard. */
    /**
     * The whole screen. The scrolling part itself gets smaller when the keyboard comes up, because
     * only then does Android keep the line you are writing in sight.
     */
    static View screen(Context c, LinearLayout content) {
        ScrollView sv = new ScrollView(c);
        sv.setFillViewport(true);
        sv.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sv.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t < ob - ot) sv.post(() -> showCursor(sv));
        });
        FrameLayout frame = new FrameLayout(c);
        frame.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        insets(frame);
        return frame;
    }

    private static void showCursor(ScrollView sv) {
        View f = sv.findFocus();
        if (f == null) return;
        Rect line = new Rect();
        f.getFocusedRect(line); // in a text field, the line with the cursor
        line.bottom += dp(sv.getContext(), 80); // and the button under it
        f.requestRectangleOnScreen(line, true);
    }

    static void insets(View v) {
        v.setOnApplyWindowInsetsListener((view, ins) -> {
            Insets i = ins.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.ime()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(i.left, i.top, i.right, i.bottom);
            return WindowInsets.CONSUMED;
        });
    }

    static TextView text(Context c, CharSequence s, float sp, boolean bold, boolean muted) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(c.getColor(R.color.ink));
        if (bold) t.setTypeface(sp >= 24 ? Typeface.create(Typeface.SERIF, Typeface.BOLD) : Typeface.DEFAULT_BOLD);
        if (muted) t.setAlpha(0.72f);
        t.setPadding(0, dp(c, 5), 0, dp(c, 5));
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    static TextView header(Context c, String s) {
        TextView t = text(c, s, 19, true, false);
        t.setPadding(0, dp(c, 28), 0, dp(c, 4));
        return t;
    }

    static Button primary(Context c, String s) {
        return button(c, s, 17, R.color.blue, Color.WHITE);
    }

    static Button secondary(Context c, String s) {
        return button(c, s, 15, R.color.soft, c.getColor(R.color.ink));
    }

    private static Button button(Context c, String s, float sp, int fill, int ink) {
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        int[][] states = {{-android.R.attr.state_enabled}, {}};
        b.setTextColor(new ColorStateList(states, new int[]{c.getColor(R.color.off_text), ink}));
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(c, 14));
        shape.setColor(new ColorStateList(states, new int[]{c.getColor(R.color.off), c.getColor(fill)}));
        int gap = dp(c, 4);
        b.setBackground(new InsetDrawable(
                new RippleDrawable(ColorStateList.valueOf(ink & 0x00FFFFFF | 0x30000000), shape, null),
                dp(c, 2), gap, dp(c, 2), gap));
        b.setPadding(dp(c, 12), dp(c, 12), dp(c, 12), dp(c, 12));
        b.setMinHeight(dp(c, sp > 16 ? 60 : 54));
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setStateListAnimator(null);
        return b;
    }

    static EditText field(Context c, String hint, boolean multiLine, boolean number) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        if (number) {
            e.setInputType(InputType.TYPE_CLASS_NUMBER);
        } else if (multiLine) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            e.setMinLines(3);
        }
        return e;
    }

    /** For real writing: capitals, suggestions and corrections. Other fields hold names and addresses. */
    static EditText prose(EditText e) {
        int lines = e.getMinLines();
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        if (lines > 0) e.setMinLines(lines);
        return e;
    }

    static LinearLayout.LayoutParams lp(Context c, int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(c, topDp);
        return p;
    }

    static String label(Context c, String pkg) {
        if (pkg == null) return "";
        try {
            PackageManager pm = c.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Throwable t) {
            return pkg;
        }
    }

    static boolean installed(Context c, String pkg) {
        try {
            c.getPackageManager().getApplicationInfo(pkg, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Opens the phone app, with this person's number filled in if there is one. */
    static void dial(Context c, String digits) {
        Intent i = new Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (digits != null) i.setData(Uri.fromParts("tel", digits, null));
        start(c, i);
    }

    /** Starts something and says so in the log if that fails. */
    static boolean start(Context c, Intent i) {
        try {
            c.startActivity(i);
            return true;
        } catch (Throwable t) {
            Diag.e(c, "open " + (i.getPackage() != null ? i.getPackage() : i.getAction()), t);
            return false;
        }
    }

    static void home(Context c) {
        start(c, new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    /** One button per basic app that is installed: phone, camera, maps, Keep. */
    static LinearLayout basics(Context c) {
        LinearLayout row = new LinearLayout(c);
        for (String[] q : Config.QUICK) {
            for (int i = 1; i < q.length; i++) {
                Intent open = c.getPackageManager().getLaunchIntentForPackage(q[i]);
                if (open == null) continue;
                Button b = secondary(c, q[0]);
                b.setOnClickListener(v -> start(c, open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
                row.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                break;
            }
        }
        return row;
    }

    /** Your people with a number, as call buttons. "Call someone" when there are none. */
    static void addCallButtons(Context c, LinearLayout col, Runnable after) {
        int n = 0;
        for (String[] p : Config.get(c).vips) {
            Button b = secondary(c, "Call " + p[0]);
            b.setOnClickListener(v -> {
                dial(c, p[1]);
                if (after != null) after.run();
            });
            col.addView(b, lp(c, 6));
            if (++n == 3) return;
        }
        if (n > 0) return;
        Button b = secondary(c, "Call someone instead");
        b.setOnClickListener(v -> {
            dial(c, null);
            if (after != null) after.run();
        });
        col.addView(b, lp(c, 6));
    }

    /** One line from your own "instead" list, a different one every ten minutes. */
    static String instead(Context c) {
        java.util.List<String> l = Config.get(c).instead;
        if (l.isEmpty()) return "";
        return l.get((int) (System.currentTimeMillis() / 600_000 % l.size()));
    }

    static int parseInt(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private Ui() {}
}
