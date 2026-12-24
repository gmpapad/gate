package com.gmpapadopoulos.fake;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

/** Like Keep's "new note" screen: filled in, but nothing is kept until Save is pressed. */
public class ShareActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(60, 300, 60, 60);
        EditText e = new EditText(this);
        e.setText(getIntent().getStringExtra(Intent.EXTRA_TEXT));
        l.addView(e);
        Button s = new Button(this);
        s.setText("Save");
        s.setOnClickListener(v -> {
            Log.i("FAKE", "keep saved: " + getIntent().getStringExtra(Intent.EXTRA_SUBJECT) + " | "
                    + e.getText().toString().replace('\n', ' '));
            finish();
        });
        l.addView(s);
        setContentView(l);
    }
}
