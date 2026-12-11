package com.wavoice.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.PointF;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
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
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.lang.reflect.Field;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {

    static final int BG = 0xFF111111, CARD = 0xFF1E1E20, TXT = 0xFFEDEDED, SUB = 0xFF9A9A9A, ACC = 0xFF25D366;
    static final float[] SPEEDS = {1f, 1.25f, 1.5f, 2f};
    static final String[] SPEED_NAMES = {"1x", "1.25x", "1.5x", "2x"};

    static final Pattern AUDIO_REF_PATTERN = Pattern.compile(
            "([\\w\\-.:/\\\\ ]+?\\.(?:opus|ogg|oga|m4a|mp3|aac|wav|amr|3gp))",
            Pattern.CASE_INSENSITIVE
    );
    static final Pattern MEDIA_REF_PATTERN = Pattern.compile(
            "([\\w\\-.:/\\\\ ]+?\\.(?:jpg|jpeg|png|webp|mp4|mkv|3gp|mov))",
            Pattern.CASE_INSENSITIVE
    );
    static final Pattern VOICE_HINT_PATTERN = Pattern.compile(
            "(голосово[е|й|м]|аудио|voice|ptt|audio|\\uD83C\\uDFA4|\\uD83C\\uDFA7|\\uD83C\\uDFB5)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    static final Pattern PHOTO_HINT_PATTERN = Pattern.compile(
            "(фото|изображен|картинк|photo|image|img|отправлено фото|\\uD83D\\uDCF7)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    static final Pattern VIDEO_HINT_PATTERN = Pattern.compile(
            "(видео|video|vid|\\uD83C\\uDFA5)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    static final Pattern STICKER_HINT_PATTERN = Pattern.compile(
            "(стикер|sticker|\\uD83D\\uDC9F)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );

    static class MediaEntry {
        String path;
        long time, len;
        boolean sent, image, video, sticker;
    }

    static class Item {
        String path;
        String sender;
        String text;
        String audioRef;
        String mediaRef;
        Item linkedAudio;
        MediaEntry linkedImage;
        MediaEntry linkedVideo;
        MediaEntry linkedSticker;
        boolean mentionsVoice, mentionsPhoto, mentionsVideo, mentionsSticker;
        long time, len;
        boolean voice, sent, isTextOnly;
        String label;

        String key() {
            String base = path != null ? path : ("txt:" + time + ":" + len + ":" + (text != null ? text.hashCode() : 0));
            return base + "|" + len;
        }
    }

    static class VH {
        TextView icon, name, body, sub, playBtn, mediaBadge;
        ImageView thumb;
        FrameLayout thumbBox;
        LinearLayout bodyRow;
    }

    static class ZoomImageView extends ImageView {
        private final Matrix matrix = new Matrix();
        private final float[] values = new float[9];
        private final ScaleGestureDetector scaleDetector;
        private final GestureDetector gestureDetector;
        private final PointF last = new PointF();
        private float baseScale = 1f;
        private boolean isDragging = false;
        private boolean initialized = false;

        ZoomImageView(Context context) {
            super(context);
            setScaleType(ScaleType.MATRIX);
            scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override
                public boolean onScale(ScaleGestureDetector detector) {
                    float factor = detector.getScaleFactor();
                    float curr = getCurrentScale();
                    float target = curr * factor;
                    float min = baseScale;
                    float max = baseScale * 5f;
                    if (target < min) factor = min / curr;
                    else if (target > max) factor = max / curr;
                    matrix.postScale(factor, factor, detector.getFocusX(), detector.getFocusY());
                    fixBounds();
                    setImageMatrix(matrix);
                    return true;
                }
            });
            gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onDoubleTap(MotionEvent e) {
                    if (getCurrentScale() > baseScale * 1.2f) {
                        fitToScreen();
                    } else {
                        matrix.postScale(2.5f, 2.5f, e.getX(), e.getY());
                        fixBounds();
                        setImageMatrix(matrix);
                    }
                    return true;
                }
            });
        }

        private float getCurrentScale() {
            matrix.getValues(values);
            return values[Matrix.MSCALE_X];
        }

        @Override
        public void setImageBitmap(Bitmap bm) {
            super.setImageBitmap(bm);
            initialized = false;
            fitToScreen();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            initialized = false;
            fitToScreen();
        }

        private void fitToScreen() {
            Drawable d = getDrawable();
            int vw = getWidth(), vh = getHeight();
            if (d == null || vw <= 0 || vh <= 0) return;
            int dw = d.getIntrinsicWidth(), dh = d.getIntrinsicHeight();
            if (dw <= 0 || dh <= 0) return;
            matrix.reset();
            RectF src = new RectF(0, 0, dw, dh);
            RectF dst = new RectF(0, 0, vw, vh);
            matrix.setRectToRect(src, dst, Matrix.ScaleToFit.CENTER);
            baseScale = getCurrentScale();
            setImageMatrix(matrix);
            initialized = true;
        }

        private void fixBounds() {
            Drawable d = getDrawable();
            if (d == null) return;
            RectF r = new RectF(0, 0, d.getIntrinsicWidth(), d.getIntrinsicHeight());
            matrix.mapRect(r);
            float vw = getWidth(), vh = getHeight();
            float dx = 0, dy = 0;
            if (r.width() <= vw) dx = (vw - r.width()) / 2f - r.left;
            else if (r.left > 0) dx = -r.left;
            else if (r.right < vw) dx = vw - r.right;

            if (r.height() <= vh) dy = (vh - r.height()) / 2f - r.top;
            else if (r.top > 0) dy = -r.top;
            else if (r.bottom < vh) dy = vh - r.bottom;

            if (dx != 0 || dy != 0) matrix.postTranslate(dx, dy);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (!initialized) fitToScreen();
            scaleDetector.onTouchEvent(event);
            gestureDetector.onTouchEvent(event);
            PointF curr = new PointF(event.getX(), event.getY());
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    last.set(curr);
                    isDragging = true;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (isDragging && !scaleDetector.isInProgress() && getCurrentScale() > baseScale * 1.02f) {
                        matrix.postTranslate(curr.x - last.x, curr.y - last.y);
                        fixBounds();
                        setImageMatrix(matrix);
                        last.set(curr);
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_POINTER_UP:
                case MotionEvent.ACTION_CANCEL:
                    isDragging = false;
                    break;
            }
            return true;
        }
    }

    SharedPreferences sp, durp;
    final Handler h = new Handler(Looper.getMainLooper());
    final ExecutorService scanEx = Executors.newSingleThreadExecutor();
    final ExecutorService durEx = Executors.newSingleThreadExecutor();
    final ExecutorService thumbEx = Executors.newCachedThreadPool();

    ArrayList<Item> all = new ArrayList<>();
    final ArrayList<Object> rows = new ArrayList<>();
    final HashMap<String, Bitmap> thumbCache = new HashMap<>();
    final HashSet<String> thumbPending = new HashSet<>();

    HashSet<String> played = new HashSet<>();
    final HashSet<String> pending = new HashSet<>();
    boolean refreshPosted = false, dragging = false;
    int filter = 0, speedIdx = 0;
    float density;

    ListView list;
    BaseAdapter adapter;
    TextView banner;
    final TextView[] chips = new TextView[4];
    LinearLayout player;
    TextView pTitle, pTime, bPlay, bSpeed, bClose;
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
        head.addView(tv("WaSpy", 20, TXT, true),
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
        String[] cn = {"Все", "Голосовые", "Аудио", "Тексты"};
        for (int i = 0; i < cn.length; i++) {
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
            if (!(o instanceof Item)) return;
            Item it = (Item) o;
            if (it.isTextOnly) {
                if (it.linkedAudio != null) {
                    toggle(it.linkedAudio);
                } else if (it.linkedVideo != null) {
                    openVideo(it.linkedVideo.path);
                } else if (it.linkedImage != null) {
                    openPhoto(it.linkedImage.path);
                } else if (it.linkedSticker != null) {
                    openPhoto(it.linkedSticker.path);
                } else {
                    toast(it.mentionsVoice ? "Аудиофайл не найден рядом с текстом" : "В записи нет прикреплённого медиа");
                }
            } else {
                toggle(it);
            }
        });
        TextView empty = tv("Сообщений не найдено", 16, SUB, false);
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

        LinearLayout topBar = new LinearLayout(this);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        pTitle = tv("", 15, TXT, true);
        pTitle.setSingleLine(true);
        pTitle.setEllipsize(TextUtils.TruncateAt.END);
        topBar.addView(pTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        bClose = tv("✕", 18, SUB, false);
        bClose.setPadding(dp(10), dp(2), dp(2), dp(2));
        bClose.setOnClickListener(v -> stopAndHidePlayer());
        topBar.addView(bClose);
        player.addView(topBar);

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
        for (int i = 0; i < chips.length; i++) {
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
        thumbEx.shutdownNow();
        for (Bitmap bm : thumbCache.values()) {
            if (bm != null && !bm.isRecycled()) bm.recycle();
        }
        thumbCache.clear();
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

    // ---------- scanning & linking from Store ----------

    void reload() {
        updateBanner();
        if (!hasAccess()) {
            all = new ArrayList<>();
            rebuild();
            return;
        }
        final boolean namesOn = sp.getBoolean("names_on", true);
        final ArrayList<Store.Rec> recs = Store.load(this);

        try {
            scanEx.execute(() -> {
                ArrayList<Item> audios = scanAudioItems();
                if (namesOn) matchLabels(audios, recs);

                ArrayList<MediaEntry> images = new ArrayList<>();
                ArrayList<MediaEntry> videos = new ArrayList<>();
                ArrayList<MediaEntry> stickers = new ArrayList<>();
                scanVisualMedia(images, videos, stickers);

                ArrayList<Item> texts = buildTextItemsFromStore(recs, audios, images, videos, stickers);

                ArrayList<Item> res = new ArrayList<>(audios.size() + texts.size());
                res.addAll(audios);
                res.addAll(texts);
                Collections.sort(res, (a, b) -> Long.compare(b.time, a.time));

                h.post(() -> {
                    all = res;
                    rebuild();
                });
            });
        } catch (Exception ignored) {
        }
    }

    static String extractOptionalText(Store.Rec r) {
        if (r == null) return null;
        String[] candidateFields = {"text", "body", "msg", "message", "content", "title"};
        for (String name : candidateFields) {
            try {
                Field f = r.getClass().getField(name);
                Object val = f.get(r);
                if (val instanceof String && !((String) val).trim().isEmpty()) {
                    return ((String) val).trim();
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    ArrayList<Item> buildTextItemsFromStore(
            ArrayList<Store.Rec> recs,
            ArrayList<Item> audios,
            ArrayList<MediaEntry> images,
            ArrayList<MediaEntry> videos,
            ArrayList<MediaEntry> stickers
    ) {
        ArrayList<Item> out = new ArrayList<>();
        if (recs == null || recs.isEmpty()) return out;

        for (Store.Rec r : recs) {
            if (r == null) continue;
            String body = extractOptionalText(r);
            String label = r.label != null ? r.label.trim() : null;
            if (TextUtils.isEmpty(body) && TextUtils.isEmpty(label)) continue;

            Item t = new Item();
            t.isTextOnly = true;
            t.time = r.t;
            t.sender = label != null ? label : "Сообщение";
            t.text = body != null ? body : label;
            t.len = t.text.length();

            String fullStr = (t.sender != null ? t.sender + " " : "") + t.text;
            t.audioRef = extractMatch(AUDIO_REF_PATTERN, fullStr);
            t.mediaRef = extractMatch(MEDIA_REF_PATTERN, fullStr);
            t.mentionsVoice = t.audioRef != null || VOICE_HINT_PATTERN.matcher(fullStr).find();
            t.mentionsPhoto = (t.mediaRef != null && isImageRef(t.mediaRef)) || PHOTO_HINT_PATTERN.matcher(fullStr).find();
            t.mentionsVideo = (t.mediaRef != null && isVideoRef(t.mediaRef)) || VIDEO_HINT_PATTERN.matcher(fullStr).find();
            t.mentionsSticker = STICKER_HINT_PATTERN.matcher(fullStr).find();

            if (t.audioRef != null) {
                t.linkedAudio = findAudioByName(t.audioRef, audios, t.time);
            }
            if (t.linkedAudio == null && t.mentionsVoice) {
                t.linkedAudio = findAudioByTimeAndSender(audios, t.time, t.sender);
            }

            if (t.mediaRef != null && isImageRef(t.mediaRef)) {
                t.linkedImage = findMediaByName(t.mediaRef, images, t.time);
            }
            if (t.linkedImage == null && t.mentionsPhoto) {
                t.linkedImage = findMediaByTime(images, t.time);
            }

            if (t.mediaRef != null && isVideoRef(t.mediaRef)) {
                t.linkedVideo = findMediaByName(t.mediaRef, videos, t.time);
            }
            if (t.linkedVideo == null && t.mentionsVideo) {
                t.linkedVideo = findMediaByTime(videos, t.time);
            }

            if (t.mentionsSticker) {
                t.linkedSticker = findMediaByTime(stickers, t.time);
            }

            out.add(t);
        }
        return out;
    }

    ArrayList<Item> scanAudioItems() {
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
            if (f.isDirectory()) walkAudio(f, d.contains("Voice"), out, 0);
        }
        return out;
    }

    void walkAudio(File dir, boolean voice, ArrayList<Item> out, int depth) {
        File[] fs = dir.listFiles();
        if (fs == null || depth > 4) return;
        for (File f : fs) {
            if (f.isDirectory()) {
                walkAudio(f, voice, out, depth + 1);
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

    void scanVisualMedia(ArrayList<MediaEntry> images, ArrayList<MediaEntry> videos, ArrayList<MediaEntry> stickers) {
        File base = Environment.getExternalStorageDirectory();
        String[] imgDirs = {
                "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images",
                "WhatsApp/Media/WhatsApp Images",
                "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Images",
                "WhatsApp Business/Media/WhatsApp Business Images"
        };
        String[] vidDirs = {
                "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video",
                "WhatsApp/Media/WhatsApp Video",
                "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Video",
                "WhatsApp Business/Media/WhatsApp Business Video"
        };
        String[] stickerDirs = {
                "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Stickers",
                "WhatsApp/Media/WhatsApp Stickers",
                "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Stickers",
                "WhatsApp Business/Media/WhatsApp Business Stickers"
        };
        for (String d : imgDirs) {
            File f = new File(base, d);
            if (f.isDirectory()) walkVisual(f, 0, images, 0);
        }
        for (String d : vidDirs) {
            File f = new File(base, d);
            if (f.isDirectory()) walkVisual(f, 1, videos, 0);
        }
        for (String d : stickerDirs) {
            File f = new File(base, d);
            if (f.isDirectory()) walkVisual(f, 2, stickers, 0);
        }
    }

    // type: 0 = image, 1 = video, 2 = sticker
    void walkVisual(File dir, int type, ArrayList<MediaEntry> out, int depth) {
        File[] fs = dir.listFiles();
        if (fs == null || depth > 4) return;
        for (File f : fs) {
            if (f.isDirectory()) {
                walkVisual(f, type, out, depth + 1);
            } else {
                String n = f.getName().toLowerCase(Locale.ROOT);
                boolean ok;
                if (type == 0) {
                    ok = n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp");
                } else if (type == 1) {
                    ok = n.endsWith(".mp4") || n.endsWith(".mkv") || n.endsWith(".3gp") || n.endsWith(".mov");
                } else {
                    ok = n.endsWith(".webp") || n.endsWith(".png");
                }
                if (ok) {
                    MediaEntry m = new MediaEntry();
                    m.path = f.getAbsolutePath();
                    m.time = f.lastModified();
                    m.len = f.length();
                    m.sent = m.path.contains("/Sent/");
                    m.image = (type == 0);
                    m.video = (type == 1);
                    m.sticker = (type == 2);
                    out.add(m);
                }
            }
        }
    }

    static boolean isAudioFile(String n) {
        String l = n.toLowerCase(Locale.ROOT);
        return l.endsWith(".opus") || l.endsWith(".ogg") || l.endsWith(".oga") || l.endsWith(".m4a")
                || l.endsWith(".mp3") || l.endsWith(".aac") || l.endsWith(".wav")
                || l.endsWith(".amr") || l.endsWith(".3gp");
    }

    static boolean isImageRef(String ref) {
        String l = ref.toLowerCase(Locale.ROOT);
        return l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".png") || l.endsWith(".webp");
    }

    static boolean isVideoRef(String ref) {
        String l = ref.toLowerCase(Locale.ROOT);
        return l.endsWith(".mp4") || l.endsWith(".mkv") || l.endsWith(".3gp") || l.endsWith(".mov");
    }

    static String extractMatch(Pattern p, String s) {
        if (TextUtils.isEmpty(s)) return null;
        Matcher m = p.matcher(s);
        if (m.find()) {
            String raw = m.group(1).trim();
            int slash = Math.max(raw.lastIndexOf('/'), raw.lastIndexOf('\\'));
            return slash >= 0 ? raw.substring(slash + 1) : raw;
        }
        return null;
    }

    static Item findAudioByName(String ref, ArrayList<Item> audios, long hintTime) {
        String target = ref.toLowerCase(Locale.ROOT);
        Item best = null;
        long bestDiff = Long.MAX_VALUE;
        for (Item a : audios) {
            if (a.path == null) continue;
            String n = new File(a.path).getName().toLowerCase(Locale.ROOT);
            if (n.equals(target) || n.contains(target) || target.contains(n)) {
                long d = Math.abs(a.time - hintTime);
                if (best == null || d < bestDiff) {
                    best = a;
                    bestDiff = d;
                }
            }
        }
        return best;
    }

    static Item findAudioByTimeAndSender(ArrayList<Item> audios, long hintTime, String sender) {
        Item best = null;
        long bestDiff = 180000;
        for (Item a : audios) {
            if (a.path == null) continue;
            long d = Math.abs(a.time - hintTime);
            if (sender != null && a.label != null && a.label.toLowerCase(Locale.ROOT).contains(sender.toLowerCase(Locale.ROOT))) {
                d = d / 2;
            }
            if (d < bestDiff) {
                bestDiff = d;
                best = a;
            }
        }
        return best;
    }

    static MediaEntry findMediaByName(String ref, ArrayList<MediaEntry> list, long hintTime) {
        String target = ref.toLowerCase(Locale.ROOT);
        MediaEntry best = null;
        long bestDiff = Long.MAX_VALUE;
        for (MediaEntry m : list) {
            String n = new File(m.path).getName().toLowerCase(Locale.ROOT);
            if (n.equals(target) || n.contains(target) || target.contains(n)) {
                long d = Math.abs(m.time - hintTime);
                if (best == null || d < bestDiff) {
                    best = m;
                    bestDiff = d;
                }
            }
        }
        return best;
    }

    static MediaEntry findMediaByTime(ArrayList<MediaEntry> list, long hintTime) {
        MediaEntry best = null;
        long bestDiff = 180000;
        for (MediaEntry m : list) {
            long d = Math.abs(m.time - hintTime);
            if (d < bestDiff) {
                bestDiff = d;
                best = m;
            }
        }
        return best;
    }

    void matchLabels(ArrayList<Item> items, ArrayList<Store.Rec> recs) {
        if (recs == null || recs.isEmpty()) return;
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
            if (filter == 1 && (it.isTextOnly || !it.voice)) continue;
            if (filter == 2 && (it.isTextOnly || it.voice)) continue;
            if (filter == 3 && !it.isTextOnly) continue;
            String day = dayLabel(it.time);
            if (!day.equals(last)) {
                rows.add(day);
                last = day;
            }
            rows.add(it);
        }
        adapter.notifyDataSetChanged();
    }

    // ---------- thumbnails & viewers ----------

    void loadThumb(final String path, final boolean isVideo, final ImageView target) {
        if (path == null) {
            target.setImageBitmap(null);
            return;
        }
        Bitmap cached = thumbCache.get(path);
        if (cached != null && !cached.isRecycled()) {
            target.setImageBitmap(cached);
            return;
        }
        target.setImageBitmap(null);
        if (thumbPending.contains(path)) return;
        thumbPending.add(path);

        thumbEx.execute(() -> {
            Bitmap bm = null;
            try {
                if (isVideo) {
                    MediaMetadataRetriever r = new MediaMetadataRetriever();
                    try {
                        r.setDataSource(path);
                        bm = r.getFrameAtTime(1000000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                        if (bm == null) bm = r.getFrameAtTime();
                    } finally {
                        try {
                            r.release();
                        } catch (Exception ignored) {
                        }
                    }
                } else {
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(path, opts);
                    int sample = 1;
                    int maxSide = Math.max(opts.outWidth, opts.outHeight);
                    while (maxSide / sample > 360) sample *= 2;
                    opts.inJustDecodeBounds = false;
                    opts.inSampleSize = sample;
                    bm = BitmapFactory.decodeFile(path, opts);
                }
            } catch (Exception ignored) {
            }

            final Bitmap finalBm = bm;
            h.post(() -> {
                thumbPending.remove(path);
                if (finalBm != null) {
                    thumbCache.put(path, finalBm);
                    adapter.notifyDataSetChanged();
                }
            });
        });
    }

    void openPhoto(String path) {
        if (path == null) return;
        Bitmap bm = BitmapFactory.decodeFile(path);
        if (bm == null) {
            toast("Не удалось открыть изображение");
            return;
        }
        Dialog dialog = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(Color.BLACK);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xCC111111);
        bar.setPadding(dp(12), dp(10), dp(8), dp(10));

        TextView title = tv(new File(path).getName(), 14, TXT, true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView bExt = tv("В галерее", 14, ACC, true);
        bExt.setPadding(dp(12), dp(6), dp(12), dp(6));
        bExt.setOnClickListener(v -> openExternal(path, "image/*"));
        bar.addView(bExt);

        TextView bCloseDlg = tv("✕", 20, TXT, true);
        bCloseDlg.setPadding(dp(12), dp(4), dp(12), dp(4));
        bCloseDlg.setOnClickListener(v -> dialog.dismiss());
        bar.addView(bCloseDlg);

        wrap.addView(bar);

        ZoomImageView iv = new ZoomImageView(this);
        iv.setImageBitmap(bm);
        iv.setBackgroundColor(Color.BLACK);
        wrap.addView(iv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        dialog.setContentView(wrap);
        dialog.show();
    }

    void openVideo(String path) {
        if (path == null) return;
        openExternal(path, "video/*");
    }

    void openExternal(String path, String mime) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(Uri.fromFile(new File(path)), mime);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(intent);
        } catch (Exception e) {
            toast("Нет приложения для открытия файла");
        }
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
        if (it.isTextOnly) {
            if (it.sender != null && !it.sender.isEmpty()) return it.sender;
            return it.text != null ? it.text : "Текст";
        }
        if (it.sent) return "Вы";
        if (it.label != null) return it.label;
        return it.voice ? "Голосовое сообщение" : "Аудиофайл";
    }

    String durText(Item it) {
        if (it == null || it.path == null) return "—";
        long d = durp.getLong(it.key(), -2);
        if (d == -2) {
            requestDur(it);
            return "…";
        }
        return d < 0 ? "—" : fmt(d);
    }

    void requestDur(final Item it) {
        if (it == null || it.path == null) return;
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
        if (it == null || it.path == null) return;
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
        if (it == null || it.path == null) return;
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
            String who = it.label != null ? it.label : (it.sent ? "Вы" : (it.voice ? "Голосовое сообщение" : "Аудиофайл"));
            pTitle.setText(who + "  ·  " + timeFmt(it.time));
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

    void stopAndHidePlayer() {
        releasePlayer();
        cur = null;
        player.setVisibility(View.GONE);
        adapter.notifyDataSetChanged();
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
            if (o instanceof Item) {
                Item cand = (Item) o;
                if (!cand.isTextOnly && !cand.sent && cand.path != null) return cand;
                if (cand.isTextOnly && cand.linkedAudio != null) return cand.linkedAudio;
            }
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
        if (it != null && it.path != null && played.add(it.path)) {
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

        TextView hint = tv("Записи берутся из Store (уведомления WhatsApp). "
                + "Кнопка ▶ в карточке запускает связанное аудио (по имени файла или времени), "
                + "а миниатюра открывает фото, стикер или видео.", 13, SUB, false);
        l.addView(hint);

        TextView status = tv(listenerOn() ? "Доступ к уведомлениям: включён"
                : "Доступ к уведомлениям: выключен", 14, TXT, true);
        status.setPadding(0, dp(12), 0, dp(4));
        l.addView(status);

        Button bAcc = new Button(this);
        bAcc.setText("Открыть настройки доступа к уведомлениям");
        bAcc.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        l.addView(bAcc);

        Switch swAuto = new Switch(this);
        swAuto.setText("Автоматически включать следующее (более новое)");
        swAuto.setChecked(sp.getBoolean("auto_next", true));
        swAuto.setPadding(0, dp(16), 0, dp(10));
        swAuto.setOnCheckedChangeListener((CompoundButton b, boolean on) ->
                sp.edit().putBoolean("auto_next", on).apply());
        l.addView(swAuto);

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

                vh.name = tv("", 15, ACC, true);
                vh.name.setSingleLine(true);
                vh.name.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(vh.name);

                vh.bodyRow = new LinearLayout(MainActivity.this);
                vh.bodyRow.setOrientation(LinearLayout.VERTICAL);
                vh.body = tv("", 15, TXT, false);
                vh.body.setMaxLines(4);
                vh.body.setEllipsize(TextUtils.TruncateAt.END);
                vh.bodyRow.addView(vh.body);

                vh.thumbBox = new FrameLayout(MainActivity.this);
                vh.thumbBox.setVisibility(View.GONE);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(dp(140), dp(84));
                tlp.topMargin = dp(6);
                vh.thumbBox.setLayoutParams(tlp);

                vh.thumb = new ImageView(MainActivity.this);
                vh.thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                vh.thumb.setBackgroundColor(CARD);
                vh.thumbBox.addView(vh.thumb, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                vh.mediaBadge = tv("", 11, TXT, true);
                vh.mediaBadge.setBackgroundColor(0xAA000000);
                vh.mediaBadge.setPadding(dp(6), dp(2), dp(6), dp(2));
                FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM | Gravity.START);
                blp.leftMargin = dp(6);
                blp.bottomMargin = dp(6);
                vh.thumbBox.addView(vh.mediaBadge, blp);

                vh.bodyRow.addView(vh.thumbBox);
                col.addView(vh.bodyRow);

                vh.sub = tv("", 12, SUB, false);
                vh.sub.setPadding(0, dp(2), 0, 0);
                col.addView(vh.sub);

                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                cp.leftMargin = dp(12);
                r.addView(col, cp);

                vh.playBtn = tv("▶", 18, ACC, true);
                vh.playBtn.setPadding(dp(10), dp(8), dp(4), dp(8));
                vh.playBtn.setVisibility(View.GONE);
                r.addView(vh.playBtn);

                r.setTag(vh);
                cv = r;
            } else {
                vh = (VH) cv.getTag();
            }

            Item it = (Item) o;
            if (it.isTextOnly) {
                boolean hasAudio = it.linkedAudio != null;
                boolean isAudioCur = hasAudio && it.linkedAudio == cur;

                vh.icon.setText(hasAudio ? (isAudioCur && isPlayingNow() ? "❚❚" : "▶") : "T");
                vh.name.setText(it.sender != null ? it.sender : "Сообщение");
                vh.name.setTextColor(ACC);

                vh.body.setVisibility(View.VISIBLE);
                vh.body.setText(it.text);

                if (hasAudio || it.mentionsVoice) {
                    vh.playBtn.setVisibility(View.VISIBLE);
                    vh.playBtn.setText(isAudioCur && isPlayingNow() ? "❚❚" : "▶");
                    vh.playBtn.setTextColor(hasAudio ? ACC : SUB);
                    vh.playBtn.setOnClickListener(v -> {
                        if (hasAudio) toggle(it.linkedAudio);
                        else toast("Аудиофайл не найден рядом с текстом");
                    });
                } else {
                    vh.playBtn.setVisibility(View.GONE);
                    vh.playBtn.setOnClickListener(null);
                }

                if (it.linkedVideo != null) {
                    vh.thumbBox.setVisibility(View.VISIBLE);
                    vh.thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    vh.mediaBadge.setText("▶ ВИДЕО");
                    loadThumb(it.linkedVideo.path, true, vh.thumb);
                    vh.thumbBox.setOnClickListener(v -> openVideo(it.linkedVideo.path));
                } else if (it.linkedImage != null) {
                    vh.thumbBox.setVisibility(View.VISIBLE);
                    vh.thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    vh.mediaBadge.setText("ФОТО");
                    loadThumb(it.linkedImage.path, false, vh.thumb);
                    vh.thumbBox.setOnClickListener(v -> openPhoto(it.linkedImage.path));
                } else if (it.linkedSticker != null) {
                    vh.thumbBox.setVisibility(View.VISIBLE);
                    vh.thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    vh.mediaBadge.setText("СТИКЕР");
                    loadThumb(it.linkedSticker.path, false, vh.thumb);
                    vh.thumbBox.setOnClickListener(v -> openPhoto(it.linkedSticker.path));
                } else {
                    vh.thumbBox.setVisibility(View.GONE);
                    vh.thumb.setImageBitmap(null);
                    vh.thumbBox.setOnClickListener(null);
                }

                StringBuilder info = new StringBuilder(timeFmt(it.time));
                if (hasAudio) {
                    info.append(" · Аудио ").append(durText(it.linkedAudio));
                } else if (it.mentionsVoice) {
                    info.append(" · Аудио не найдено");
                }
                if (it.linkedVideo != null) {
                    info.append(" · Видео");
                } else if (it.linkedImage != null) {
                    info.append(" · Фото");
                } else if (it.linkedSticker != null) {
                    info.append(" · Стикер");
                }
                vh.sub.setText(info.toString());
                cv.setBackgroundColor(isAudioCur ? CARD : 0x00000000);
                return cv;
            }

            boolean isCur = it == cur;
            vh.playBtn.setVisibility(View.GONE);
            vh.thumbBox.setVisibility(View.GONE);
            vh.thumb.setImageBitmap(null);
            vh.body.setVisibility(View.GONE);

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
