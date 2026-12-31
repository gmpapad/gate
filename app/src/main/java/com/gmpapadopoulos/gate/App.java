package com.gmpapadopoulos.gate;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;

/** Holds the application context, so the clock and the rules don't need one passed everywhere. */
public class App extends Application {

    @SuppressLint("StaticFieldLeak") // the application itself, alive as long as the process
    static Context ctx;

    /** One of Gate's stopping screens is in front, even if Android hasn't drawn it yet. */
    static volatile boolean screenUp;

    @Override
    public void onCreate() {
        super.onCreate();
        ctx = this;
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            private boolean stops(Activity a) {
                return a instanceof GateActivity || a instanceof NightActivity
                        || a instanceof CooldownActivity || a instanceof MorningActivity;
            }

            @Override public void onActivityResumed(Activity a) { if (stops(a)) screenUp = true; }
            @Override public void onActivityPaused(Activity a) { if (stops(a)) screenUp = false; }
            @Override public void onActivityCreated(Activity a, Bundle b) { }
            @Override public void onActivityStarted(Activity a) { }
            @Override public void onActivityStopped(Activity a) { }
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
            @Override public void onActivityDestroyed(Activity a) { }
        });
        Upgrade.run(this);
        OsDay.load(this, null);
        Modes.tidy(this);
        Keeper.watch(this);
        Keeper.repair(this);
        Steps.watch(this);
    }
}
