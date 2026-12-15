package com.gmpapadopoulos.gate;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

/** Opens a person's WhatsApp chat straight away, without the gate in the way. */
final class Chats {

    static void openWhatsApp(Context c, String pkg, String digits) {
        String p = pkg != null && pkg.startsWith("com.whatsapp") ? pkg : "com.whatsapp";
        GateService.passOnce.put(p, System.currentTimeMillis() + 8000);
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + digits))
                .setPackage(p).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(i);
        } catch (Throwable t) {
            try {
                c.startActivity(i.setPackage(null));
            } catch (Throwable ignored) {
            }
        }
    }

    private Chats() {}
}
