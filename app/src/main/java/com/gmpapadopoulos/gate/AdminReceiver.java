package com.gmpapadopoulos.gate;

import android.app.admin.DeviceAdminReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Uninstall protection. While Gate is a device admin, Android itself refuses to uninstall it, stop
 * it, pause it or clear its data, from anywhere. Gate asks for no other admin powers.
 */
public class AdminReceiver extends DeviceAdminReceiver {

    @Override
    public void onEnabled(Context c, Intent intent) {
        Diag.log(c, "Uninstall protection on");
        Keeper.armed(c);
    }

    @Override
    public void onDisabled(Context c, Intent intent) {
        Diag.log(c, "Uninstall protection off");
    }

    @Override
    public CharSequence onDisableRequested(Context c, Intent intent) {
        return "After this Gate can be removed in two taps. The way to do it on purpose is in Gate: Health, Remove Gate.";
    }
}
