package com.gmpapadopoulos.gate;

import android.content.ComponentName;
import android.content.Context;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;

import java.util.List;

/**
 * Stops sound and picture-in-picture video from an app whose time is up. Closing its screen isn't
 * enough, a video would carry on in a corner. Only that app is paused, never your music.
 */
final class Media {

    static boolean playing(Context c, String pkg) {
        return find(c, pkg) != null;
    }

    static void pause(Context c, String pkg) {
        MediaController m = find(c, pkg);
        if (m == null) return;
        m.getTransportControls().pause();
        Diag.log(c, "Paused what " + pkg + " was playing");
    }

    private static MediaController find(Context c, String pkg) {
        if (NotifWatcher.instance == null || pkg == null) return null; // needs notification access
        try {
            List<MediaController> all = c.getSystemService(MediaSessionManager.class)
                    .getActiveSessions(new ComponentName(c, NotifWatcher.class));
            for (MediaController m : all) {
                PlaybackState s = m.getPlaybackState();
                if (pkg.equals(m.getPackageName()) && s != null
                        && (s.getState() == PlaybackState.STATE_PLAYING
                        || s.getState() == PlaybackState.STATE_BUFFERING)) return m;
            }
        } catch (Throwable t) {
            Diag.e(c, "look for playing media", t);
        }
        return null;
    }

    private Media() {}
}
