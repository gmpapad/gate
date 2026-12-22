package com.gmpapadopoulos.gate;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.provider.Settings;

/**
 * The grey screen. Gate turns the colour-correction setting to monochrome and remembers what it
 * was before, so it can put exactly that back. {@link #step} holds the decision and has no Android
 * calls, so it can be tested.
 */
final class Gray {

    private static final String ENABLED = "accessibility_display_daltonizer_enabled";
    private static final String MODE = "accessibility_display_daltonizer";

    /** What Gate remembers: whether it switched grey on, and the settings from before. */
    static final class State {
        final boolean ours;
        final int prevOn;
        final int prevMode;

        State(boolean ours, int prevOn, int prevMode) {
            this.ours = ours;
            this.prevOn = prevOn;
            this.prevMode = prevMode;
        }
    }

    /** What to write (null means leave it alone) and what to remember afterwards. */
    static final class Result {
        Integer setEnabled;
        Integer setMode;
        State next;
    }

    static Result step(boolean want, State s, int on, int mode) {
        Result r = new Result();
        if (want) {
            r.next = s.ours ? s : new State(true, on, mode);
            if (mode != 0) r.setMode = 0;
            if (on != 1) r.setEnabled = 1;
        } else if (s.ours) {
            if (s.prevMode != -1) r.setMode = s.prevMode;
            r.setEnabled = s.prevOn;
            r.next = new State(false, s.prevOn, s.prevMode);
        } else {
            r.next = s;
        }
        return r;
    }

    static boolean canWrite(Context c) {
        return c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                == PackageManager.PERMISSION_GRANTED;
    }

    /** At least one of the two ways to make the screen grey is available. */
    static boolean possible(Context c) {
        return canWrite(c) || GrayMode.usable(c);
    }

    static boolean ours(Context c) {
        return Rules.st(c).getBoolean("grayByGate", false);
    }

    /** want = true turns grey on (once, remembering the old settings); false puts them back. */
    static void apply(Context c, boolean want) {
        GrayMode.apply(c, want); // Android 15 and later, no adb needed
        if (!canWrite(c)) return;
        SharedPreferences st = Rules.st(c);
        State s = new State(st.getBoolean("grayByGate", false),
                st.getInt("grayPrevOn", 0), st.getInt("grayPrevMode", -1));
        ContentResolver cr = c.getContentResolver();
        try {
            int on = Settings.Secure.getInt(cr, ENABLED, 0);
            int mode = Settings.Secure.getInt(cr, MODE, -1);
            Result r = step(want, s, on, mode);
            if (r.setMode != null) Settings.Secure.putInt(cr, MODE, r.setMode);
            if (r.setEnabled != null) Settings.Secure.putInt(cr, ENABLED, r.setEnabled);
            if (r.setMode != null || r.setEnabled != null) {
                Diag.log(c, (want ? "Grey put back on" : "Original colours restored")
                        + " (was filter=" + on + ", mode=" + mode + ")");
            }
            st.edit().putBoolean("grayByGate", r.next.ours)
                    .putInt("grayPrevOn", r.next.prevOn)
                    .putInt("grayPrevMode", r.next.prevMode).apply();
        } catch (Throwable t) {
            Diag.e(c, "grey screen", t);
        }
    }

    private Gray() {}
}
