package com.wavoice.app;

import android.app.Notification;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

public class NameListener extends NotificationListenerService {

    static boolean isAudio(String s) {
        if (s == null || s.length() > 60) return false;
        String l = s.toLowerCase();
        return s.contains("\uD83C\uDFA4") || s.contains("\uD83C\uDFA7") || s.contains("\uD83C\uDFB5")
                || l.contains("голосов") || l.contains("voice message")
                || l.contains("аудио") || l.contains("audio");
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
                    if (text == null || !isAudio(text.toString())) continue;
                    long t = b.getLong("time", sbn.getPostTime());
                    CharSequence s = b.getCharSequence("sender");
                    String name = (s == null || s.length() == 0) ? chat : s.toString();
                    Store.add(this, t, name, chat);
                }
            }
            if (!handled) {
                CharSequence text = e.getCharSequence(Notification.EXTRA_TEXT);
                if (text != null && isAudio(text.toString())) {
                    Store.add(this, sbn.getPostTime(), chat, chat);
                }
            }
        } catch (Exception ignored) {
        }
    }
}
