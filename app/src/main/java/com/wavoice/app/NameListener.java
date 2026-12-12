package com.wavoice.app;

import android.app.Notification;
import android.app.Person;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.Locale;

public class NameListener extends NotificationListenerService {

    static boolean isAudio(String s) {
        if (s == null || s.length() > 60) return false;
        String l = s.toLowerCase(Locale.ROOT);
        return s.contains("\uD83C\uDFA4") || s.contains("\uD83C\uDFA7") || s.contains("\uD83C\uDFB5")
                || l.contains("голосов") || l.contains("voice message")
                || l.contains("аудио") || l.contains("audio");
    }

    static boolean isMedia(String s) {
        if (s == null || s.length() > 60) return false;
        String l = s.toLowerCase(Locale.ROOT);
        return s.contains("\uD83D\uDCF7") || s.contains("\uD83C\uDFA5") || s.contains("\uD83D\uDCF9")
                || s.contains("\uD83D\uDDBC")
                || l.contains("фото") || l.contains("photo") || l.contains("видео")
                || l.contains("video") || l.contains("gif") || l.contains("изображение")
                || l.contains("image");
    }

    // Убираем суффиксы вроде "(2 сообщения)" из заголовка группового уведомления WhatsApp
    static String cleanChat(String s) {
        if (s == null) return "";
        String t = s.trim();
        int p = t.lastIndexOf(" (");
        if (p > 0 && t.endsWith(")")) {
            String inside = t.substring(p + 2, t.length() - 1).toLowerCase(Locale.ROOT);
            if (!inside.isEmpty() && Character.isDigit(inside.charAt(0))
                    && (inside.contains("сообщ") || inside.contains("msg") || inside.contains("message"))) {
                return t.substring(0, p).trim();
            }
        }
        return t;
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            String pkg = sbn.getPackageName();
            if (!"com.whatsapp".equals(pkg) && !"com.whatsapp.w4b".equals(pkg)) return;
            SharedPreferences sp = Store.prefs(this);
            boolean namesOn = sp.getBoolean("names_on", true);
            boolean textOn = sp.getBoolean("text_on", true);
            if (!namesOn && !textOn) return;
            Notification n = sbn.getNotification();
            if (n == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
            Bundle e = n.extras;
            if (e == null) return;

            CharSequence conv = e.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);
            CharSequence title = (conv != null && conv.length() > 0)
                    ? conv : e.getCharSequence(Notification.EXTRA_TITLE);
            String chat = cleanChat(title == null ? "" : title.toString());

            boolean handled = false;
            Parcelable[] msgs = e.getParcelableArray(Notification.EXTRA_MESSAGES);
            if (msgs != null && msgs.length > 0) {
                handled = true;
                for (Parcelable m : msgs) {
                    if (!(m instanceof Bundle)) continue;
                    Bundle b = (Bundle) m;
                    CharSequence text = b.getCharSequence("text");
                    if (text == null) continue;
                    String ts = text.toString();
                    long t = b.getLong("time", sbn.getPostTime());
                    CharSequence s = b.getCharSequence("sender");
                    if ((s == null || s.length() == 0) && Build.VERSION.SDK_INT >= 28) {
                        Parcelable p = b.getParcelable("sender_person");
                        if (p instanceof Person) {
                            s = ((Person) p).getName();
                        }
                    }
                    String name = cleanChat((s == null || s.length() == 0) ? chat : s.toString());
                    if (namesOn) {
                        if (isAudio(ts)) Store.add(this, t, name, chat, 0);
                        else if (isMedia(ts)) Store.add(this, t, name, chat, 1);
                    }
                    if (textOn) Store.addText(this, t, name, chat, ts, false);
                }
            }
            if (!handled) {
                CharSequence text = e.getCharSequence(Notification.EXTRA_BIG_TEXT);
                if (text == null) text = e.getCharSequence(Notification.EXTRA_TEXT);
                if (text == null) return;
                String ts = text.toString();
                long t = sbn.getPostTime();
                if (namesOn) {
                    if (isAudio(ts)) Store.add(this, t, chat, chat, 0);
                    else if (isMedia(ts)) Store.add(this, t, chat, chat, 1);
                }
                if (textOn && Notification.CATEGORY_MESSAGE.equals(n.category)) {
                    Store.addText(this, t, chat, chat, ts, true);
                }
            }
        } catch (Exception ignored) {
        }
    }
}
