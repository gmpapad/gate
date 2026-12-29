package com.gmpapadopoulos.gate;

import android.app.admin.DeviceAdminReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Uninstall protection. While Gate is a device admin, Android itself refuses to uninstall it, stop
 * it, pause it or clear its data, from anywhere. Gate asks for no other admin powers.
 */
public class AdminReceiver extends DeviceAdminReceiver {

    /** Android shows this in a question of its own, which is how Gate recognises that one. */
    static final String WARNING = "After this Gate can be removed in two taps. The way to do it on purpose is in "
            + "Gate: Health, Remove Gate.";

    @Override
    public void onEnabled(Context c, Intent intent) {
        Diag.log(c, "Uninstall protection on");
        Keeper.grace();
        Keeper.armed(c);
    }

    @Override
    public void onDisabled(Context c, Intent intent) {
        Diag.log(c, "Uninstall protection off");
    }

    @Override
    public CharSequence onDisableRequested(Context c, Intent intent) {
        // Android asks this the moment "Deactivate" is pressed, before it shows its own question.
        GateService g = GateService.instance;
        if (g != null && Keeper.protecting(c)) g.closeSettings("Deactivate was pressed", true);
        return WARNING;
    }
}
