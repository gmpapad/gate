package com.gmpapadopoulos.gate;

import android.annotation.SuppressLint;
import android.app.Application;
import android.content.Context;

/** Holds the application context, so the clock and the rules don't need one passed everywhere. */
public class App extends Application {

    @SuppressLint("StaticFieldLeak") // the application itself, alive as long as the process
    static Context ctx;

    @Override
    public void onCreate() {
        super.onCreate();
        ctx = this;
        Upgrade.run(this);
        Modes.tidy(this);
        Keeper.watch(this);
    }
}
