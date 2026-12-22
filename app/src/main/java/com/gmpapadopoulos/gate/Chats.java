package com.gmpapadopoulos.gate;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

/** Links that leave Gate. */
final class Chats {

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
