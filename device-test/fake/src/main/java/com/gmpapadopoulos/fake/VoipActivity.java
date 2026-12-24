package com.gmpapadopoulos.fake;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

/** The in-call screen. */
public class VoipActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        TextView t = new TextView(this);
        t.setText("CALL SCREEN " + getPackageName());
        t.setTextSize(28);
        t.setPadding(60, 400, 60, 60);
        setContentView(t);
    }
}
