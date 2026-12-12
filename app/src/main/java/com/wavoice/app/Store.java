package com.wavoice.app;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Locale;

final class Store {
    static class Rec {
        long t;
        int k; // 0 = аудио/голосовое, 1 = фото/видео
        String label;
    }

    static class Msg {
        long id;
        long t;
        String label;
        String text;
    }

    private static final int MAX_NAMES = 10000;
    private static final int MAX_TEXTS = 20000;

    private static Db helper;
    private static boolean migrated = false;
    private static int nameIns = 0;
    private static int textIns = 0;

    private static final class Db extends SQLiteOpenHelper {
        Db(Context c) {
            super(c, "wavoice.db", null, 1);
        }

        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE names ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "t INTEGER NOT NULL,"
                    + "k INTEGER NOT NULL,"
                    + "n TEXT NOT NULL,"
                    + "c TEXT NOT NULL)");
            db.execSQL("CREATE INDEX idx_names_kt ON names(k, t)");
            db.execSQL("CREATE INDEX idx_names_t ON names(t)");

            db.execSQL("CREATE TABLE texts ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "t INTEGER NOT NULL,"
                    + "n TEXT NOT NULL,"
                    + "c TEXT NOT NULL,"
                    + "x TEXT NOT NULL,"
                    + "lc TEXT NOT NULL)");
            db.execSQL("CREATE INDEX idx_texts_t ON texts(t DESC)");
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        }
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("wavoice", Context.MODE_PRIVATE);
    }

    static String label(String n, String ch) {
        if (n == null || n.isEmpty()) n = ch;
        if (n == null) n = "";
        return (ch != null && !ch.isEmpty() && !ch.equals(n)) ? n + " · " + ch : n;
    }

    private static SQLiteDatabase db(Context c) {
        Context app = c.getApplicationContext();
        if (helper == null) helper = new Db(app);
        SQLiteDatabase d = helper.getWritableDatabase();
        if (!migrated) {
            migrated = true;
            migrateLegacy(app, d);
        }
        return d;
    }

    private static void migrateLegacy(Context c, SQLiteDatabase d) {
        SharedPreferences sp = prefs(c);
        if (sp.getBoolean("db_migrated", false)) return;
        String namesJson = sp.getString("names", null);
        String textsJson = sp.getString("texts", null);
        d.beginTransaction();
        try {
            if (namesJson != null && namesJson.length() > 2) {
                JSONArray arr = new JSONArray(namesJson);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    ContentValues cv = new ContentValues();
                    cv.put("t", o.getLong("t"));
                    cv.put("k", o.optInt("k", 0));
                    cv.put("n", o.optString("n", ""));
                    cv.put("c", o.optString("c", ""));
                    d.insert("names", null, cv);
                }
            }
            if (textsJson != null && textsJson.length() > 2) {
                JSONArray arr = new JSONArray(textsJson);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    String n = o.optString("n", "");
                    String ch = o.optString("c", "");
                    String x = o.optString("x", "");
                    if (x.trim().isEmpty()) continue;
                    String lbl = label(n, ch);
                    ContentValues cv = new ContentValues();
                    cv.put("t", o.getLong("t"));
                    cv.put("n", n);
                    cv.put("c", ch);
                    cv.put("x", x);
                    cv.put("lc", (lbl + " " + x).toLowerCase(Locale.ROOT));
                    d.insert("texts", null, cv);
                }
            }
            d.setTransactionSuccessful();
        } catch (Exception ignored) {
        } finally {
            d.endTransaction();
        }
        sp.edit().remove("names").remove("texts").putBoolean("db_migrated", true).apply();
    }

    private static void bumpTextsVer(Context c) {
        SharedPreferences sp = prefs(c);
        long v = sp.getLong("texts_ver", 0L) + 1L;
        sp.edit().putLong("texts_ver", v).apply();
    }

    private static void bumpNamesVer(Context c) {
        SharedPreferences sp = prefs(c);
        long v = sp.getLong("names_ver", 0L) + 1L;
        sp.edit().putLong("names_ver", v).apply();
    }

    static synchronized void add(Context c, long t, String name, String chat, int k) {
        try {
            if (name == null) name = "";
            if (chat == null) chat = "";
            SQLiteDatabase d = db(c);
            Cursor cur = d.rawQuery(
                    "SELECT 1 FROM names WHERE k=? AND t BETWEEN ? AND ? AND n=? AND c=? LIMIT 1",
                    new String[]{
                            Integer.toString(k),
                            Long.toString(t - 3000L),
                            Long.toString(t + 3000L),
                            name, chat
                    });
            try {
                if (cur.moveToFirst()) return;
            } finally {
                cur.close();
            }
            ContentValues cv = new ContentValues();
            cv.put("t", t);
            cv.put("k", k);
            cv.put("n", name);
            cv.put("c", chat);
            d.insert("names", null, cv);
            if ((++nameIns & 63) == 0) {
                d.execSQL("DELETE FROM names WHERE id NOT IN "
                        + "(SELECT id FROM names ORDER BY t DESC LIMIT " + MAX_NAMES + ")");
            }
            bumpNamesVer(c);
        } catch (Exception ignored) {
        }
    }

    static synchronized ArrayList<Rec> load(Context c) {
        ArrayList<Rec> out = new ArrayList<>();
        try {
            SQLiteDatabase d = db(c);
            Cursor cur = d.rawQuery("SELECT t, k, n, c FROM names ORDER BY t ASC", null);
            try {
                out.ensureCapacity(cur.getCount());
                while (cur.moveToNext()) {
                    Rec r = new Rec();
                    r.t = cur.getLong(0);
                    r.k = cur.getInt(1);
                    r.label = label(cur.getString(2), cur.getString(3));
                    out.add(r);
                }
            } finally {
                cur.close();
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    static synchronized void addText(Context c, long t, String name, String chat, String text, boolean loose) {
        try {
            if (text == null || text.trim().isEmpty()) return;
            if (name == null) name = "";
            if (chat == null) chat = "";
            if (text.length() > 3000) text = text.substring(0, 3000);
            SQLiteDatabase d = db(c);
            long win = loose ? 60000L : 1500L;
            Cursor cur = d.rawQuery(
                    "SELECT t, n, c FROM texts WHERE x=? AND t BETWEEN ? AND ? LIMIT 20",
                    new String[]{text, Long.toString(t - win), Long.toString(t + win)});
            try {
                while (cur.moveToNext()) {
                    long ot = cur.getLong(0);
                    String on = cur.getString(1);
                    String oc = cur.getString(2);
                    if ((on.equals(name) && oc.equals(chat))
                            || (Math.abs(ot - t) < 5000L && on.equals(name))) {
                        return;
                    }
                }
            } finally {
                cur.close();
            }
            String lbl = label(name, chat);
            ContentValues cv = new ContentValues();
            cv.put("t", t);
            cv.put("n", name);
            cv.put("c", chat);
            cv.put("x", text);
            cv.put("lc", (lbl + " " + text).toLowerCase(Locale.ROOT));
            d.insert("texts", null, cv);
            if ((++textIns & 63) == 0) {
                d.execSQL("DELETE FROM texts WHERE id NOT IN "
                        + "(SELECT id FROM texts ORDER BY t DESC LIMIT " + MAX_TEXTS + ")");
            }
            bumpTextsVer(c);
        } catch (Exception ignored) {
        }
    }

    private static String escapeLike(String q) {
        StringBuilder sb = new StringBuilder(q.length() + 4);
        for (int i = 0; i < q.length(); i++) {
            char ch = q.charAt(i);
            if (ch == '\\' || ch == '%' || ch == '_') sb.append('\\');
            sb.append(ch);
        }
        return sb.toString();
    }

    static synchronized ArrayList<Msg> loadTexts(Context c, long minT, String query) {
        ArrayList<Msg> out = new ArrayList<>();
        try {
            SQLiteDatabase d = db(c);
            boolean hasQ = query != null && !query.isEmpty();
            StringBuilder sql = new StringBuilder("SELECT id, t, n, c, x FROM texts");
            ArrayList<String> args = new ArrayList<>(2);
            if (minT > 0 || hasQ) {
                sql.append(" WHERE ");
                if (minT > 0) {
                    sql.append("t >= ?");
                    args.add(Long.toString(minT));
                }
                if (hasQ) {
                    if (minT > 0) sql.append(" AND ");
                    sql.append("lc LIKE ? ESCAPE '\\'");
                    args.add("%" + escapeLike(query.toLowerCase(Locale.ROOT)) + "%");
                }
            }
            sql.append(" ORDER BY t DESC LIMIT 5000");
            Cursor cur = d.rawQuery(sql.toString(), args.toArray(new String[0]));
            try {
                out.ensureCapacity(cur.getCount());
                while (cur.moveToNext()) {
                    Msg m = new Msg();
                    m.id = cur.getLong(0);
                    m.t = cur.getLong(1);
                    m.label = label(cur.getString(2), cur.getString(3));
                    m.text = cur.getString(4);
                    out.add(m);
                }
            } finally {
                cur.close();
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    static synchronized void deleteText(Context c, long id) {
        try {
            db(c).delete("texts", "id=?", new String[]{Long.toString(id)});
            bumpTextsVer(c);
        } catch (Exception ignored) {
        }
    }

    static synchronized void clearNames(Context c) {
        try {
            db(c).delete("names", null, null);
        } catch (Exception ignored) {
        }
    }

    static synchronized void clearTexts(Context c) {
        try {
            db(c).delete("texts", null, null);
            bumpTextsVer(c);
        } catch (Exception ignored) {
        }
    }
}
