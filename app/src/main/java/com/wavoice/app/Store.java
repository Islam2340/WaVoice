package com.wavoice.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;

final class Store {
    static class Rec {
        long t;
        String label;
        public String text;
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("wavoice", Context.MODE_PRIVATE);
    }

    static synchronized void add(Context c, long t, String name, String chat) {
        add(c, t, name, chat, "");
    }

    static synchronized void add(Context c, long t, String name, String chat, String text) {
        try {
            String msg = text == null ? "" : text.trim();
            SharedPreferences sp = prefs(c);
            JSONArray arr = new JSONArray(sp.getString("names", "[]"));
            for (int i = arr.length() - 1; i >= 0 && i > arr.length() - 300; i--) {
                JSONObject o = arr.getJSONObject(i);
                if (Math.abs(o.getLong("t") - t) < 3000
                        && o.getString("n").equals(name)
                        && o.getString("c").equals(chat)
                        && o.optString("m", "").equals(msg)) {
                    return;
                }
            }
            JSONObject n = new JSONObject();
            n.put("t", t);
            n.put("n", name);
            n.put("c", chat);
            if (!msg.isEmpty()) n.put("m", msg);
            arr.put(n);
            while (arr.length() > 1500) arr.remove(0);
            sp.edit().putString("names", arr.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    static synchronized ArrayList<Rec> load(Context c) {
        ArrayList<Rec> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs(c).getString("names", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Rec r = new Rec();
                r.t = o.getLong("t");
                String n = o.getString("n");
                String ch = o.getString("c");
                if (n.isEmpty()) n = ch;
                r.label = (!ch.isEmpty() && !ch.equals(n)) ? n + " · " + ch : n;
                r.text = o.optString("m", "");
                out.add(r);
            }
        } catch (Exception ignored) {
        }
        return out;
    }
}
