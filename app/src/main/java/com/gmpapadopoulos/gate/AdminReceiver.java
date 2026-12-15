package com.gmpapadopoulos.gate;

import android.app.admin.DeviceAdminReceiver;
import android.content.Context;
import android.content.Intent;

/** Uninstall protection. While it's on, Gate can't be uninstalled until you turn this off in Settings. */
public class AdminReceiver extends DeviceAdminReceiver {
    @Override
    public CharSequence onDisableRequested(Context context, Intent intent) {
        return "This turns off Gate's uninstall protection. Worth checking it's you deciding, not the urge.";
    }
}
