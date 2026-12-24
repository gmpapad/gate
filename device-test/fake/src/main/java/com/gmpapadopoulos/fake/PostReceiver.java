package com.gmpapadopoulos.fake;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** am broadcast ... --es what msg|call|clear --es from Maria --ei n 1 */
public class PostReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("m", "Messages", NotificationManager.IMPORTANCE_HIGH));
        String what = i.getStringExtra("what");
        String from = i.getStringExtra("from");
        if ("clear".equals(what)) {
            nm.cancelAll();
            return;
        }
        PendingIntent open = PendingIntent.getActivity(c, 1, new Intent(c,
                "call".equals(what) ? VoipActivity.class : MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Person p = new Person.Builder().setName(from).build();
        Notification.Builder b = new Notification.Builder(c, "m")
                .setSmallIcon(android.R.drawable.ic_dialog_email).setContentIntent(open);
        if ("call".equals(what)) {
            b.setContentTitle(from).setContentText("Incoming call").setCategory(Notification.CATEGORY_CALL).setOngoing(true);
            nm.notify(2, b.build());
            return;
        }
        Notification.MessagingStyle st = new Notification.MessagingStyle(new Person.Builder().setName("Me").build());
        int n = i.getIntExtra("n", 1);
        for (int k = 0; k < n; k++) st.addMessage("hello " + k, System.currentTimeMillis(), p);
        nm.notify(from.hashCode(), b.setStyle(st).setCategory(Notification.CATEGORY_MESSAGE).build());
    }
}
