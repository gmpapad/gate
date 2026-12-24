package com.gmpapadopoulos.gate;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

/** Links that leave Gate. */
final class Chats {

    /** Opens your Michalis OS dashboard. */
    static void openOs(Context c) {
        String url = Config.osUrl(c);
        if (url.isEmpty()) return;
        if (!url.startsWith("http")) url = "https://" + url;
        Ui.start(c, new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private Chats() {}
}
