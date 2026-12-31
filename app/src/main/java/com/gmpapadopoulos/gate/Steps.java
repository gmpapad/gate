package com.gmpapadopoulos.gate;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/**
 * A walk ends the long break sooner. In a review of studies on heavy phone use, exercise did well
 * (from few studies), and it takes you away from the chair where the loop began. Without the permission, or
 * without the sensor, the break simply takes its twenty minutes.
 */
final class Steps implements SensorEventListener {

    /** Seven or eight minutes on foot. */
    static final int ENOUGH = 700;

    private static Steps running;
    private final Context c;

    private Steps(Context c) {
        this.c = c;
    }

    private static Sensor sensor(Context c) {
        SensorManager m = c.getSystemService(SensorManager.class);
        return m == null ? null : m.getDefaultSensor(Sensor.TYPE_STEP_COUNTER);
    }

    static boolean allowed(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED;
    }

    /** There is a sensor, but Gate may not read it yet. */
    static boolean canAsk(Context c) {
        return sensor(c) != null && !allowed(c);
    }

    /** Steps since the break began, or -1 while nothing is being counted. */
    static synchronized int done(Context c) {
        return running == null ? -1 : Rules.st(c).getInt("stepsDone", 0);
    }

    /** Starts counting if a long break is on. Safe to call at any time. */
    static synchronized void watch(Context ctx) {
        Context c = ctx.getApplicationContext();
        if (running != null || !Rules.longBreak(c) || !allowed(c)) return;
        try {
            Sensor s = sensor(c);
            if (s == null) return;
            Steps l = new Steps(c);
            if (c.getSystemService(SensorManager.class).registerListener(l, s, SensorManager.SENSOR_DELAY_NORMAL)) running = l;
        } catch (Throwable t) {
            Diag.e(c, "count steps", t);
        }
    }

    private static synchronized void stop(Context c) {
        if (running != null) c.getSystemService(SensorManager.class).unregisterListener(running);
        running = null;
    }

    /** The sensor counts all steps since the phone was started, so the first value is the mark. */
    static int since(float from, float now) {
        return now < from ? 0 : Math.round(now - from);
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        try {
            if (!Rules.longBreak(c)) {
                stop(c);
                return;
            }
            SharedPreferences st = Rules.st(c);
            float from = st.getFloat("stepsFrom", -1);
            if (from < 0 || e.values[0] < from) { // the first value, or the phone was restarted
                st.edit().putFloat("stepsFrom", e.values[0]).putInt("stepsDone", 0).apply();
                return;
            }
            int n = since(from, e.values[0]);
            st.edit().putInt("stepsDone", n).apply();
            if (n < ENOUGH) return;
            Locks.clear(c, Locks.BREAK);
            Diag.log(c, "Long break ended by walking");
            stop(c);
        } catch (Throwable t) {
            Diag.e(c, "count steps", t);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // A step more or less doesn't matter.
    }
}
