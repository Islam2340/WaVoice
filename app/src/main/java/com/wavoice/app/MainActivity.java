package com.wavoice.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    static final int BG = 0xFF111111, CARD = 0xFF1E1E20, TXT = 0xFFEDEDED, SUB = 0xFF9A9A9A, ACC = 0xFF25D366;
    static final float[] SPEEDS = {1f, 1.25f, 1.5f, 2f};
    static final String[] SPEED_NAMES = {"1x", "1.25x", "1.5x", "2x"};

    static class Item {
        String path;
        long time, len;
        boolean voice, sent;
        String label;

        String key() {
            return path + "|" + len;
        }
    }

    static class VH {
        TextView icon, name, sub;
    }

    SharedPreferences sp, durp;
    final Handler h = new Handler(Looper.getMainLooper());
    final ExecutorService scanEx = Executors.newSingleThreadExecutor();
    final ExecutorService durEx = Executors.newSingleThreadExecutor();
    ArrayList<Item> all = new ArrayList<>();
    final ArrayList<Object> rows = new ArrayList<>();
    HashSet<String> played = new HashSet<>();
    final HashSet<String> pending = new HashSet<>();
    boolean refreshPosted = false, dragging = false;
    int filter = 0, speedIdx = 0;
    float density;

    ListView list;
    BaseAdapter adapter;
    TextView banner;
    final TextView[] chips = new TextView[3];
    LinearLayout player;
    TextView pTitle, pTime, bPlay, bSpeed;
    SeekBar seek;
    MediaPlayer mp;
    Item cur;

    final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (mp != null) {
                try {
                    int p = mp.getCurrentPosition(), d = mp.getDuration();
                    if (!dragging) seek.setProgress(p);
                    pTime.setText(fmt(p) + " / " + fmt(d));
                } catch (Exception ignored) {
                }
                h.postDelayed(this, 250);
            }
        }
    };

    // ---------- UI ----------

    int dp(int v) {
        return (int) (v * density + 0.5f);
    }

    TextView tv(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        density = getResources().getDisplayMetrics().density;
        sp = getSharedPreferences("wavoice", MODE_PRIVATE);
        durp = getSharedPreferences("durations", MODE_PRIVATE);
        played = new HashSet<>(sp.getStringSet("played", new HashSet<String>()));
        speedIdx = Math.min(Math.max(sp.getInt("speed_idx", 0), 0), SPEEDS.length - 1);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        // header
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(16), dp(12), dp(4), dp(4));
        head.addView(tv("Голосовые WhatsApp", 20, TXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView bRefresh = tv("↻", 24, TXT, false);
        bRefresh.setPadding(dp(14), dp(6), dp(14), dp(6));
        bRefresh.setOnClickListener(v -> reload());
        head.addView(bRefresh);
        TextView bSet = tv("⚙", 24, TXT, false);
        bSet.setPadding(dp(14), dp(6), dp(14), dp(6));
        bSet.setOnClickListener(v -> showSettings());
        head.addView(bSet);
        root.addView(head);

        // chips
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setPadding(dp(12), dp(4), dp(12), dp(8));
        String[] cn = {"Все", "Голосовые", "Аудио"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView c = tv(cn[i], 14, TXT, false);
            c.setPadding(dp(14), dp(7), dp(14), dp(7));
            c.setOnClickListener(v -> {
                filter = idx;
                updateChips();
                rebuild();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            chipRow.addView(c, lp);
            chips[i] = c;
        }
        updateChips();
        root.addView(chipRow);

        // banner
        banner = tv("", 14, 0xFFFFD66B, false);
        banner.setBackgroundColor(0xFF3A2E00);
        banner.setPadding(dp(16), dp(10), dp(16), dp(10));
        banner.setVisibility(View.GONE);
        banner.setOnClickListener(v -> {
            if (!hasAccess()) askAccess();
            else showSettings();
        });
        root.addView(banner);

        // list
        list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setSelector(new ColorDrawable(0x22FFFFFF));
        adapter = new Adapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, pos, id) -> {
            Object o = rows.get(pos);
            if (o instanceof Item) toggle((Item) o);
        });
        TextView empty = tv("Голосовых сообщений не найдено", 16, SUB, false);
        empty.setGravity(Gravity.CENTER);
        FrameLayout fl = new FrameLayout(this);
        fl.addView(list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        fl.addView(empty, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        list.setEmptyView(empty);
        root.addView(fl, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // player bar
        player = new LinearLayout(this);
        player.setOrientation(LinearLayout.VERTICAL);
        player.setBackgroundColor(CARD);
        player.setPadding(dp(14), dp(10), dp(14), dp(6));
        player.setVisibility(View.GONE);
        pTitle = tv("", 15, TXT, true);
        pTitle.setSingleLine(true);
        pTitle.setEllipsize(TextUtils.TruncateAt.END);
        player.addView(pTitle);

        LinearLayout sRow = new LinearLayout(this);
        sRow.setGravity(Gravity.CENTER_VERTICAL);
        seek = new SeekBar(this);
        seek.setProgressTintList(ColorStateList.valueOf(ACC));
        seek.setThumbTintList(ColorStateList.valueOf(ACC));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser && mp != null) {
                    try {
                        mp.seekTo(p);
                    } catch (Exception ignored) {
                    }
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
                dragging = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
            }
        });
        sRow.addView(seek, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pTime = tv("0:00 / 0:00", 12, SUB, false);
        sRow.addView(pTime);
        player.addView(sRow);

        LinearLayout btns = new LinearLayout(this);
        btns.setGravity(Gravity.CENTER);
        TextView bBack = tv("−10 с", 16, TXT, false);
        bBack.setOnClickListener(v -> seekBy(-10000));
        bPlay = tv("▶", 24, ACC, true);
        bPlay.setOnClickListener(v -> {
            if (cur != null) toggle(cur);
        });
        TextView bFwd = tv("+10 с", 16, TXT, false);
        bFwd.setOnClickListener(v -> seekBy(10000));
        bSpeed = tv(SPEED_NAMES[speedIdx], 16, TXT, true);
        bSpeed.setOnClickListener(v -> {
            speedIdx = (speedIdx + 1) % SPEEDS.length;
            sp.edit().putInt("speed_idx", speedIdx).apply();
            bSpeed.setText(SPEED_NAMES[speedIdx]);
            applySpeed();
        });
        TextView[] bs = {bBack, bPlay, bFwd, bSpeed};
        for (TextView t : bs) {
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(10), 0, dp(10));
            btns.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        player.addView(btns);
        root.addView(player);

        setContentView(root);
    }

    void updateChips() {
        for (int i = 0; i < 3; i++) {
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(18));
            g.setColor(i == filter ? ACC : CARD);
            chips[i].setBackground(g);
            chips[i].setTextColor(i == filter ? 0xFF111111 : TXT);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateBanner();
        reload();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        releasePlayer();
        scanEx.shutdownNow();
        durEx.shutdownNow();
    }

    // ---------- access ----------

    boolean hasAccess() {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    void askAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            }
        } else {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, 1);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        updateBanner();
        reload();
    }

    boolean listenerOn() {
        String s = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(getPackageName());
    }

    void updateBanner() {
        if (!hasAccess()) {
            banner.setText("Нужен доступ к файлам. Нажмите здесь, чтобы разрешить.");
            banner.setVisibility(View.VISIBLE);
        } else if (sp.getBoolean("names_on", true) && !listenerOn()) {
            banner.setText("Чтобы видеть имена, включите доступ к уведомлениям (нажмите здесь).");
            banner.setVisibility(View.VISIBLE);
        } else {
            banner.setVisibility(View.GONE);
        }
    }

    // ---------- loading ----------

    void reload() {
        updateBanner();
        if (!hasAccess()) {
            all = new ArrayList<>();
            rebuild();
            return;
        }
        final boolean namesOn = sp.getBoolean("names_on", true);
        try {
            scanEx.execute(() -> {
                final ArrayList<Item> res = scan();
                if (namesOn) match(res);
                h.post(() -> {
                    all = res;
                    rebuild();
                });
            });
        } catch (Exception ignored) {
        }
    }

    ArrayList<Item> scan() {
        ArrayList<Item> out = new ArrayList<>();
        File base = Environment.getExternalStorageDirectory();
        String[] dirs = {
                "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes",
                "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio",
                "WhatsApp/Media/WhatsApp Voice Notes",
                "WhatsApp/Media/WhatsApp Audio",
                "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Voice Notes",
                "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Audio",
                "WhatsApp Business/Media/WhatsApp Business Voice Notes",
                "WhatsApp Business/Media/WhatsApp Business Audio"
        };
        for (String d : dirs) {
            File f = new File(base, d);
            if (f.isDirectory()) walk(f, d.contains("Voice"), out, 0);
        }
        Collections.sort(out, (a, b) -> Long.compare(b.time, a.time));
        return out;
    }

    void walk(File dir, boolean voice, ArrayList<Item> out, int depth) {
        File[] fs = dir.listFiles();
        if (fs == null || depth > 4) return;
        for (File f : fs) {
            if (f.isDirectory()) {
                walk(f, voice, out, depth + 1);
            } else if (isAudioFile(f.getName())) {
                Item it = new Item();
                it.path = f.getAbsolutePath();
                it.time = f.lastModified();
                it.len = f.length();
                it.voice = voice;
                it.sent = it.path.contains("/Sent/");
                out.add(it);
            }
        }
    }

    static boolean isAudioFile(String n) {
        String l = n.toLowerCase(Locale.ROOT);
        return l.endsWith(".opus") || l.endsWith(".ogg") || l.endsWith(".oga") || l.endsWith(".m4a")
                || l.endsWith(".mp3") || l.endsWith(".aac") || l.endsWith(".wav")
                || l.endsWith(".amr") || l.endsWith(".3gp");
    }

    void match(ArrayList<Item> items) {
        ArrayList<Store.Rec> recs = Store.load(this);
        if (recs.isEmpty()) return;
        boolean[] used = new boolean[recs.size()];
        for (int i = items.size() - 1; i >= 0; i--) {
            Item it = items.get(i);
            if (it.sent) continue;
            int best = -1;
            long bd = 180000;
            for (int j = 0; j < recs.size(); j++) {
                if (used[j]) continue;
                long d = Math.abs(recs.get(j).t - it.time);
                if (d < bd) {
                    bd = d;
                    best = j;
                }
            }
            if (best >= 0) {
                used[best] = true;
                it.label = recs.get(best).label;
            }
        }
    }

    void rebuild() {
        rows.clear();
        String last = null;
        for (Item it : all) {
            if (filter == 1 && !it.voice) continue;
            if (filter == 2 && it.voice) continue;
            String day = dayLabel(it.time);
            if (!day.equals(last)) {
                rows.add(day);
                last = day;
            }
            rows.add(it);
        }
        adapter.notifyDataSetChanged();
    }

    // ---------- formatting ----------

    static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    String dayLabel(long t) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        Calendar now = Calendar.getInstance();
        if (sameDay(c, now)) return "Сегодня";
        now.add(Calendar.DAY_OF_YEAR, -1);
        if (sameDay(c, now)) return "Вчера";
        return new SimpleDateFormat("d MMMM yyyy", new Locale("ru")).format(new Date(t));
    }

    static String timeFmt(long t) {
        return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(t));
    }

    static String fmt(long ms) {
        long s = ms / 1000;
        long hh = s / 3600, mm = (s % 3600) / 60, ss = s % 60;
        if (hh > 0) return String.format(Locale.US, "%d:%02d:%02d", hh, mm, ss);
        return String.format(Locale.US, "%d:%02d", mm, ss);
    }

    String titleOf(Item it) {
        if (it.sent) return "Вы";
        if (it.label != null) return it.label;
        return it.voice ? "Голосовое сообщение" : "Аудиофайл";
    }

    String durText(Item it) {
        long d = durp.getLong(it.key(), -2);
        if (d == -2) {
            requestDur(it);
            return "…";
        }
        return d < 0 ? "—" : fmt(d);
    }

    void requestDur(final Item it) {
        final String k = it.key();
        if (pending.contains(k)) return;
        pending.add(k);
        try {
            durEx.execute(() -> {
                long d = -1;
                MediaMetadataRetriever r = new MediaMetadataRetriever();
                try {
                    r.setDataSource(it.path);
                    String s = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                    if (s != null) d = Long.parseLong(s);
                } catch (Exception ignored) {
                } finally {
                    try {
                        r.release();
                    } catch (Exception ignored) {
                    }
                }
                durp.edit().putLong(k, d).apply();
                h.post(() -> {
                    pending.remove(k);
                    scheduleRefresh();
                });
            });
        } catch (Exception ignored) {
        }
    }

    void scheduleRefresh() {
        if (refreshPosted) return;
        refreshPosted = true;
        h.postDelayed(() -> {
            refreshPosted = false;
            adapter.notifyDataSetChanged();
        }, 250);
    }

    // ---------- player ----------

    boolean isPlayingNow() {
        try {
            return mp != null && mp.isPlaying();
        } catch (Exception e) {
            return false;
        }
    }

    void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    void toggle(Item it) {
        if (it == cur && mp != null) {
            try {
                if (mp.isPlaying()) {
                    mp.pause();
                } else {
                    mp.start();
                    applySpeed();
                }
            } catch (Exception ignored) {
            }
            updatePlayBtn();
            adapter.notifyDataSetChanged();
        } else {
            play(it);
        }
    }

    void play(Item it) {
        releasePlayer();
        MediaPlayer m = null;
        try {
            m = new MediaPlayer();
            m.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            m.setDataSource(it.path);
            m.prepare();
            m.setOnCompletionListener(x -> onDone());
            mp = m;
            cur = it;
            markPlayed(it);
            m.start();
            applySpeed();
            seek.setMax(m.getDuration());
            seek.setProgress(0);
            pTitle.setText(titleOf(it) + "  ·  " + timeFmt(it.time));
            player.setVisibility(View.VISIBLE);
            updatePlayBtn();
            h.removeCallbacks(tick);
            h.post(tick);
            adapter.notifyDataSetChanged();
        } catch (Exception e) {
            toast("Не удалось воспроизвести файл");
            if (m != null) {
                try {
                    m.release();
                } catch (Exception ignored) {
                }
            }
            mp = null;
            cur = null;
            adapter.notifyDataSetChanged();
        }
    }

    void releasePlayer() {
        h.removeCallbacks(tick);
        if (mp != null) {
            try {
                mp.release();
            } catch (Exception ignored) {
            }
            mp = null;
        }
    }

    void onDone() {
        final Item next = sp.getBoolean("auto_next", true) ? nextNewer(cur) : null;
        if (next != null) {
            h.post(() -> play(next));
        } else {
            updatePlayBtn();
            adapter.notifyDataSetChanged();
        }
    }

    Item nextNewer(Item it) {
        int i = rows.indexOf(it);
        if (i < 0) return null;
        for (int j = i - 1; j >= 0; j--) {
            Object o = rows.get(j);
            if (o instanceof Item && !((Item) o).sent) return (Item) o;
        }
        return null;
    }

    void applySpeed() {
        if (mp == null) return;
        try {
            if (mp.isPlaying()) {
                mp.setPlaybackParams(mp.getPlaybackParams().setSpeed(SPEEDS[speedIdx]));
            }
        } catch (Exception ignored) {
        }
    }

    void seekBy(int ms) {
        if (mp == null) return;
        try {
            int p = Math.max(0, Math.min(mp.getDuration(), mp.getCurrentPosition() + ms));
            mp.seekTo(p);
            seek.setProgress(p);
        } catch (Exception ignored) {
        }
    }

    void updatePlayBtn() {
        bPlay.setText(isPlayingNow() ? "❚❚" : "▶");
    }

    void markPlayed(Item it) {
        if (played.add(it.path)) {
            sp.edit().putStringSet("played", new HashSet<>(played)).apply();
        }
    }

    // ---------- settings ----------

    void showSettings() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(8), dp(20), dp(8));

        Switch swNames = new Switch(this);
        swNames.setText("Показывать имена отправителей");
        swNames.setChecked(sp.getBoolean("names_on", true));
        swNames.setPadding(0, dp(10), 0, dp(10));
        swNames.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
            sp.edit().putBoolean("names_on", on).apply();
            reload();
        });
        l.addView(swNames);

        TextView hint = tv("Имена берутся из уведомлений WhatsApp. Работает только для сообщений, "
                + "которые пришли, пока доступ к уведомлениям был включён и нужный чат не был открыт. "
                + "Если несколько человек написали в одну минуту, имя может перепутаться.", 13, SUB, false);
        l.addView(hint);

        TextView status = tv(listenerOn() ? "Доступ к уведомлениям: включён"
                : "Доступ к уведомлениям: выключен", 14, TXT, true);
        status.setPadding(0, dp(12), 0, dp(4));
        l.addView(status);

        Button bAcc = new Button(this);
        bAcc.setText("Открыть настройки доступа к уведомлениям");
        bAcc.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        l.addView(bAcc);

        TextView hint2 = tv("Если переключатель серый: Настройки телефона → Приложения → Голосовые WA → "
                + "⋮ (три точки) → «Разрешить ограниченные настройки».", 13, SUB, false);
        l.addView(hint2);

        Switch swAuto = new Switch(this);
        swAuto.setText("Автоматически включать следующее (более новое)");
        swAuto.setChecked(sp.getBoolean("auto_next", true));
        swAuto.setPadding(0, dp(16), 0, dp(10));
        swAuto.setOnCheckedChangeListener((CompoundButton b, boolean on) ->
                sp.edit().putBoolean("auto_next", on).apply());
        l.addView(swAuto);

        Button bClear = new Button(this);
        bClear.setText("Очистить сохранённые имена");
        bClear.setOnClickListener(v -> {
            sp.edit().remove("names").apply();
            toast("Имена очищены");
            reload();
        });
        l.addView(bClear);

        Button bUnplayed = new Button(this);
        bUnplayed.setText("Сбросить отметки «прослушано»");
        bUnplayed.setOnClickListener(v -> {
            played.clear();
            sp.edit().remove("played").apply();
            adapter.notifyDataSetChanged();
            toast("Готово");
        });
        l.addView(bUnplayed);

        ScrollView sv = new ScrollView(this);
        sv.addView(l);
        new AlertDialog.Builder(this)
                .setTitle("Настройки")
                .setView(sv)
                .setPositiveButton("Готово", (d, w) -> updateBanner())
                .show();
    }

    // ---------- adapter ----------

    class Adapter extends BaseAdapter {
        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public Object getItem(int i) {
            return rows.get(i);
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(int i) {
            return rows.get(i) instanceof String ? 0 : 1;
        }

        @Override
        public boolean isEnabled(int i) {
            return rows.get(i) instanceof Item;
        }

        @Override
        public View getView(int pos, View cv, ViewGroup parent) {
            Object o = rows.get(pos);
            if (o instanceof String) {
                TextView t;
                if (cv instanceof TextView) {
                    t = (TextView) cv;
                } else {
                    t = tv("", 13, ACC, true);
                    t.setPadding(dp(16), dp(14), dp(16), dp(4));
                }
                t.setText((String) o);
                return t;
            }
            VH vh;
            if (cv == null) {
                LinearLayout r = new LinearLayout(MainActivity.this);
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.setPadding(dp(14), dp(10), dp(14), dp(10));
                vh = new VH();
                vh.icon = tv("▶", 15, 0xFF111111, true);
                vh.icon.setGravity(Gravity.CENTER);
                GradientDrawable g = new GradientDrawable();
                g.setShape(GradientDrawable.OVAL);
                g.setColor(ACC);
                vh.icon.setBackground(g);
                r.addView(vh.icon, new LinearLayout.LayoutParams(dp(44), dp(44)));
                LinearLayout col = new LinearLayout(MainActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                vh.name = tv("", 16, TXT, false);
                vh.name.setSingleLine(true);
                vh.name.setEllipsize(TextUtils.TruncateAt.END);
                vh.sub = tv("", 13, SUB, false);
                col.addView(vh.name);
                col.addView(vh.sub);
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                cp.leftMargin = dp(14);
                r.addView(col, cp);
                r.setTag(vh);
                cv = r;
            } else {
                vh = (VH) cv.getTag();
            }
            Item it = (Item) o;
            boolean isCur = it == cur;
            vh.icon.setText(isCur && isPlayingNow() ? "❚❚" : "▶");
            vh.name.setText(titleOf(it));
            vh.name.setTextColor(it.label != null || it.sent ? TXT : 0xFFB0B0B0);
            vh.name.setTypeface(played.contains(it.path) ? Typeface.DEFAULT : Typeface.DEFAULT_BOLD);
            vh.sub.setText((it.sent ? "Исходящее · " : "") + timeFmt(it.time) + " · " + durText(it)
                    + (it.voice ? "" : " · аудио"));
            cv.setBackgroundColor(isCur ? CARD : 0x00000000);
            return cv;
        }
    }
}
