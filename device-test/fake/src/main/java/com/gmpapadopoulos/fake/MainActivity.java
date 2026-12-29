package com.gmpapadopoulos.fake;

import android.app.Activity;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;

public class MainActivity extends Activity {
    private MediaSession session;
    private TextView text;

    @Override
    protected void onResume() {
        super.onResume(); // Keep's list of notes
        text.setText("INSIDE " + getPackageName() + "\n" + getSharedPreferences("notes", 0).getString("all", ""));
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        TextView t = new TextView(this);
        t.setText("INSIDE " + getPackageName());
        t.setTextSize(28);
        t.setPadding(60, 400, 60, 60);
        text = t;
        setContentView(t);
        if (getIntent().getBooleanExtra("play", false)) {
            session = new MediaSession(getApplicationContext(), "fake");
            session.setCallback(new MediaSession.Callback() {
                @Override public void onPause() {
                    Log.i("FAKE", "media paused " + getPackageName());
                    state(PlaybackState.STATE_PAUSED);
                }
            });
            state(PlaybackState.STATE_PLAYING);
            session.setActive(true);
        }
    }

    private void state(int s) {
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE)
                .setState(s, 0, 1f).build());
    }
}
