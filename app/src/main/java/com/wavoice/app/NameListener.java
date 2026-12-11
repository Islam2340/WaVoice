package com.wavoice.app;

import android.app.Notification;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

public class NameListener extends NotificationListenerService {

    static boolean isIgnoredSummary(String s) {
        if (s == null) return true;
        String t = s.trim();
        if (t.isEmpty()) return true;
        String l = t.toLowerCase();
        return l.contains("новых сообщений") || l.contains("новое сообщение")
                || l.contains("new messages") || l.contains("checking for new messages");
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            String pkg = sbn.getPackageName();
            if (!"com.whatsapp".equals(pkg) && !"com.whatsapp.w4b".equals(pkg)) return;
            if (!Store.prefs(this).getBoolean("names_on", true)) return;
            Notification n = sbn.getNotification();
            if (n == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
            Bundle e = n.extras;
            if (e == null) return;

            CharSequence title = e.getCharSequence(Notification.EXTRA_TITLE);
            String chat = title == null ? "" : title.toString();

            boolean handled = false;
            Parcelable[] msgs = e.getParcelableArray(Notification.EXTRA_MESSAGES);
            if (msgs != null && msgs.length > 0) {
                handled = true;
                for (Parcelable m : msgs) {
                    if (!(m instanceof Bundle)) continue;
                    Bundle b = (Bundle) m;
                    CharSequence text = b.getCharSequence("text");
                    if (text == null || isIgnoredSummary(text.toString())) continue;
                    long t = b.getLong("time", sbn.getPostTime());
                    CharSequence s = b.getCharSequence("sender");
                    String name = (s == null || s.length() == 0) ? chat : s.toString();
                    Store.add(this, t, name, chat, text.toString());
                }
            }
            if (!handled) {
                CharSequence text = e.getCharSequence(Notification.EXTRA_TEXT);
                if (text != null && !isIgnoredSummary(text.toString())) {
                    Store.add(this, sbn.getPostTime(), chat, chat, text.toString());
                }
            }
        } catch (Exception ignored) {
        }
    }
}
