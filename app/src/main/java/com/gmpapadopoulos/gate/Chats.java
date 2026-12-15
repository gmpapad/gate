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

    /** Opens your Michalis OS dashboard. The Claude app, if it's gated, lets you through for ten minutes. */
    static void openOs(Context c) {
        String url = Config.osUrl(c);
        if (url.isEmpty()) return;
        if (!url.startsWith("http")) url = "https://" + url;
        GateService.openUntil.put("com.anthropic.claude", System.currentTimeMillis() + 10 * 60_000L);
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(i);
        } catch (Throwable ignored) {
        }
    }

    private Chats() {}
}
