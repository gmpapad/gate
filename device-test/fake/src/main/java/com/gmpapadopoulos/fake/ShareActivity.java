package com.gmpapadopoulos.fake;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;

/**
 * Like "share to Keep": filled in, and kept by pressing Save or by going back. How it looks is set
 * with "settings put global fake_keep ...", because nobody but the real Keep knows how it looks:
 * save (a button that says so), icon (a button without a name), dead (Save that does nothing),
 * choose (asks for a new note or an old one first), lost (looks saved, but never arrives),
 * signin (a page that isn't the note at all).
 */
public class ShareActivity extends Activity {
    private EditText text;
    private String look;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        look = Settings.Global.getString(getContentResolver(), "fake_keep");
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(60, 300, 60, 60);
        text = new EditText(this);
        if ("signin".equals(look)) {
            text.setHint("Choose an account");
            l.addView(text);
            setContentView(l);
            return;
        }
        if ("choose".equals(look)) {
            for (String c : new String[]{"Create new note", "Add to existing note"}) {
                Button b1 = new Button(this);
                b1.setText(c);
                b1.setOnClickListener(v -> {
                    if (c.startsWith("Create")) editor();
                });
                l.addView(b1);
            }
            setContentView(l);
            return;
        }
        editor();
    }

    private void editor() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(60, 300, 60, 60);
        text = new EditText(this);
        text.setText(getIntent().getStringExtra(Intent.EXTRA_TEXT));
        l.addView(text);
        if ("icon".equals(look)) {
            l.addView(new ImageButton(this));
        } else {
            Button s = new Button(this);
            s.setText("Save");
            s.setOnClickListener(v -> {
                if (!"dead".equals(look)) keep();
            });
            l.addView(s);
        }
        setContentView(l);
    }

    private void keep() {
        String title = getIntent().getStringExtra(Intent.EXTRA_SUBJECT);
        if (!"lost".equals(look)) {
            String all = getSharedPreferences("notes", 0).getString("all", "");
            getSharedPreferences("notes", 0).edit().putString("all", title + "\n" + text.getText() + "\n\n" + all).commit();
            Log.i("FAKE", "keep saved: " + title + " | " + text.getText().toString().replace('\n', ' '));
        }
        finish();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (text.getText().length() == 0) finish(); // nothing in it yet
        else keep();
    }
}
