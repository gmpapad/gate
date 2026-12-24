package com.gmpapadopoulos.gate;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Pick which apps sit behind the gate, and how. */
public class AppsActivity extends Activity {

    private final List<String[]> apps = new ArrayList<>(); // {package, label}
    private BaseAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        Ui.insets(root);

        LinearLayout head = Ui.column(this);
        head.setPadding(Ui.dp(this, 24), Ui.dp(this, 20), Ui.dp(this, 24), Ui.dp(this, 8));
        head.addView(Ui.text(this, "Apps behind the gate", 24, true, false));
        head.addView(Ui.text(this,
                "Tap an app to choose how it opens. "
                        + "\"Always open\" is for things you may need at any hour, like your bank or train app. "
                        + "Newly installed games, video and social apps start behind the gate.",
                14, false, true));
        root.addView(head);

        ListView list = new ListView(this);
        adapter = new BaseAdapter() {
            @Override
            public int getCount() { return apps.size(); }

            @Override
            public Object getItem(int position) { return apps.get(position); }

            @Override
            public long getItemId(int position) { return position; }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View v = convertView != null ? convertView
                        : getLayoutInflater().inflate(android.R.layout.simple_list_item_2, parent, false);
                TextView t1 = v.findViewById(android.R.id.text1);
                TextView t2 = v.findViewById(android.R.id.text2);
                String[] a = apps.get(position);
                t1.setText(a[1]);
                t2.setText(modeText(Config.get(AppsActivity.this).mode(a[0])));
                t2.setAlpha(0.72f);
                return v;
            }
        };
        list.setAdapter(adapter);
        loading = Ui.text(this, "Loading apps…", 15, false, true);
        loading.setPadding(Ui.dp(this, 24), Ui.dp(this, 8), Ui.dp(this, 24), 0);
        root.addView(loading);
        list.setOnItemClickListener((parent, view, position, id) -> choose(apps.get(position)));
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        load();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Rules.settingsClosed(this)) finish();
    }

    /** Installed apps that count as feeds, known ones and your own choices. */
    static List<String> gated(android.content.Context c) {
        List<String> l = new ArrayList<>();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo ri : c.getPackageManager().queryIntentActivities(launcher, 0)) {
            String p = ri.activityInfo.packageName;
            if (Config.get(c).mode(p) == Config.WAIT && !Config.NEVER_GATE.contains(p) && !l.contains(p)) l.add(p);
        }
        return l;
    }

    private TextView loading;

    /** Reads installed apps in the background; the list fills in when it's ready. */
    private void load() {
        final String me = getPackageName();
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            List<String[]> found = new ArrayList<>();
            String error = null;
            try {
                PackageManager pm = app.getPackageManager();
                Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                Set<String> seen = new HashSet<>();
                for (ResolveInfo ri : pm.queryIntentActivities(launcher, 0)) {
                    String p = ri.activityInfo.packageName;
                    if (p.equals(me) || Config.NEVER_GATE.contains(p) || Apps.isHome(app, p) || !seen.add(p)) continue;
                    found.add(new String[]{p, ri.loadLabel(pm).toString()});
                }
                Config.Snapshot s = Config.get(app);
                found.sort((a, b) -> {
                    boolean ga = s.mode(a[0]) == Config.WAIT || s.mode(a[0]) == Config.PEOPLE;
                    boolean gb = s.mode(b[0]) == Config.WAIT || s.mode(b[0]) == Config.PEOPLE;
                    if (ga != gb) return ga ? -1 : 1;
                    return a[1].toLowerCase(Locale.ROOT).compareTo(b[1].toLowerCase(Locale.ROOT));
                });
            } catch (Throwable t) {
                error = t.toString();
                Diag.e(app, "list apps", t);
            }
            final String err = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                apps.clear();
                apps.addAll(found);
                adapter.notifyDataSetChanged();
                if (err != null) loading.setText("Couldn't read the app list: " + err);
                else if (found.isEmpty()) loading.setText("No apps found.");
                else loading.setVisibility(View.GONE);
            });
        }, "gate-apps").start();
    }

    private String modeText(int mode) {
        if (mode == Config.PEOPLE) return "Messages: 3 openings in 10 minutes";
        if (mode == Config.WAIT) return "Feed: say why, wait " + Config.get(this).waitSec + " seconds, counts toward the daily minutes";
        if (mode == Config.ALWAYS) return "Always open, even at night";
        return "Opens normally";
    }

    private void choose(String[] app) {
        String[] items = {modeText(Config.OFF), modeText(Config.WAIT), modeText(Config.PEOPLE),
                modeText(Config.ALWAYS)};
        int current = Config.get(this).mode(app[0]);
        new AlertDialog.Builder(this)
                .setTitle(app[1])
                .setSingleChoiceItems(items, current, (d, which) -> {
                    if (Rules.settingsClosed(this)) { // they closed while this list was open
                        finish();
                        return;
                    }
                    Config.setMode(this, app[0], which);
                    adapter.notifyDataSetChanged();
                    d.dismiss();
                })
                .show();
    }
}
