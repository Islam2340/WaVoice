package com.wavoice.app;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.MediaStore;
import android.provider.Settings;
import android.system.Os;
import android.system.StructStat;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.util.Size;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity {

    static final int BG = 0xFF111111, CARD = 0xFF1E1E20, TXT = 0xFFEDEDED, SUB = 0xFF9A9A9A, ACC = 0xFF25D366;
    static final float[] SPEEDS = {1f, 1.25f, 1.5f, 2f};
    static final String[] SPEED_NAMES = {"1x", "1.25x", "1.5x", "2x"};

    // Порядок вкладок: Тексты, Голосовые, Аудио, Фото/видео, Статусы
    static final int TAB_TEXTS = 0, TAB_VOICE = 1, TAB_AUDIO = 2, TAB_MEDIA = 3, TAB_STATUS = 4;
    static final int KIND_VOICE = 0, KIND_AUDIO = 1, KIND_MEDIA = 2, KIND_STATUS = 3;

    static final ThreadLocal<SimpleDateFormat> DAY_FMT = new ThreadLocal<SimpleDateFormat>() {
        @Override
        protected SimpleDateFormat initialValue() {
            return new SimpleDateFormat("d MMMM yyyy", new Locale("ru"));
        }
    };
    static final ThreadLocal<SimpleDateFormat> TIME_FMT = new ThreadLocal<SimpleDateFormat>() {
        @Override
        protected SimpleDateFormat initialValue() {
            return new SimpleDateFormat("HH:mm", Locale.getDefault());
        }
    };
    static final ThreadLocal<SimpleDateFormat> FULL_FMT = new ThreadLocal<SimpleDateFormat>() {
        @Override
        protected SimpleDateFormat initialValue() {
            return new SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault());
        }
    };

    static class Item {
        String path;
        long time, len, dur;
        boolean voice, sent;
        String label;
        int kind; // 0 голосовое, 1 аудио, 2 фото/видео, 3 статус

        String key() {
            return path + "|" + len;
        }
    }

    static class GridRow {
        final Item[] items = new Item[3];
        int count = 0;
    }

    static class VH {
        TextView icon, name, sub;
        ImageView thumb;
    }

    static class TextEntry {
        final Store.Msg msg;
        Item linkedAudio;
        Item linkedMedia;
        Item linkedSticker;
        boolean mentionsAudio;
        boolean mentionsMedia;
        boolean mentionsSticker;

        TextEntry(Store.Msg m) {
            this.msg = m;
        }
    }

    static class MVH {
        TextView name, text, sub, playBtn, mediaBadge;
        ImageView thumb;
        FrameLayout thumbBox;
    }

    static class GVH {
        final FrameLayout[] cells = new FrameLayout[3];
        final ImageView[] thumbs = new ImageView[3];
        final TextView[] labels = new TextView[3];
        final TextView[] vids = new TextView[3];
        final TextView[] sents = new TextView[3];
    }

    static final class SearchIconView extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        SearchIconView(Context c, float density) {
            super(c);
            p.setColor(TXT);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2f * density);
            p.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() * 0.45f;
            float cy = getHeight() * 0.45f;
            float r = Math.min(getWidth(), getHeight()) * 0.20f;
            canvas.drawCircle(cx, cy, r, p);
            float d = r * 0.72f;
            canvas.drawLine(cx + d, cy + d, cx + r * 1.45f, cy + r * 1.45f, p);
        }
    }

    static final class RefreshIconView extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path arrow = new Path();
        final RectF arc = new RectF();
        int color = TXT;

        RefreshIconView(Context c, float density) {
            super(c);
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.1f * density);
            p.setStrokeCap(Paint.Cap.ROUND);
            fill.setColor(color);
            fill.setStyle(Paint.Style.FILL);
        }

        void setIconColor(int col) {
            if (color == col) return;
            color = col;
            p.setColor(col);
            fill.setColor(col);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float cx = w * 0.5f, cy = h * 0.5f;
            float r = Math.min(w, h) * 0.25f;
            arc.set(cx - r, cy - r, cx + r, cy + r);
            canvas.drawArc(arc, 55f, 270f, false, p);

            double rad = Math.toRadians(-35.0);
            float cos = (float) Math.cos(rad);
            float sin = (float) Math.sin(rad);
            float px = cx + r * cos;
            float py = cy + r * sin;
            float tx = -sin, ty = cos;
            float nx = cos, ny = sin;
            float ah = r * 0.54f;

            arrow.reset();
            arrow.moveTo(px + tx * ah * 0.35f, py + ty * ah * 0.35f);
            arrow.lineTo(px - tx * ah * 0.65f + nx * ah * 0.55f, py - ty * ah * 0.65f + ny * ah * 0.55f);
            arrow.lineTo(px - tx * ah * 0.65f - nx * ah * 0.55f, py - ty * ah * 0.65f - ny * ah * 0.55f);
            arrow.close();
            canvas.drawPath(arrow, fill);
        }
    }

    final class SwipeFrameLayout extends FrameLayout {
        static final int MODE_NONE = 0, MODE_HORIZ = 1, MODE_PULL = 2, MODE_SCROLL = 3;
        final int touchSlop;
        float downX, downY, startX, startY, pullDist = 0f;
        int mode = MODE_NONE;
        VelocityTracker vt;

        SwipeFrameLayout(Context c) {
            super(c);
            touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();
        }

        private boolean isAtTop() {
            if (list.getVisibility() != View.VISIBLE || list.getChildCount() == 0) return true;
            return list.getFirstVisiblePosition() == 0
                    && list.getChildAt(0).getTop() >= list.getListPaddingTop();
        }

        private void setShiftX(float x) {
            list.animate().cancel();
            emptyTv.animate().cancel();
            list.setTranslationX(x);
            emptyTv.setTranslationX(x);
        }

        private void snapBackX() {
            DecelerateInterpolator interp = new DecelerateInterpolator();
            list.animate().translationX(0f).setDuration(140).setInterpolator(interp).start();
            emptyTv.animate().translationX(0f).setDuration(140).setInterpolator(interp).start();
        }

        private void setPull(float dy) {
            float maxPull = dp(104);
            float trig = dp(64);
            pullDist = Math.max(0f, Math.min(maxPull, dy * 0.48f));
            list.animate().cancel();
            emptyTv.animate().cancel();
            list.setTranslationY(pullDist * 0.42f);
            emptyTv.setTranslationY(pullDist * 0.42f);
            if (pullBadge != null) {
                pullBadge.animate().cancel();
                pullBadge.setVisibility(View.VISIBLE);
                pullBadge.setTranslationY(pullDist - dp(44));
                pullBadge.setAlpha(Math.min(1f, pullDist / dp(36)));
                float sc = pullDist >= trig ? 1.12f : (0.85f + 0.15f * Math.min(1f, pullDist / trig));
                pullBadge.setScaleX(sc);
                pullBadge.setScaleY(sc);
            }
            if (pullIcon != null) {
                pullIcon.setRotation(pullDist * 3.6f);
                pullIcon.setIconColor(pullDist >= trig ? ACC : TXT);
            }
        }

        private void snapBackPull() {
            DecelerateInterpolator interp = new DecelerateInterpolator();
            list.animate().translationY(0f).setDuration(160).setInterpolator(interp).start();
            emptyTv.animate().translationY(0f).setDuration(160).setInterpolator(interp).start();
            if (pullBadge != null) {
                pullBadge.animate()
                        .translationY(-dp(52))
                        .alpha(0f)
                        .scaleX(0.85f)
                        .scaleY(0.85f)
                        .setDuration(160)
                        .setInterpolator(interp)
                        .withEndAction(() -> {
                            if (mode != MODE_PULL) pullBadge.setVisibility(View.GONE);
                        })
                        .start();
            }
            pullDist = 0f;
        }

        private void clearTracker() {
            if (vt != null) {
                vt.recycle();
                vt = null;
            }
            mode = MODE_NONE;
            pullDist = 0f;
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                clearTracker();
                downX = ev.getX();
                downY = ev.getY();
                vt = VelocityTracker.obtain();
                vt.addMovement(ev);
                return false;
            }
            if (act == MotionEvent.ACTION_MOVE) {
                if (mode == MODE_SCROLL || ev.getPointerCount() > 1) return false;
                if (vt == null) vt = VelocityTracker.obtain();
                vt.addMovement(ev);
                float dx = ev.getX() - downX;
                float dy = ev.getY() - downY;
                float adx = Math.abs(dx), ady = Math.abs(dy);
                if (mode == MODE_NONE) {
                    if (adx > touchSlop && adx > ady * 1.35f) {
                        mode = MODE_HORIZ;
                        startX = ev.getX();
                        return true;
                    }
                    if (ady > touchSlop && ady > adx * 1.15f) {
                        if (dy > 0 && isAtTop()) {
                            mode = MODE_PULL;
                            startY = ev.getY();
                            return true;
                        }
                        mode = MODE_SCROLL;
                        return false;
                    }
                }
                return mode == MODE_HORIZ || mode == MODE_PULL;
            }
            if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                clearTracker();
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                return true;
            }
            if (act == MotionEvent.ACTION_MOVE) {
                if (ev.getPointerCount() > 1) return true;
                if (vt == null) vt = VelocityTracker.obtain();
                vt.addMovement(ev);
                if (mode == MODE_NONE) {
                    float dx = ev.getX() - downX;
                    float dy = ev.getY() - downY;
                    float adx = Math.abs(dx), ady = Math.abs(dy);
                    if (adx > touchSlop && adx > ady * 1.35f) {
                        mode = MODE_HORIZ;
                        startX = ev.getX();
                    } else if (ady > touchSlop && ady > adx * 1.15f) {
                        if (dy > 0 && isAtTop()) {
                            mode = MODE_PULL;
                            startY = ev.getY();
                        } else {
                            mode = MODE_SCROLL;
                            return false;
                        }
                    }
                }
                if (mode == MODE_HORIZ) {
                    float shift = ev.getX() - startX;
                    boolean edge = (shift > 0 && filter == 0) || (shift < 0 && filter == 4);
                    setShiftX(shift * (edge ? 0.14f : 0.45f));
                } else if (mode == MODE_PULL) {
                    setPull(ev.getY() - startY);
                }
                return true;
            }
            if (act == MotionEvent.ACTION_UP) {
                if (mode == MODE_HORIZ) {
                    if (vt == null) vt = VelocityTracker.obtain();
                    vt.addMovement(ev);
                    vt.computeCurrentVelocity(1000);
                    float vx = vt.getXVelocity();
                    float totalDx = ev.getX() - downX;
                    int w = getWidth();
                    boolean trigger = Math.abs(totalDx) > Math.max(dp(56), w * 0.18f)
                            || (Math.abs(vx) > dp(280) && Math.abs(totalDx) > dp(24)
                            && (vx * totalDx > 0));
                    if (trigger && totalDx < 0 && filter < 4) {
                        selectTab(filter + 1, 1);
                    } else if (trigger && totalDx > 0 && filter > 0) {
                        selectTab(filter - 1, -1);
                    } else {
                        snapBackX();
                    }
                } else if (mode == MODE_PULL) {
                    boolean doRefresh = pullDist >= dp(64);
                    snapBackPull();
                    if (doRefresh) {
                        reload(true);
                    }
                }
                clearTracker();
                return true;
            }
            if (act == MotionEvent.ACTION_CANCEL) {
                if (mode == MODE_HORIZ) snapBackX();
                else if (mode == MODE_PULL) snapBackPull();
                clearTracker();
                return true;
            }
            return super.onTouchEvent(ev);
        }
    }

    static final class ScanCache {
        final HashMap<String, long[]> files = new HashMap<>(); // path -> {time, len, hash}
        final HashMap<String, Long> dirs = new HashMap<>();    // dirPath -> dirMtime
        final HashMap<String, ArrayList<String>> byDir = new HashMap<>(); // dirPath -> paths

        void putFile(String path, long[] entry) {
            boolean existed = files.containsKey(path);
            files.put(path, entry);
            if (!existed) {
                int sl = path.lastIndexOf('/');
                if (sl > 0) {
                    String dir = path.substring(0, sl);
                    ArrayList<String> list = byDir.get(dir);
                    if (list == null) {
                        list = new ArrayList<>();
                        byDir.put(dir, list);
                    }
                    list.add(path);
                }
            }
        }

        void rebuildByDir() {
            byDir.clear();
            for (String path : files.keySet()) {
                int sl = path.lastIndexOf('/');
                if (sl <= 0) continue;
                String dir = path.substring(0, sl);
                ArrayList<String> list = byDir.get(dir);
                if (list == null) {
                    list = new ArrayList<>();
                    byDir.put(dir, list);
                }
                list.add(path);
            }
        }
    }

    SharedPreferences sp, durp;
    final Handler h = new Handler(Looper.getMainLooper());
    final ExecutorService scanEx = Executors.newSingleThreadExecutor();
    final ExecutorService audioEx = Executors.newSingleThreadExecutor();
    final ExecutorService durEx = Executors.newFixedThreadPool(2);
    final ExecutorService mediaEx = Executors.newSingleThreadExecutor();

    boolean voiceBusy = false, voiceFastBusy = false, voicePending = false, voicePendingForce = false, voiceFullDone = false;
    boolean audioBusy = false, audioFastBusy = false, audioPending = false, audioPendingForce = false, audioLoaded = false, audioSubDone = false;
    boolean mediaBusy = false, mediaFastBusy = false, mediaPending = false, mediaPendingForce = false, mediaLoaded = false, mediaSubDone = false;
    volatile int voiceGen = 0, audioGen = 0, mediaGen = 0;

    boolean resumed = false, fromViewer = false, manualSpin = false, minSpin = false;
    boolean lastAccess = false;
    String errText = null;
    volatile String searchQuery = "";

    ScanCache voiceCacheMem;
    ScanCache audioHashCacheMem;
    ScanCache audioSubCacheMem;
    ScanCache audioDiskCacheMem;
    ScanCache mediaHashCacheMem;
    ScanCache mediaSubCacheMem;
    ScanCache mediaDiskCacheMem;

    interface Snap {
        void on(ArrayList<Item> partial);
    }

    ArrayList<Object> rows = new ArrayList<>();
    ArrayList<ArrayList<Object>> lists = new ArrayList<>();
    final ArrayList<ArrayList<Item>> rawItems = new ArrayList<>();
    volatile ArrayList<Item> stickerItems = new ArrayList<>();
    ArrayList<Object> rowsText = new ArrayList<>();
    final HashSet<String> expanded = new HashSet<>();
    SharedPreferences.OnSharedPreferenceChangeListener prefL;

    final ExecutorService thumbEx = new ThreadPoolExecutor(
            3, 3, 0L, TimeUnit.MILLISECONDS,
            new LinkedBlockingDeque<Runnable>() {
                @Override
                public boolean offer(Runnable r) {
                    return offerFirst(r);
                }
            });

    final LruCache<String, Bitmap> thumbs = new LruCache<String, Bitmap>((int) (Runtime.getRuntime().maxMemory() / 16)) {
        @Override
        protected int sizeOf(String k, Bitmap b) {
            return b.getByteCount();
        }
    };

    final ConcurrentHashMap<String, Long> durCache = new ConcurrentHashMap<>();
    final HashMap<String, Long> durDirty = new HashMap<>();
    boolean durFlushPosted = false;

    HashSet<String> played = new HashSet<>();
    final HashSet<String> pending = new HashSet<>();
    boolean refreshPosted = false, dragging = false;
    int filter = TAB_TEXTS, speedIdx = 0;
    float density;
    int tileSize;

    // AudioFocus & Proximity
    AudioManager am;
    AudioFocusRequest focusReq;
    boolean hasFocus = false, pausedByFocus = false;
    SensorManager sm;
    Sensor proxSensor;
    PowerManager.WakeLock proxLock;
    boolean proxRegistered = false, nearEar = false, earpieceActive = false;
    int pausedPos = 0;

    RefreshIconView bRefresh, pullIcon;
    FrameLayout pullBadge;
    ObjectAnimator refreshAnim;
    ListView list;
    BaseAdapter adapter;
    TextView banner, emptyTv;
    LinearLayout searchBar;
    EditText searchEt;
    HorizontalScrollView chipScroll;
    final TextView[] chips = new TextView[5];
    final int[] tabPos = new int[5];
    final int[] tabTop = new int[5];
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

    final Runnable flushDurRun = this::flushDur;
    final Runnable searchRun = this::applySearch;
    final Runnable stopMinSpinRun = () -> {
        minSpin = false;
        checkManualSpinDone();
    };
    final Runnable autoRefreshRun = () -> {
        if (resumed && hasAccess()) reload(false);
    };

    final SensorEventListener proxListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent ev) {
            if (!isPlayingNow() || cur == null || !sp.getBoolean("prox_on", true)) return;
            if (isHeadsetConnected()) return;
            float dist = ev.values[0];
            float maxR = proxSensor != null ? proxSensor.getMaximumRange() : 5f;
            boolean near = dist < Math.min(maxR, 5f);
            if (near == nearEar) return;
            nearEar = near;
            if (near) {
                int pos = 0;
                try {
                    if (mp != null) pos = Math.max(0, mp.getCurrentPosition() - 500);
                } catch (Exception ignored) {
                }
                playAt(cur, pos, true);
            } else if (earpieceActive) {
                pauseFromEar();
            }
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {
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
        tileSize = Math.max(dp(90), (getResources().getDisplayMetrics().widthPixels - dp(16)) / 3);
        for (int i = 0; i < 4; i++) rawItems.add(new ArrayList<Item>());

        sp = getSharedPreferences("wavoice", MODE_PRIVATE);
        durp = getSharedPreferences("durations", MODE_PRIVATE);
        for (Map.Entry<String, ?> e : durp.getAll().entrySet()) {
            if (e.getValue() instanceof Long) {
                durCache.put(e.getKey(), (Long) e.getValue());
            }
        }

        am = (AudioManager) getSystemService(AUDIO_SERVICE);
        focusReq = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .setOnAudioFocusChangeListener(this::onAudioFocusChange, h)
                .build();
        sm = (SensorManager) getSystemService(SENSOR_SERVICE);
        if (sm != null) proxSensor = sm.getDefaultSensor(Sensor.TYPE_PROXIMITY);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null && pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
            proxLock = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "wavoice:prox");
        }

        prefL = (prefs, key) -> {
            if ("texts_ver".equals(key)) {
                h.post(() -> {
                    rowsText = buildTextRows();
                    if (filter == TAB_TEXTS) rebuild();
                });
            } else if ("names_ver".equals(key)) {
                h.post(() -> {
                    if (resumed) {
                        h.removeCallbacks(autoRefreshRun);
                        h.postDelayed(autoRefreshRun, 1200);
                    }
                });
            }
        };
        sp.registerOnSharedPreferenceChangeListener(prefL);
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
        head.setPadding(dp(16), dp(10), dp(4), dp(4));
        head.addView(tv("WaSpy", 20, TXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        SearchIconView bSearch = new SearchIconView(this, density);
        bSearch.setOnClickListener(v -> toggleSearch());
        head.addView(bSearch, new LinearLayout.LayoutParams(dp(44), dp(40)));

        bRefresh = new RefreshIconView(this, density);
        bRefresh.setOnClickListener(v -> reload(true));
        head.addView(bRefresh, new LinearLayout.LayoutParams(dp(44), dp(40)));

        TextView bSet = tv("⚙", 24, TXT, false);
        bSet.setPadding(dp(12), dp(6), dp(12), dp(6));
        bSet.setOnClickListener(v -> showSettings());
        head.addView(bSet);
        root.addView(head);

        // search bar
        searchBar = new LinearLayout(this);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable sbg = new GradientDrawable();
        sbg.setColor(CARD);
        sbg.setCornerRadius(dp(12));
        searchBar.setBackground(sbg);
        searchBar.setPadding(dp(12), dp(2), dp(4), dp(2));
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sblp.setMargins(dp(12), dp(2), dp(12), dp(6));
        searchBar.setVisibility(View.GONE);

        searchEt = new EditText(this);
        searchEt.setHint("Поиск по имени или тексту…");
        searchEt.setHintTextColor(SUB);
        searchEt.setTextColor(TXT);
        searchEt.setTextSize(15);
        searchEt.setSingleLine(true);
        searchEt.setBackground(null);
        searchEt.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchEt.setPadding(0, dp(8), 0, dp(8));
        searchEt.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                searchQuery = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                h.removeCallbacks(searchRun);
                h.postDelayed(searchRun, 120);
            }
        });
        searchBar.addView(searchEt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView bClearS = tv("✕", 18, SUB, false);
        bClearS.setPadding(dp(12), dp(6), dp(12), dp(6));
        bClearS.setOnClickListener(v -> {
            if (searchEt.getText().length() > 0) searchEt.setText("");
            else toggleSearch();
        });
        searchBar.addView(bClearS);
        root.addView(searchBar, sblp);

        // chips: Тексты, Голосовые, Аудио, Фото/видео, Статусы
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setPadding(dp(12), dp(4), dp(12), dp(8));
        String[] cn = {"Тексты", "Голосовые", "Аудио", "Фото/видео", "Статусы"};
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            TextView c = tv(cn[i], 14, TXT, false);
            c.setPadding(dp(14), dp(7), dp(14), dp(7));
            c.setOnClickListener(v -> selectTab(idx, 0));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            chipRow.addView(c, lp);
            chips[i] = c;
        }
        updateChips();
        chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.addView(chipRow);
        root.addView(chipScroll);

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
            if (pos < 0 || pos >= rows.size()) return;
            Object o = rows.get(pos);
            if (o instanceof Item) {
                Item it = (Item) o;
                if (it.kind >= KIND_MEDIA) openViewer(it);
                else toggle(it);
            } else if (o instanceof TextEntry) {
                TextEntry te = (TextEntry) o;
                Store.Msg m = te.msg;
                String ek = m.id + "|" + m.t;
                if (!expanded.remove(ek)) expanded.add(ek);
                adapter.notifyDataSetChanged();
            }
        });
        list.setOnItemLongClickListener((parent, view, pos, id) -> {
            if (pos < 0 || pos >= rows.size()) return false;
            Object o = rows.get(pos);
            if (o instanceof TextEntry) {
                showMsgMenu(((TextEntry) o).msg);
                return true;
            }
            if (o instanceof Item) {
                showItemMenu((Item) o);
                return true;
            }
            return false;
        });

        TextView empty = tv("Загрузка…", 16, SUB, false);
        emptyTv = empty;
        empty.setGravity(Gravity.CENTER);
        SwipeFrameLayout fl = new SwipeFrameLayout(this);
        fl.addView(list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        fl.addView(empty, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        list.setEmptyView(empty);

        pullBadge = new FrameLayout(this);
        GradientDrawable pbg = new GradientDrawable();
        pbg.setShape(GradientDrawable.OVAL);
        pbg.setColor(CARD);
        pbg.setStroke(dp(1), 0x44FFFFFF);
        pullBadge.setBackground(pbg);
        pullBadge.setElevation(dp(4));
        pullIcon = new RefreshIconView(this, density);
        pullBadge.addView(pullIcon, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        pullBadge.setTranslationY(-dp(52));
        pullBadge.setAlpha(0f);
        pullBadge.setVisibility(View.GONE);
        fl.addView(pullBadge, new FrameLayout.LayoutParams(
                dp(38), dp(38), Gravity.TOP | Gravity.CENTER_HORIZONTAL));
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
        LinearLayout tRow = new LinearLayout(this);
        tRow.setGravity(Gravity.CENTER_VERTICAL);
        tRow.addView(pTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView bClose = tv("✕", 20, SUB, false);
        bClose.setPadding(dp(14), dp(4), dp(4), dp(4));
        bClose.setOnClickListener(v -> closePlayer());
        tRow.addView(bClose);
        player.addView(tRow);

        LinearLayout sRow = new LinearLayout(this);
        sRow.setGravity(Gravity.CENTER_VERTICAL);
        seek = new SeekBar(this);
        seek.setProgressTintList(ColorStateList.valueOf(ACC));
        seek.setThumbTintList(ColorStateList.valueOf(ACC));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser) {
                    if (mp != null) {
                        try {
                            mp.seekTo(p);
                        } catch (Exception ignored) {
                        }
                    } else if (cur != null) {
                        pausedPos = p;
                        pTime.setText(fmt(p) + " / " + fmt(s.getMax()));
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
        rowsText = buildTextRows();
        rebuild();
    }

    void toggleSearch() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (searchBar.getVisibility() == View.VISIBLE) {
            searchBar.setVisibility(View.GONE);
            searchEt.setText("");
            searchQuery = "";
            if (imm != null) imm.hideSoftInputFromWindow(searchEt.getWindowToken(), 0);
            applySearch();
        } else {
            searchBar.setVisibility(View.VISIBLE);
            searchEt.requestFocus();
            if (imm != null) imm.showSoftInput(searchEt, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    void applySearch() {
        resetTabScrolls();
        rowsText = buildTextRows();
        boolean showSent = sp.getBoolean("show_sent", true);
        boolean gridOn = sp.getBoolean("grid_on", true);
        String q = searchQuery;
        for (int k = 0; k < 4; k++) {
            ArrayList<Item> raw = rawItems.get(k);
            if (!raw.isEmpty() || k < lists.size()) {
                setList(k, buildRows(raw, k, showSent, gridOn, q));
            }
        }
        rebuild();
    }

    @Override
    public void onBackPressed() {
        if (searchBar != null && searchBar.getVisibility() == View.VISIBLE) {
            toggleSearch();
            return;
        }
        super.onBackPressed();
    }

    void updateChips() {
        for (int i = 0; i < 5; i++) {
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(18));
            g.setColor(i == filter ? ACC : CARD);
            chips[i].setBackground(g);
            chips[i].setTextColor(i == filter ? 0xFF111111 : TXT);
        }
    }

    void saveTabScroll() {
        if (list == null || filter < 0 || filter >= 5) return;
        tabPos[filter] = list.getFirstVisiblePosition();
        View v = list.getChildAt(0);
        tabTop[filter] = v == null ? 0 : v.getTop();
    }

    void resetTabScrolls() {
        for (int i = 0; i < 5; i++) {
            tabPos[i] = 0;
            tabTop[i] = 0;
        }
    }

    void scrollChipTo(final int idx) {
        if (chipScroll == null || idx < 0 || idx >= 5 || chips[idx] == null) return;
        chipScroll.post(() -> {
            View ch = chips[idx];
            int target = ch.getLeft() - (chipScroll.getWidth() - ch.getWidth()) / 2;
            chipScroll.smoothScrollTo(Math.max(0, target), 0);
        });
    }

    void selectTab(int idx, int animDir) {
        if (idx < 0 || idx >= 5) return;
        if (idx == filter) {
            list.animate().cancel();
            emptyTv.animate().cancel();
            list.setTranslationX(0f);
            emptyTv.setTranslationX(0f);
            if (!rows.isEmpty()) list.setSelection(0);
            return;
        }
        saveTabScroll();
        filter = idx;
        updateChips();
        scrollChipTo(idx);
        rebuild();
        if (tabPos[idx] < rows.size()) {
            list.setSelectionFromTop(tabPos[idx], tabTop[idx]);
        } else {
            list.setSelection(0);
        }
        if (idx == TAB_AUDIO && !audioLoaded) triggerAudio(false);
        if (idx == TAB_MEDIA && !mediaLoaded) triggerMedia(false);
        checkManualSpinDone();

        list.animate().cancel();
        emptyTv.animate().cancel();
        if (animDir != 0) {
            float start = (list.getWidth() > 0 ? list.getWidth() : dp(320)) * 0.28f * animDir;
            DecelerateInterpolator interp = new DecelerateInterpolator();
            list.setTranslationX(start);
            emptyTv.setTranslationX(start);
            list.animate().translationX(0f).setDuration(180).setInterpolator(interp).start();
            emptyTv.animate().translationX(0f).setDuration(180).setInterpolator(interp).start();
        } else {
            list.setTranslationX(0f);
            emptyTv.setTranslationX(0f);
        }
    }

    boolean curTabFastBusy() {
        if (filter == TAB_VOICE || filter == TAB_STATUS) return voiceFastBusy;
        if (filter == TAB_AUDIO) return audioFastBusy;
        if (filter == TAB_MEDIA) return mediaFastBusy;
        return false;
    }

    void checkManualSpinDone() {
        if (manualSpin && !minSpin && !curTabFastBusy()) {
            manualSpin = false;
        }
        updateRefreshSpinner();
    }

    void updateRefreshSpinner() {
        if (bRefresh == null) return;
        boolean active = manualSpin || curTabFastBusy();
        if (active) {
            bRefresh.setIconColor(ACC);
            if (refreshAnim == null) {
                refreshAnim = ObjectAnimator.ofFloat(bRefresh, "rotation", 0f, 360f);
                refreshAnim.setDuration(750);
                refreshAnim.setRepeatCount(ObjectAnimator.INFINITE);
                refreshAnim.setInterpolator(new LinearInterpolator());
            }
            if (!refreshAnim.isRunning()) {
                refreshAnim.start();
            }
        } else {
            bRefresh.setIconColor(TXT);
            if (refreshAnim != null && refreshAnim.isRunning()) {
                refreshAnim.cancel();
            }
            bRefresh.setRotation(0f);
        }
    }

    void startManualSpin() {
        manualSpin = true;
        minSpin = true;
        h.removeCallbacks(stopMinSpinRun);
        h.postDelayed(stopMinSpinRun, 550);
        updateRefreshSpinner();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        updateBanner();
        if (fromViewer) {
            fromViewer = false;
            rowsText = buildTextRows();
            if (filter == TAB_TEXTS) rebuild();
            return;
        }
        reload(false);
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        h.removeCallbacks(autoRefreshRun);
        flushDur();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        h.removeCallbacks(stopMinSpinRun);
        h.removeCallbacks(autoRefreshRun);
        if (refreshAnim != null) refreshAnim.cancel();
        flushDur();
        releasePlayer();
        scanEx.shutdownNow();
        audioEx.shutdownNow();
        durEx.shutdownNow();
        thumbEx.shutdownNow();
        mediaEx.shutdownNow();
        sp.unregisterOnSharedPreferenceChangeListener(prefL);
    }

    // ---------- context menus ----------

    void showMsgMenu(final Store.Msg m) {
        String[] actions = {
                "Копировать текст",
                "Копировать с именем и временем",
                "Поделиться",
                "Удалить из журнала"
        };
        new AlertDialog.Builder(this)
                .setTitle(m.label)
                .setItems(actions, (d, which) -> {
                    if (which == 0) {
                        copyText(m.text);
                    } else if (which == 1) {
                        copyText(m.label + " (" + FULL_FMT.get().format(new Date(m.t)) + "):\n" + m.text);
                    } else if (which == 2) {
                        Intent i = new Intent(Intent.ACTION_SEND);
                        i.setType("text/plain");
                        i.putExtra(Intent.EXTRA_TEXT, m.label + ":\n" + m.text);
                        startActivity(Intent.createChooser(i, "Поделиться"));
                    } else if (which == 3) {
                        Store.deleteText(this, m.id);
                        rowsText = buildTextRows();
                        rebuild();
                        toast("Удалено");
                    }
                })
                .show();
    }

    void copyText(String s) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("WaSpy", s));
            toast("Скопировано");
        }
    }

    void showItemMenu(final Item it) {
        String[] actions = {
                "Поделиться",
                "Сохранить в Загрузки",
                "Информация о файле"
        };
        new AlertDialog.Builder(this)
                .setTitle(titleOf(it))
                .setItems(actions, (d, which) -> {
                    final File f = new File(it.path);
                    if (which == 0) {
                        ShareProvider.shareFile(this, f);
                    } else if (which == 1) {
                        new Thread(() -> {
                            final String msg = ShareProvider.saveToDownloads(MainActivity.this, f);
                            h.post(() -> toast(msg));
                        }).start();
                    } else if (which == 2) {
                        String info = "Файл: " + f.getName()
                                + "\nДата: " + FULL_FMT.get().format(new Date(it.time))
                                + "\nРазмер: " + fmtSize(it.len)
                                + (it.label != null ? "\nОтправитель: " + it.label : "")
                                + (it.sent ? "\nТип: Исходящее" : "")
                                + "\n\nПуть:\n" + it.path;
                        new AlertDialog.Builder(this)
                                .setTitle("Информация")
                                .setMessage(info)
                                .setPositiveButton("ОК", null)
                                .show();
                    }
                })
                .show();
    }

    static String fmtSize(long bytes) {
        if (bytes < 1024) return bytes + " Б";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f КБ", bytes / 1024.0);
        return String.format(Locale.US, "%.2f МБ", bytes / (1024.0 * 1024.0));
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
        reload(true);
    }

    boolean listenerOn() {
        String s = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(getPackageName());
    }

    void updateBanner() {
        if (!hasAccess()) {
            banner.setText("Нужен доступ к файлам. Нажмите здесь, чтобы разрешить.");
            banner.setVisibility(View.VISIBLE);
        } else if ((sp.getBoolean("names_on", true) || sp.getBoolean("text_on", true)) && !listenerOn()) {
            banner.setText("Чтобы видеть имена и текст, включите доступ к уведомлениям (нажмите здесь).");
            banner.setVisibility(View.VISIBLE);
        } else {
            banner.setVisibility(View.GONE);
        }
    }

    // ---------- loading ----------

    static long statMtimeMs(StructStat st) {
        if (Build.VERSION.SDK_INT >= 27 && st.st_mtim != null) {
            return st.st_mtim.tv_sec * 1000L + st.st_mtim.tv_nsec / 1000000L;
        }
        return st.st_mtime * 1000L;
    }

    static long statCtimeMs(StructStat st) {
        if (Build.VERSION.SDK_INT >= 27 && st.st_ctim != null) {
            return st.st_ctim.tv_sec * 1000L + st.st_ctim.tv_nsec / 1000000L;
        }
        return st.st_ctime * 1000L;
    }

    static long[] statFile(String path) {
        try {
            StructStat st = Os.lstat(path);
            return new long[]{statMtimeMs(st), st.st_size};
        } catch (Throwable t) {
            File f = new File(path);
            return new long[]{f.lastModified(), f.length()};
        }
    }

    static long[] statStickerFile(String path) {
        try {
            StructStat st = Os.lstat(path);
            long mt = statMtimeMs(st);
            long ct = statCtimeMs(st);
            return new long[]{Math.max(mt, ct), st.st_size};
        } catch (Throwable t) {
            File f = new File(path);
            return new long[]{f.lastModified(), f.length()};
        }
    }

    static long statDirMtime(String path) {
        try {
            return statMtimeMs(Os.lstat(path));
        } catch (Throwable t) {
            return new File(path).lastModified();
        }
    }

    void reload(boolean force) {
        updateBanner();
        errText = null;
        lastAccess = hasAccess();
        rowsText = buildTextRows();
        if (!lastAccess) {
            lists = new ArrayList<>();
            for (int i = 0; i < 4; i++) rawItems.set(i, new ArrayList<Item>());
            stickerItems = new ArrayList<>();
            mediaLoaded = false;
            audioLoaded = false;
            voiceFastBusy = false;
            audioFastBusy = false;
            mediaFastBusy = false;
            manualSpin = false;
            minSpin = false;
            updateRefreshSpinner();
            rebuild();
            return;
        }
        if (force) {
            startManualSpin();
            mediaLoaded = false;
            audioLoaded = false;
            audioSubDone = false;
            mediaSubDone = false;
            resetTabScrolls();
        }
        if (filter == TAB_TEXTS) rebuild();

        triggerVoice(force);
        triggerAudio(force);
        if ((filter == TAB_MEDIA || filter == TAB_TEXTS) && (force || !mediaLoaded)) {
            triggerMedia(force);
        }
        checkManualSpinDone();
    }

    // ---------- stickers ----------

    static final String[] STICKER_ROOTS = {
            "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Stickers",
            "WhatsApp/Media/WhatsApp Stickers",
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Stickers",
            "WhatsApp Business/Media/WhatsApp Business Stickers"
    };

    void scanStickerDir(File dir, ArrayList<Item> out, HashSet<String> seenDirs) {
        if (!dir.isDirectory() || !seenDirs.add(canon(dir))) return;
        String dp = dir.getAbsolutePath();
        String[] names = dir.list();
        if (names == null) return;
        for (String n : names) {
            String l = n.toLowerCase(Locale.ROOT);
            if (!l.endsWith(".webp") && !l.endsWith(".png")) continue;
            String path = dp + "/" + n;
            long[] st = statStickerFile(path);
            if (st[1] <= 0) continue;
            Item it = new Item();
            it.path = path;
            it.time = st[0];
            it.len = st[1];
            it.kind = KIND_MEDIA;
            it.sent = path.contains("/Sent/");
            out.add(it);
        }
    }

    ArrayList<Item> scanStickers() {
        ArrayList<Item> out = new ArrayList<>();
        HashSet<String> seenDirs = new HashSet<>();
        File base = Environment.getExternalStorageDirectory();
        for (String d : STICKER_ROOTS) {
            File dir = new File(base, d);
            if (!dir.isDirectory()) continue;
            scanStickerDir(dir, out, seenDirs);
            File priv = new File(dir, "Private");
            if (priv.isDirectory()) scanStickerDir(priv, out, seenDirs);
        }
        Collections.sort(out, (a, b) -> Long.compare(b.time, a.time));
        return out;
    }

    // ---------- voice + statuses ----------

    void triggerVoice(boolean force) {
        if (!hasAccess()) return;
        if (force) voiceGen++;
        if (voiceBusy) {
            voicePending = true;
            if (force) voicePendingForce = true;
            return;
        }
        launchVoice(force);
    }

    void launchVoice(final boolean force) {
        final boolean namesOn = sp.getBoolean("names_on", true);
        final boolean dedupOn = sp.getBoolean("dedup_on", true);
        final boolean showSent = sp.getBoolean("show_sent", true);
        final boolean gridOn = sp.getBoolean("grid_on", true);
        final String q = searchQuery;
        final int gen = ++voiceGen;
        voiceBusy = true;
        if (force || rawItems.get(KIND_VOICE).isEmpty()) {
            voiceFastBusy = true;
            updateRefreshSpinner();
        }
        if ((filter == TAB_VOICE || filter == TAB_STATUS) && rows.isEmpty()) rebuild();
        try {
            scanEx.execute(() -> runVoice(gen, force, namesOn, dedupOn, showSent, gridOn, q));
        } catch (Exception ignored) {
            voiceBusy = false;
            voiceFastBusy = false;
            checkManualSpinDone();
        }
    }

    void finishVoiceUI(ArrayList<Item> raw0, ArrayList<Item> raw3,
                       ArrayList<Object> r0, ArrayList<Object> r3,
                       ArrayList<Object> rt, String q, boolean stage1Done, boolean allDone) {
        rawItems.set(KIND_VOICE, raw0);
        rawItems.set(KIND_STATUS, raw3);
        setList(KIND_VOICE, r0);
        setList(KIND_STATUS, r3);
        rowsText = rt;
        if (stage1Done) {
            voiceFastBusy = false;
            checkManualSpinDone();
        }
        if (allDone) {
            voiceBusy = false;
            voiceFastBusy = false;
            checkManualSpinDone();
        }
        if (!q.equals(searchQuery)) applySearch();
        else rebuild();
        if (allDone && voicePending) {
            boolean pf = voicePendingForce;
            voicePending = false;
            voicePendingForce = false;
            launchVoice(pf);
        }
    }

    void runVoice(int gen, boolean force, boolean namesOn, boolean dedupOn,
                  boolean showSent, boolean gridOn, String q) {
        try {
            if (voiceCacheMem == null) {
                voiceCacheMem = loadCache("v");
            }
            boolean[] changed = {false};

            stickerItems = scanStickers();

            HashSet<String> hotPrefixes = new HashSet<>();
            ArrayList<Item> hotItems = scanVoiceHot(voiceCacheMem, changed, hotPrefixes, showSent);
            HashSet<String> hotPaths = new HashSet<>(hotItems.size() * 2);
            for (Item it : hotItems) hotPaths.add(it.path);

            ArrayList<Item> stage1 = new ArrayList<>(hotItems.size() + voiceCacheMem.files.size());
            stage1.addAll(hotItems);
            ArrayList<String> stale = null;
            for (Map.Entry<String, long[]> e : voiceCacheMem.files.entrySet()) {
                String path = e.getKey();
                long[] c = e.getValue();
                if (c == null || c[1] <= 0) continue;
                int sl = path.lastIndexOf('/');
                String pref = sl >= 0 ? path.substring(0, sl + 1) : "";
                if (hotPrefixes.contains(pref)) {
                    if (!hotPaths.contains(path)) {
                        if (stale == null) stale = new ArrayList<>();
                        stale.add(path);
                    }
                    continue;
                }
                int kind = kindOf(path);
                if (kind != KIND_VOICE && kind != KIND_STATUS) continue;
                Item it = new Item();
                it.path = path;
                it.time = c[0];
                it.len = c[1];
                it.kind = kind;
                it.voice = kind == KIND_VOICE;
                it.sent = path.contains("/Sent/");
                stage1.add(it);
            }
            if (stale != null) {
                for (String p : stale) voiceCacheMem.files.remove(p);
                voiceCacheMem.rebuildByDir();
                changed[0] = true;
            }
            Collections.sort(stage1, (x, y) -> Long.compare(y.time, x.time));
            ArrayList<Item> proc1 = dedupOn ? dedup(stage1, voiceCacheMem, changed, 100) : stage1;
            if (namesOn) match(proc1);

            final ArrayList<Item> raw0 = filterKind(proc1, KIND_VOICE);
            final ArrayList<Item> raw3 = filterKind(proc1, KIND_STATUS);
            final ArrayList<Object> r0 = buildRows(raw0, KIND_VOICE, showSent, gridOn, q);
            final ArrayList<Object> r3 = buildRows(raw3, KIND_STATUS, showSent, gridOn, q);
            final ArrayList<Object> rt = buildTextRows();

            boolean needFull = force || !voiceFullDone;
            h.post(() -> finishVoiceUI(raw0, raw3, r0, r3, rt, q, true, !needFull));

            if (!needFull) {
                if (changed[0]) saveCache("v", voiceCacheMem);
                return;
            }
            if (gen != voiceGen) {
                h.post(() -> finishVoiceUI(raw0, raw3, r0, r3, rt, q, true, true));
                return;
            }

            ArrayList<Item> allVoice = scanKinds((1 << KIND_VOICE) | (1 << KIND_STATUS),
                    voiceCacheMem, changed, new int[1], null, gen, 0);
            if (gen != voiceGen) {
                h.post(() -> {
                    voiceBusy = false;
                    voiceFastBusy = false;
                    checkManualSpinDone();
                    if (voicePending) {
                        boolean pf = voicePendingForce;
                        voicePending = false;
                        voicePendingForce = false;
                        launchVoice(pf);
                    }
                });
                return;
            }
            HashSet<String> live = new HashSet<>(allVoice.size() * 2);
            for (Item it : allVoice) live.add(it.path);
            if (voiceCacheMem.files.size() > live.size()) {
                voiceCacheMem.files.keySet().retainAll(live);
                voiceCacheMem.rebuildByDir();
                changed[0] = true;
            }
            ArrayList<Item> proc2 = dedupOn ? dedup(allVoice, voiceCacheMem, changed, -1) : allVoice;
            if (namesOn) match(proc2);

            final ArrayList<Item> fRaw0 = filterKind(proc2, KIND_VOICE);
            final ArrayList<Item> fRaw3 = filterKind(proc2, KIND_STATUS);
            final ArrayList<Object> fr0 = buildRows(fRaw0, KIND_VOICE, showSent, gridOn, q);
            final ArrayList<Object> fr3 = buildRows(fRaw3, KIND_STATUS, showSent, gridOn, q);
            final ArrayList<Object> frt = buildTextRows();
            voiceFullDone = true;
            h.post(() -> finishVoiceUI(fRaw0, fRaw3, fr0, fr3, frt, q, true, true));
            if (changed[0]) saveCache("v", voiceCacheMem);
        } catch (Throwable t) {
            final String msg = String.valueOf(t);
            h.post(() -> {
                voiceBusy = false;
                voiceFastBusy = false;
                checkManualSpinDone();
                errText = "Ошибка загрузки: " + msg;
                rebuild();
            });
        }
    }

    ArrayList<Item> scanVoiceHot(ScanCache sc, boolean[] changed, HashSet<String> hotPrefixes, boolean showSent) {
        ArrayList<Item> out = new ArrayList<>();
        HashSet<String> seenRoots = new HashSet<>();
        File base = Environment.getExternalStorageDirectory();
        long now = System.currentTimeMillis();
        for (String d : ROOTS) {
            int kind = kindOf(d);
            if (kind != KIND_VOICE && kind != KIND_STATUS) continue;
            File f = new File(base, d);
            if (!f.isDirectory()) continue;
            if (!seenRoots.add(canon(f))) continue;

            scanDirFilesOnly(f, kind, out, sc, changed, hotPrefixes, now, -1);
            if (kind != KIND_VOICE) continue;
            String[] names = f.list();
            if (names == null) continue;

            ArrayList<String> weekDirs = new ArrayList<>();
            for (String n : names) {
                if (n.indexOf('.') >= 0) continue;
                if ("Sent".equals(n)) {
                    if (showSent) {
                        File sub = new File(f, n);
                        if (sub.isDirectory()) {
                            scanDirFilesOnly(sub, kind, out, sc, changed, hotPrefixes, now, 150);
                        }
                    }
                } else if ("Private".equals(n)) {
                    File sub = new File(f, n);
                    if (sub.isDirectory()) {
                        scanDirFilesOnly(sub, kind, out, sc, changed, hotPrefixes, now, 150);
                    }
                } else {
                    weekDirs.add(n);
                }
            }
            Collections.sort(weekDirs, Collections.reverseOrder());
            int checked = 0;
            for (String wn : weekDirs) {
                File sub = new File(f, wn);
                if (sub.isDirectory()) {
                    scanDirFilesOnly(sub, kind, out, sc, changed, hotPrefixes, now, -1);
                    if (++checked >= 2) break;
                }
            }
        }
        return out;
    }

    void scanDirFilesOnly(File dir, int kind, ArrayList<Item> out, ScanCache sc,
                          boolean[] changed, HashSet<String> hotPrefixes, long now, int maxUncached) {
        String base = dir.getAbsolutePath();
        if (maxUncached < 0) hotPrefixes.add(base + "/");
        String[] names = dir.list();
        if (names == null) return;
        if (maxUncached > 0 && names.length > maxUncached) {
            Arrays.sort(names, Collections.reverseOrder());
        }
        int uncached = 0;
        for (String n : names) {
            if (!okFile(kind, n)) continue;
            String path = base + "/" + n;
            long[] c = sc.files.get(path);
            boolean freshStat = (c == null || c[1] <= 0 || (now - c[0] < 60000L));
            if (freshStat) {
                if (c == null && maxUncached > 0 && uncached >= maxUncached) continue;
                long[] st = statFile(path);
                long lm = st[0], ln = st[1];
                if (ln <= 0) continue;
                if (c == null) uncached++;
                long oldHash = (c != null && c.length >= 3 && c[1] == ln) ? c[2] : 0L;
                if (c == null || c[0] != lm || c[1] != ln) {
                    c = new long[]{lm, ln, oldHash};
                    sc.putFile(path, c);
                    changed[0] = true;
                }
            }
            Item it = new Item();
            it.path = path;
            it.time = c[0];
            it.len = c[1];
            it.kind = kind;
            it.voice = kind == KIND_VOICE;
            it.sent = path.contains("/Sent/");
            out.add(it);
        }
    }

    // ---------- audio ----------

    void triggerAudio(boolean force) {
        if (!hasAccess()) return;
        if (force) audioGen++;
        if (audioBusy) {
            audioPending = true;
            if (force) audioPendingForce = true;
            return;
        }
        launchAudio(force);
    }

    void launchAudio(final boolean force) {
        final boolean namesOn = sp.getBoolean("names_on", true);
        final boolean dedupOn = sp.getBoolean("dedup_on", true);
        final boolean showSent = sp.getBoolean("show_sent", true);
        final boolean gridOn = sp.getBoolean("grid_on", true);
        final String q = searchQuery;
        final int gen = ++audioGen;
        audioBusy = true;
        if (force || !audioLoaded) {
            audioFastBusy = true;
            updateRefreshSpinner();
        }
        if (filter == TAB_AUDIO && rows.isEmpty()) rebuild();
        try {
            audioEx.execute(() -> runAudio(gen, force, namesOn, dedupOn, showSent, gridOn, q));
        } catch (Exception ignored) {
            audioBusy = false;
            audioFastBusy = false;
            checkManualSpinDone();
        }
    }

    void finishAudioUI(ArrayList<Item> raw1, ArrayList<Object> r1, String q,
                       boolean stage1Done, boolean allDone) {
        rawItems.set(KIND_AUDIO, raw1);
        setList(KIND_AUDIO, r1);
        audioLoaded = true;
        rowsText = buildTextRows();
        if (stage1Done) {
            audioFastBusy = false;
            checkManualSpinDone();
        }
        if (allDone) {
            audioBusy = false;
            audioFastBusy = false;
            checkManualSpinDone();
        }
        if (!q.equals(searchQuery)) applySearch();
        else rebuild();
        if (allDone && audioPending) {
            boolean pf = audioPendingForce;
            audioPending = false;
            audioPendingForce = false;
            launchAudio(pf);
        }
    }

    ArrayList<Item> scanAudioStore() {
        ArrayList<Item> out = new ArrayList<>();
        Uri uri = MediaStore.Files.getContentUri("external");
        String[] proj = {
                MediaStore.MediaColumns.DATA,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.SIZE,
                MediaStore.Audio.AudioColumns.DURATION
        };
        String sel = MediaStore.Files.FileColumns.MEDIA_TYPE + "="
                + MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO
                + " AND ("
                + MediaStore.MediaColumns.DATA + " LIKE '%/WhatsApp Audio/%' OR "
                + MediaStore.MediaColumns.DATA + " LIKE '%/WhatsApp Business Audio/%')";
        Cursor c = null;
        try {
            c = getContentResolver().query(uri, proj, sel, null,
                    MediaStore.MediaColumns.DATE_MODIFIED + " DESC");
            if (c == null) return out;
            int iData = c.getColumnIndex(MediaStore.MediaColumns.DATA);
            int iMod = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED);
            int iSize = c.getColumnIndex(MediaStore.MediaColumns.SIZE);
            int iDur = c.getColumnIndex(MediaStore.Audio.AudioColumns.DURATION);
            if (iData < 0 || iMod < 0 || iSize < 0) return out;
            out.ensureCapacity(Math.min(c.getCount(), 30000));
            while (c.moveToNext()) {
                String path = c.getString(iData);
                if (path == null || !isAudioFile(path)) continue;
                long len = c.getLong(iSize);
                if (len <= 0) continue;
                long mod = c.getLong(iMod);
                Item it = new Item();
                it.path = path;
                it.time = mod > 100000000000L ? mod : mod * 1000L;
                it.len = len;
                it.dur = iDur >= 0 ? c.getLong(iDur) : 0L;
                it.kind = KIND_AUDIO;
                it.voice = false;
                it.sent = path.contains("/Sent/");
                out.add(it);
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    ArrayList<Item> scanRootDelta(int kind, HashSet<String> knownPaths, int maxNew) {
        ArrayList<Item> out = new ArrayList<>();
        HashSet<String> seenDirs = new HashSet<>();
        File base = Environment.getExternalStorageDirectory();
        int added = 0;
        for (String d : ROOTS) {
            if (kindOf(d) != kind) continue;
            File f = new File(base, d);
            if (!f.isDirectory() || !seenDirs.add(canon(f))) continue;
            String[] names = f.list();
            if (names == null) continue;
            if (names.length > maxNew) Arrays.sort(names, Collections.reverseOrder());
            String dp = f.getAbsolutePath();
            for (String n : names) {
                if (!okFile(kind, n)) continue;
                String path = dp + "/" + n;
                if (knownPaths.contains(path)) continue;
                long[] st = statFile(path);
                if (st[1] <= 0) continue;
                knownPaths.add(path);
                Item it = new Item();
                it.path = path;
                it.time = st[0];
                it.len = st[1];
                it.kind = kind;
                it.voice = false;
                it.sent = false;
                out.add(it);
                if (++added >= maxNew) return out;
            }
        }
        return out;
    }

    ArrayList<Item> scanNoMediaSubs(int kind, ScanCache sc, boolean[] changed,
                                    HashSet<String> seenPaths, boolean showSent, int gen, int genKind) {
        ArrayList<Item> extra = new ArrayList<>();
        HashSet<String> seenDirs = new HashSet<>();
        File base = Environment.getExternalStorageDirectory();
        String[] subNames = showSent ? new String[]{"Sent", "Private"} : new String[]{"Private"};
        int[] cnt = {0};
        for (String d : ROOTS) {
            if (isCancelled(gen, genKind)) return extra;
            if (kindOf(d) != kind) continue;
            File rootDir = new File(base, d);
            if (!rootDir.isDirectory() || !seenDirs.add(canon(rootDir))) continue;
            for (String sn : subNames) {
                if (isCancelled(gen, genKind)) return extra;
                File sub = new File(rootDir, sn);
                if (sub.isDirectory() && seenDirs.add(canon(sub))) {
                    ArrayList<Item> tmp = new ArrayList<>();
                    walk(sub, kind, tmp, sc, changed, 1, cnt, null, seenDirs, gen, genKind);
                    for (Item it : tmp) {
                        if (seenPaths.add(it.path)) extra.add(it);
                    }
                }
            }
        }
        return extra;
    }

    ArrayList<Item> cachedItemsOf(ScanCache sc, int kind, HashSet<String> skipPaths, boolean showSent) {
        ArrayList<Item> out = new ArrayList<>();
        if (sc == null || sc.files.isEmpty()) return out;
        for (Map.Entry<String, long[]> e : sc.files.entrySet()) {
            String path = e.getKey();
            long[] c = e.getValue();
            if (c == null || c[1] <= 0) continue;
            if (skipPaths != null && skipPaths.contains(path)) continue;
            boolean sent = path.contains("/Sent/");
            if (!showSent && sent) continue;
            Item it = new Item();
            it.path = path;
            it.time = c[0];
            it.len = c[1];
            it.kind = kind;
            it.voice = false;
            it.sent = sent;
            out.add(it);
        }
        return out;
    }

    void runAudio(final int gen, final boolean force, final boolean namesOn, final boolean dedupOn,
                  final boolean showSent, final boolean gridOn, final String q) {
        try {
            if (audioHashCacheMem == null) audioHashCacheMem = loadCache("ah");
            if (audioSubCacheMem == null) audioSubCacheMem = loadCache("aud_sub");
            boolean[] ahChanged = {false};

            ArrayList<Item> ms = scanAudioStore();
            if (!ms.isEmpty()) {
                HashSet<String> seen = new HashSet<>(ms.size() * 2 + 64);
                for (Item it : ms) seen.add(it.path);
                ArrayList<Item> delta = scanRootDelta(KIND_AUDIO, seen, 80);
                if (!delta.isEmpty()) ms.addAll(delta);

                ArrayList<Item> fastList = new ArrayList<>(ms.size() + audioSubCacheMem.files.size());
                fastList.addAll(ms);
                fastList.addAll(cachedItemsOf(audioSubCacheMem, KIND_AUDIO, seen, showSent));
                Collections.sort(fastList, (x, y) -> Long.compare(y.time, x.time));
                ArrayList<Item> fastProc = dedupOn ? dedup(fastList, audioHashCacheMem, ahChanged, 100) : fastList;
                if (namesOn) match(fastProc);
                final ArrayList<Item> fastRaw = fastProc;
                final ArrayList<Object> fastRows = buildRows(fastProc, KIND_AUDIO, showSent, gridOn, q);
                boolean needSubs = force || !audioSubDone;
                h.post(() -> finishAudioUI(fastRaw, fastRows, q, true, !needSubs));

                if (!needSubs) {
                    if (ahChanged[0]) saveCache("ah", audioHashCacheMem);
                    return;
                }
                if (gen != audioGen) {
                    h.post(() -> finishAudioUI(fastRaw, fastRows, q, true, true));
                    return;
                }

                boolean[] subChanged = {false};
                HashSet<String> seenForSubs = new HashSet<>(ms.size() * 2);
                for (Item it : ms) seenForSubs.add(it.path);
                ArrayList<Item> extra = scanNoMediaSubs(KIND_AUDIO, audioSubCacheMem, subChanged,
                        seenForSubs, showSent, gen, 1);
                if (gen != audioGen) {
                    h.post(() -> {
                        audioBusy = false;
                        audioFastBusy = false;
                        checkManualSpinDone();
                        if (audioPending) {
                            boolean pf = audioPendingForce;
                            audioPending = false;
                            audioPendingForce = false;
                            launchAudio(pf);
                        }
                    });
                    return;
                }
                ArrayList<Item> merged = new ArrayList<>(ms.size() + extra.size());
                merged.addAll(ms);
                merged.addAll(extra);
                Collections.sort(merged, (x, y) -> Long.compare(y.time, x.time));
                ArrayList<Item> processed = dedupOn ? dedup(merged, audioHashCacheMem, ahChanged, -1) : merged;
                if (namesOn) match(processed);
                final ArrayList<Item> finalRaw = processed;
                final ArrayList<Object> r1 = buildRows(processed, KIND_AUDIO, showSent, gridOn, q);
                audioSubDone = true;
                h.post(() -> finishAudioUI(finalRaw, r1, q, true, true));
                if (subChanged[0]) saveCache("aud_sub", audioSubCacheMem);
                if (ahChanged[0]) saveCache("ah", audioHashCacheMem);
                return;
            }

            if (audioDiskCacheMem == null) audioDiskCacheMem = loadCache("ad");
            boolean[] changed = {false};
            HashSet<String> dummyPref = new HashSet<>();
            ArrayList<Item> quick = new ArrayList<>();
            HashSet<String> seenR = new HashSet<>();
            File base = Environment.getExternalStorageDirectory();
            long now = System.currentTimeMillis();
            for (String d : ROOTS) {
                if (kindOf(d) != KIND_AUDIO) continue;
                File f = new File(base, d);
                if (!f.isDirectory() || !seenR.add(canon(f))) continue;
                scanDirFilesOnly(f, KIND_AUDIO, quick, audioDiskCacheMem, changed, dummyPref, now, 200);
                if (showSent) {
                    File s = new File(f, "Sent");
                    if (s.isDirectory()) scanDirFilesOnly(s, KIND_AUDIO, quick, audioDiskCacheMem, changed, dummyPref, now, 100);
                }
                File p = new File(f, "Private");
                if (p.isDirectory()) scanDirFilesOnly(p, KIND_AUDIO, quick, audioDiskCacheMem, changed, dummyPref, now, 100);
            }
            Collections.sort(quick, (x, y) -> Long.compare(y.time, x.time));
            ArrayList<Item> qProc = dedupOn ? dedup(quick, audioDiskCacheMem, changed, 100) : quick;
            if (namesOn) match(qProc);
            final ArrayList<Item> qRaw = qProc;
            final ArrayList<Object> qRows = buildRows(qProc, KIND_AUDIO, showSent, gridOn, q);
            h.post(() -> finishAudioUI(qRaw, qRows, q, true, false));

            if (gen != audioGen) {
                h.post(() -> finishAudioUI(qRaw, qRows, q, true, true));
                return;
            }

            ArrayList<Item> allAud = scanKinds(1 << KIND_AUDIO, audioDiskCacheMem, changed, new int[1], null, gen, 1);
            if (gen != audioGen) {
                h.post(() -> {
                    audioBusy = false;
                    audioFastBusy = false;
                    checkManualSpinDone();
                    if (audioPending) {
                        boolean pf = audioPendingForce;
                        audioPending = false;
                        audioPendingForce = false;
                        launchAudio(pf);
                    }
                });
                return;
            }
            ArrayList<Item> processed = dedupOn ? dedup(allAud, audioDiskCacheMem, changed, -1) : allAud;
            if (namesOn) match(processed);
            final ArrayList<Item> finalRaw = processed;
            final ArrayList<Object> r1 = buildRows(processed, KIND_AUDIO, showSent, gridOn, q);
            audioSubDone = true;
            h.post(() -> finishAudioUI(finalRaw, r1, q, true, true));
            if (changed[0]) saveCache("ad", audioDiskCacheMem);
        } catch (Throwable t) {
            final String msg = String.valueOf(t);
            h.post(() -> {
                audioBusy = false;
                audioFastBusy = false;
                checkManualSpinDone();
                errText = "Ошибка загрузки: " + msg;
                rebuild();
            });
        }
    }

    static ArrayList<Item> filterKind(ArrayList<Item> all, int kind) {
        ArrayList<Item> out = new ArrayList<>();
        for (Item it : all) {
            if (it.kind == kind) out.add(it);
        }
        return out;
    }

    // ---------- photo/video ----------

    void triggerMedia(boolean force) {
        if (!hasAccess()) return;
        if (force) mediaGen++;
        if (mediaBusy) {
            mediaPending = true;
            if (force) mediaPendingForce = true;
            return;
        }
        launchMedia(force);
    }

    void launchMedia(final boolean force) {
        final boolean namesOn = sp.getBoolean("names_on", true);
        final boolean dedupOn = sp.getBoolean("dedup_on", true);
        final boolean showSent = sp.getBoolean("show_sent", true);
        final boolean gridOn = sp.getBoolean("grid_on", true);
        final String q = searchQuery;
        final int gen = ++mediaGen;
        mediaBusy = true;
        if (force || !mediaLoaded) {
            mediaFastBusy = true;
            updateRefreshSpinner();
        }
        if (filter == TAB_MEDIA && rows.isEmpty()) rebuild();
        try {
            mediaEx.execute(() -> runMedia(gen, force, namesOn, dedupOn, showSent, gridOn, q));
        } catch (Exception e) {
            mediaBusy = false;
            mediaFastBusy = false;
            checkManualSpinDone();
        }
    }

    void finishMediaUI(ArrayList<Item> raw2, ArrayList<Object> r2, String q,
                       boolean stage1Done, boolean allDone) {
        rawItems.set(KIND_MEDIA, raw2);
        setList(KIND_MEDIA, r2);
        mediaLoaded = true;
        rowsText = buildTextRows();
        if (stage1Done) {
            mediaFastBusy = false;
            checkManualSpinDone();
        }
        if (allDone) {
            mediaBusy = false;
            mediaFastBusy = false;
            checkManualSpinDone();
        }
        if (!q.equals(searchQuery)) applySearch();
        else rebuild();
        if (allDone && mediaPending) {
            boolean pf = mediaPendingForce;
            mediaPending = false;
            mediaPendingForce = false;
            launchMedia(pf);
        }
    }

    ArrayList<Item> scanMediaStore() {
        ArrayList<Item> out = new ArrayList<>();
        Uri uri = MediaStore.Files.getContentUri("external");
        String[] proj = {
                MediaStore.MediaColumns.DATA,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.SIZE,
                MediaStore.Video.VideoColumns.DURATION
        };
        String sel = "(" + MediaStore.Files.FileColumns.MEDIA_TYPE + "="
                + MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
                + " OR " + MediaStore.Files.FileColumns.MEDIA_TYPE + "="
                + MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                + ") AND ("
                + MediaStore.MediaColumns.DATA + " LIKE '%/WhatsApp Images/%' OR "
                + MediaStore.MediaColumns.DATA + " LIKE '%/WhatsApp Video/%' OR "
                + MediaStore.MediaColumns.DATA + " LIKE '%/WhatsApp Animated Gifs/%' OR "
                + MediaStore.MediaColumns.DATA + " LIKE '%/WhatsApp Business Images/%' OR "
                + MediaStore.MediaColumns.DATA + " LIKE '%/WhatsApp Business Video/%' OR "
                + MediaStore.MediaColumns.DATA + " LIKE '%/WhatsApp Business Animated Gifs/%')";
        Cursor c = null;
        try {
            c = getContentResolver().query(uri, proj, sel, null,
                    MediaStore.MediaColumns.DATE_MODIFIED + " DESC");
            if (c == null) return out;
            int iData = c.getColumnIndex(MediaStore.MediaColumns.DATA);
            int iMod = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED);
            int iSize = c.getColumnIndex(MediaStore.MediaColumns.SIZE);
            int iDur = c.getColumnIndex(MediaStore.Video.VideoColumns.DURATION);
            if (iData < 0 || iMod < 0 || iSize < 0) return out;
            out.ensureCapacity(Math.min(c.getCount(), 50000));
            while (c.moveToNext()) {
                String path = c.getString(iData);
                if (path == null || !isMediaFile(path)) continue;
                long len = c.getLong(iSize);
                if (len <= 0) continue;
                long mod = c.getLong(iMod);
                Item it = new Item();
                it.path = path;
                it.time = mod > 100000000000L ? mod : mod * 1000L;
                it.len = len;
                it.dur = iDur >= 0 ? c.getLong(iDur) : 0L;
                it.kind = KIND_MEDIA;
                it.sent = path.contains("/Sent/");
                out.add(it);
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    void runMedia(final int gen, final boolean force, final boolean namesOn, final boolean dedupOn,
                  final boolean showSent, final boolean gridOn, final String q) {
        try {
            if (mediaHashCacheMem == null) mediaHashCacheMem = loadCache("mh");
            if (mediaSubCacheMem == null) mediaSubCacheMem = loadCache("ms_sub");
            boolean[] mhChanged = {false};

            ArrayList<Item> ms = scanMediaStore();
            if (!ms.isEmpty()) {
                HashSet<String> seen = new HashSet<>(ms.size() * 2 + 64);
                for (Item it : ms) seen.add(it.path);
                ArrayList<Item> delta = scanRootDelta(KIND_MEDIA, seen, 80);
                if (!delta.isEmpty()) ms.addAll(delta);

                ArrayList<Item> fastList = new ArrayList<>(ms.size() + mediaSubCacheMem.files.size());
                fastList.addAll(ms);
                fastList.addAll(cachedItemsOf(mediaSubCacheMem, KIND_MEDIA, seen, showSent));
                Collections.sort(fastList, (x, y) -> Long.compare(y.time, x.time));
                ArrayList<Item> fast = dedupOn ? dedup(fastList, mediaHashCacheMem, mhChanged, 100) : fastList;
                if (namesOn) match(fast);
                final ArrayList<Item> fastRaw = fast;
                final ArrayList<Object> fastRows = buildRows(fast, KIND_MEDIA, showSent, gridOn, q);
                boolean needSubs = force || !mediaSubDone;
                h.post(() -> finishMediaUI(fastRaw, fastRows, q, true, !needSubs));

                if (!needSubs) {
                    if (mhChanged[0]) saveCache("mh", mediaHashCacheMem);
                    return;
                }
                if (gen != mediaGen) {
                    h.post(() -> finishMediaUI(fastRaw, fastRows, q, true, true));
                    return;
                }

                HashSet<String> seenPaths = new HashSet<>(ms.size() * 2);
                for (Item it : ms) seenPaths.add(it.path);
                boolean[] subChanged = {false};
                ArrayList<Item> extra = scanNoMediaSubs(KIND_MEDIA, mediaSubCacheMem, subChanged,
                        seenPaths, showSent, gen, 2);
                if (gen != mediaGen) {
                    h.post(() -> {
                        mediaBusy = false;
                        mediaFastBusy = false;
                        checkManualSpinDone();
                        if (mediaPending) {
                            boolean pf = mediaPendingForce;
                            mediaPending = false;
                            mediaPendingForce = false;
                            launchMedia(pf);
                        }
                    });
                    return;
                }
                ArrayList<Item> merged = new ArrayList<>(ms.size() + extra.size());
                merged.addAll(ms);
                merged.addAll(extra);
                Collections.sort(merged, (x, y) -> Long.compare(y.time, x.time));
                ArrayList<Item> processed = dedupOn ? dedup(merged, mediaHashCacheMem, mhChanged, -1) : merged;
                if (namesOn) match(processed);
                final ArrayList<Item> finalRaw = processed;
                final ArrayList<Object> r2 = buildRows(processed, KIND_MEDIA, showSent, gridOn, q);
                mediaSubDone = true;
                h.post(() -> finishMediaUI(finalRaw, r2, q, true, true));
                if (subChanged[0]) saveCache("ms_sub", mediaSubCacheMem);
                if (mhChanged[0]) saveCache("mh", mediaHashCacheMem);
                return;
            }

            if (mediaDiskCacheMem == null) mediaDiskCacheMem = loadCache("m");
            boolean[] changed = {false};
            int[] cnt = {0};
            Snap cb = partial -> {
                ArrayList<Item> snap = new ArrayList<>(partial);
                Collections.sort(snap, (x, y) -> Long.compare(y.time, x.time));
                if (dedupOn) snap = dedup(snap, mediaDiskCacheMem, changed, 100);
                final ArrayList<Item> pRaw = snap;
                final ArrayList<Object> pr = buildRows(snap, KIND_MEDIA, showSent, gridOn, q);
                h.post(() -> finishMediaUI(pRaw, pr, q, true, false));
            };
            ArrayList<Item> b = scanKinds(1 << KIND_MEDIA, mediaDiskCacheMem, changed, cnt, cb, gen, 2);
            if (gen != mediaGen) {
                h.post(() -> {
                    mediaBusy = false;
                    mediaFastBusy = false;
                    checkManualSpinDone();
                    if (mediaPending) {
                        boolean pf = mediaPendingForce;
                        mediaPending = false;
                        mediaPendingForce = false;
                        launchMedia(pf);
                    }
                });
                return;
            }
            ArrayList<Item> processed = dedupOn ? dedup(b, mediaDiskCacheMem, changed, -1) : b;
            if (namesOn) match(processed);
            final ArrayList<Item> finalRaw = processed;
            final ArrayList<Object> r2 = buildRows(processed, KIND_MEDIA, showSent, gridOn, q);
            mediaSubDone = true;
            h.post(() -> finishMediaUI(finalRaw, r2, q, true, true));
            if (changed[0]) saveCache("m", mediaDiskCacheMem);
        } catch (Throwable t) {
            final String msg = String.valueOf(t);
            h.post(() -> {
                mediaBusy = false;
                mediaFastBusy = false;
                checkManualSpinDone();
                errText = "Ошибка загрузки: " + msg;
                rebuild();
            });
        }
    }

    boolean isCancelled(int gen, int genKind) {
        if (genKind == 0) return gen != voiceGen;
        if (genKind == 1) return gen != audioGen;
        if (genKind == 2) return gen != mediaGen;
        return false;
    }

    void setList(int idx, ArrayList<Object> r) {
        ArrayList<ArrayList<Object>> nl = new ArrayList<>(lists);
        while (nl.size() < 4) nl.add(new ArrayList<Object>());
        nl.set(idx, r);
        lists = nl;
    }

    static final String[] ROOTS = {
            "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes",
            "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio",
            "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images",
            "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video",
            "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Animated Gifs",
            "Android/media/com.whatsapp/WhatsApp/Media/.Statuses",
            "WhatsApp/Media/WhatsApp Voice Notes",
            "WhatsApp/Media/WhatsApp Audio",
            "WhatsApp/Media/WhatsApp Images",
            "WhatsApp/Media/WhatsApp Video",
            "WhatsApp/Media/WhatsApp Animated Gifs",
            "WhatsApp/Media/.Statuses",
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Voice Notes",
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Audio",
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Images",
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Video",
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Animated Gifs",
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses",
            "WhatsApp Business/Media/WhatsApp Business Voice Notes",
            "WhatsApp Business/Media/WhatsApp Business Audio",
            "WhatsApp Business/Media/WhatsApp Business Images",
            "WhatsApp Business/Media/WhatsApp Business Video",
            "WhatsApp Business/Media/WhatsApp Business Animated Gifs",
            "WhatsApp Business/Media/.Statuses"
    };

    static String canon(File f) {
        try {
            return f.getCanonicalPath();
        } catch (Exception e) {
            return f.getAbsolutePath();
        }
    }

    ArrayList<Item> scanKinds(int mask, ScanCache sc, boolean[] changed,
                              int[] cnt, Snap cb, int gen, int genKind) {
        ArrayList<Item> out = new ArrayList<>();
        HashSet<String> seenDirs = new HashSet<>();
        File base = Environment.getExternalStorageDirectory();
        for (String d : ROOTS) {
            if (isCancelled(gen, genKind)) return out;
            int kind = kindOf(d);
            if ((mask & (1 << kind)) == 0) continue;
            File f = new File(base, d);
            if (!f.isDirectory()) continue;
            if (!seenDirs.add(canon(f))) continue;
            walk(f, kind, out, sc, changed, 0, cnt, cb, seenDirs, gen, genKind);
        }
        Collections.sort(out, (x, y) -> Long.compare(y.time, x.time));
        return out;
    }

    void walk(File dir, int kind, ArrayList<Item> out, ScanCache sc,
              boolean[] changed, int depth, int[] cnt, Snap cb, HashSet<String> seenDirs,
              int gen, int genKind) {
        if (depth > 4 || isCancelled(gen, genKind)) return;
        String base = dir.getAbsolutePath();
        long now = System.currentTimeMillis();
        long dirMtime = 0L;
        if (depth >= 1) {
            dirMtime = statDirMtime(base);
            Long cachedDm = sc.dirs.get(base);
            ArrayList<String> cachedList = sc.byDir.get(base);
            if (dirMtime > 0 && cachedDm != null && cachedDm == dirMtime
                    && (now - dirMtime > 120000L) && cachedList != null) {
                for (String path : cachedList) {
                    long[] c = sc.files.get(path);
                    if (c == null || c[1] <= 0) continue;
                    Item it = new Item();
                    it.path = path;
                    it.time = c[0];
                    it.len = c[1];
                    it.kind = kind;
                    it.voice = kind == KIND_VOICE;
                    it.sent = path.contains("/Sent/");
                    out.add(it);
                }
                return;
            }
        }

        String[] names = dir.list();
        if (names == null) return;
        if (depth == 0 && kind == KIND_VOICE) {
            Arrays.sort(names, Collections.reverseOrder());
        }
        boolean hasSubDir = false;
        ArrayList<String> freshDirPaths = depth >= 1 ? new ArrayList<>(names.length) : null;
        for (String n : names) {
            if (isCancelled(gen, genKind)) return;
            if (okFile(kind, n)) {
                String path = base + "/" + n;
                long[] c = sc.files.get(path);
                if (c == null || c[1] <= 0) {
                    long[] st = statFile(path);
                    if (st[1] <= 0) continue;
                    c = new long[]{st[0], st[1], 0L};
                    sc.putFile(path, c);
                    changed[0] = true;
                    cnt[0]++;
                    if (cb != null && cnt[0] % 3000 == 0) cb.on(out);
                }
                if (freshDirPaths != null) freshDirPaths.add(path);
                Item it = new Item();
                it.path = path;
                it.time = c[0];
                it.len = c[1];
                it.kind = kind;
                it.voice = kind == KIND_VOICE;
                it.sent = path.contains("/Sent/");
                out.add(it);
            } else if (n.indexOf('.') < 0) {
                File sub = new File(dir, n);
                if (sub.isDirectory()) {
                    hasSubDir = true;
                    walk(sub, kind, out, sc, changed, depth + 1, cnt, cb, seenDirs, gen, genKind);
                }
            }
        }
        if (depth >= 1 && !hasSubDir && dirMtime > 0 && freshDirPaths != null) {
            Long prevDm = sc.dirs.get(base);
            if (prevDm == null || prevDm != dirMtime) {
                sc.dirs.put(base, dirMtime);
                changed[0] = true;
            }
            sc.byDir.put(base, freshDirPaths);
        }
    }

    static long quickHash(String path, long len) {
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(path, "r");
            byte[] buf = new byte[4096];
            long hash = 1469598103934665603L ^ len;
            int n = raf.read(buf);
            for (int i = 0; i < n; i++) {
                hash ^= (buf[i] & 0xFFL);
                hash *= 1099511628211L;
            }
            if (len > 4096) {
                raf.seek(len - 4096);
                n = raf.read(buf);
                for (int i = 0; i < n; i++) {
                    hash ^= (buf[i] & 0xFFL);
                    hash *= 1099511628211L;
                }
            }
            return hash == 0L ? 1L : hash;
        } catch (Exception e) {
            return 0L;
        } finally {
            if (raf != null) {
                try {
                    raf.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    static long getOrComputeHash(String path, long len, long time,
                                 ScanCache sc, boolean[] changed, int[] uncachedBudget) {
        long[] ce = sc != null ? sc.files.get(path) : null;
        if (ce != null && ce.length >= 3 && ce[1] == len && ce[2] != 0L) {
            return ce[2];
        }
        if (uncachedBudget != null) {
            if (uncachedBudget[0] == 0) return 0L;
            if (uncachedBudget[0] > 0) uncachedBudget[0]--;
        }
        long qh = quickHash(path, len);
        if (qh != 0L && sc != null) {
            if (ce != null && ce.length >= 3 && ce[1] == len) {
                ce[2] = qh;
            } else {
                sc.putFile(path, new long[]{time, len, qh});
            }
            if (changed != null) changed[0] = true;
        }
        return qh;
    }

    ArrayList<Item> dedup(ArrayList<Item> items, ScanCache sc, boolean[] changed, int maxUncached) {
        if (items.size() < 2) return items;
        HashMap<String, Integer> sizeCount = new HashMap<>(items.size());
        for (Item it : items) {
            if (it.len <= 0) continue;
            String sk = it.kind + "|" + it.len;
            Integer c = sizeCount.get(sk);
            sizeCount.put(sk, c == null ? 1 : c + 1);
        }
        ArrayList<Item> out = new ArrayList<>(items.size());
        HashMap<String, Integer> kept = new HashMap<>();
        int[] budget = maxUncached >= 0 ? new int[]{maxUncached} : null;
        boolean replaced = false;
        for (Item it : items) {
            if (it.len <= 0) {
                out.add(it);
                continue;
            }
            String sk = it.kind + "|" + it.len;
            Integer c = sizeCount.get(sk);
            if (c == null || c <= 1) {
                out.add(it);
                continue;
            }
            long qh = getOrComputeHash(it.path, it.len, it.time, sc, changed, budget);
            if (qh == 0L) {
                out.add(it);
                continue;
            }
            String ck = sk + "|" + qh;
            Integer prevIdx = kept.get(ck);
            if (prevIdx == null) {
                kept.put(ck, out.size());
                out.add(it);
            } else {
                Item prev = out.get(prevIdx);
                if (prev.sent && !it.sent) {
                    if (it.dur <= 0 && prev.dur > 0) it.dur = prev.dur;
                    out.set(prevIdx, it);
                    replaced = true;
                }
            }
        }
        if (replaced) {
            Collections.sort(out, (x, y) -> Long.compare(y.time, x.time));
        }
        return out;
    }

    File cacheFile(String tag) {
        return new File(getCacheDir(), "scan_v7_" + tag + ".tsv");
    }

    ScanCache loadCache(String tag) {
        ScanCache sc = new ScanCache();
        File f = cacheFile(tag);
        if (!f.exists()) return sc;
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8), 32768)) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("D\t")) {
                    int t2 = line.indexOf('\t', 2);
                    if (t2 <= 2) continue;
                    long dm = Long.parseLong(line.substring(2, t2));
                    String dp = line.substring(t2 + 1);
                    if (dm > 0) sc.dirs.put(dp, dm);
                } else if (line.startsWith("F\t")) {
                    int t1 = line.indexOf('\t', 2);
                    if (t1 <= 2) continue;
                    int t2 = line.indexOf('\t', t1 + 1);
                    if (t2 <= t1 + 1) continue;
                    int t3 = line.indexOf('\t', t2 + 1);
                    if (t3 <= t2 + 1) continue;
                    long time = Long.parseLong(line.substring(2, t1));
                    long len = Long.parseLong(line.substring(t1 + 1, t2));
                    long hash = Long.parseLong(line.substring(t2 + 1, t3));
                    String path = line.substring(t3 + 1);
                    if (len > 0) sc.files.put(path, new long[]{time, len, hash});
                }
            }
            sc.rebuildByDir();
        } catch (Exception e) {
            sc.files.clear();
            sc.dirs.clear();
            sc.byDir.clear();
        }
        return sc;
    }

    void saveCache(String tag, ScanCache sc) {
        if (sc == null) return;
        File tmp = new File(getCacheDir(), "scan_v7_" + tag + ".tmp");
        try (BufferedWriter bw = new BufferedWriter(
                new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8), 32768)) {
            for (Map.Entry<String, Long> e : sc.dirs.entrySet()) {
                String dp = e.getKey();
                Long dm = e.getValue();
                if (dm == null || dm <= 0 || dp.indexOf('\t') >= 0 || dp.indexOf('\n') >= 0) continue;
                bw.write("D\t");
                bw.write(Long.toString(dm));
                bw.write('\t');
                bw.write(dp);
                bw.newLine();
            }
            for (Map.Entry<String, long[]> e : sc.files.entrySet()) {
                String path = e.getKey();
                long[] c = e.getValue();
                if (c == null || c[1] <= 0 || path.indexOf('\t') >= 0 || path.indexOf('\n') >= 0) continue;
                long hash = c.length >= 3 ? c[2] : 0L;
                bw.write("F\t");
                bw.write(Long.toString(c[0]));
                bw.write('\t');
                bw.write(Long.toString(c[1]));
                bw.write('\t');
                bw.write(Long.toString(hash));
                bw.write('\t');
                bw.write(path);
                bw.newLine();
            }
        } catch (Exception ignored) {
            return;
        }
        tmp.renameTo(cacheFile(tag));
    }

    static int kindOf(String d) {
        if (d.contains("Statuses")) return KIND_STATUS;
        if (d.contains("Voice")) return KIND_VOICE;
        if (d.contains("Audio")) return KIND_AUDIO;
        return KIND_MEDIA;
    }

    static boolean isVideo(String p) {
        String l = p.toLowerCase(Locale.ROOT);
        return l.endsWith(".mp4") || l.endsWith(".3gp") || l.endsWith(".mkv") || l.endsWith(".mov")
                || l.endsWith(".webm") || l.endsWith(".avi");
    }

    static boolean isMediaFile(String n) {
        String l = n.toLowerCase(Locale.ROOT);
        return l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".png") || l.endsWith(".webp")
                || l.endsWith(".gif") || isVideo(l);
    }

    static boolean okFile(int kind, String n) {
        return kind < KIND_MEDIA ? isAudioFile(n) : isMediaFile(n);
    }

    static boolean isAudioFile(String n) {
        String l = n.toLowerCase(Locale.ROOT);
        return l.endsWith(".opus") || l.endsWith(".ogg") || l.endsWith(".oga") || l.endsWith(".m4a")
                || l.endsWith(".mp3") || l.endsWith(".aac") || l.endsWith(".wav")
                || l.endsWith(".amr") || l.endsWith(".3gp");
    }

    void match(ArrayList<Item> items) {
        ArrayList<Store.Rec> recs = Store.load(this);
        if (recs.isEmpty() || items.isEmpty()) return;
        long minT = Long.MAX_VALUE, maxT = Long.MIN_VALUE;
        for (Store.Rec r : recs) {
            if (r.t < minT) minT = r.t;
            if (r.t > maxT) maxT = r.t;
        }
        long lo = minT - 180000L;
        long hi = maxT + 180000L;
        boolean[] used = new boolean[recs.size()];
        for (int i = items.size() - 1; i >= 0; i--) {
            Item it = items.get(i);
            if (it.time < lo) continue;
            if (it.time > hi) break;
            if (it.sent || it.kind == KIND_STATUS) continue;
            int wantK = it.kind == KIND_MEDIA ? 1 : 0;
            int best = -1;
            long bd = 180000;
            for (int j = 0; j < recs.size(); j++) {
                if (used[j] || recs.get(j).k != wantK) continue;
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

    boolean matchesQuery(Item it, String q) {
        if (q == null || q.isEmpty()) return true;
        if (it.label != null && it.label.toLowerCase(Locale.ROOT).contains(q)) return true;
        if (titleOf(it).toLowerCase(Locale.ROOT).contains(q)) return true;
        if (it.sent && "исходящее".contains(q)) return true;
        if (it.kind >= KIND_MEDIA && isVideo(it.path) && "видео".contains(q)) return true;
        int sl = it.path.lastIndexOf('/');
        String fn = sl >= 0 ? it.path.substring(sl + 1) : it.path;
        return fn.toLowerCase(Locale.ROOT).contains(q);
    }

    ArrayList<Object> buildRows(ArrayList<Item> items, int f, boolean showSent, boolean gridOn, String q) {
        ArrayList<Object> out = new ArrayList<>();
        Calendar c = Calendar.getInstance();
        Calendar now = Calendar.getInstance();
        int nowY = now.get(Calendar.YEAR), nowD = now.get(Calendar.DAY_OF_YEAR);
        now.add(Calendar.DAY_OF_YEAR, -1);
        int yestY = now.get(Calendar.YEAR), yestD = now.get(Calendar.DAY_OF_YEAR);

        int lastKey = -1;
        int ageH = sp.getInt("age_h", 0);
        long minT = ageH > 0 ? System.currentTimeMillis() - ageH * 3600000L : 0;
        boolean useGrid = gridOn && f >= KIND_MEDIA;
        GridRow curGrid = null;

        for (Item it : items) {
            if (it.time < minT) continue;
            if (it.kind != f) continue;
            if (!showSent && it.sent) continue;
            if (q != null && !q.isEmpty() && !matchesQuery(it, q)) continue;

            c.setTimeInMillis(it.time);
            int y = c.get(Calendar.YEAR), d = c.get(Calendar.DAY_OF_YEAR);
            int key = y * 400 + d;
            if (key != lastKey) {
                if (curGrid != null && curGrid.count > 0) {
                    out.add(curGrid);
                    curGrid = null;
                }
                out.add(dayLabelFast(it.time, y, d, nowY, nowD, yestY, yestD));
                lastKey = key;
            }
            if (useGrid) {
                if (curGrid == null) curGrid = new GridRow();
                curGrid.items[curGrid.count++] = it;
                if (curGrid.count == 3) {
                    out.add(curGrid);
                    curGrid = null;
                }
            } else {
                out.add(it);
            }
        }
        if (curGrid != null && curGrid.count > 0) out.add(curGrid);
        return out;
    }

    ArrayList<Object> listFor(int kind) {
        return kind >= 0 && kind < lists.size() ? lists.get(kind) : new ArrayList<Object>();
    }

    static boolean textMentionsAudio(String s) {
        if (s == null) return false;
        String l = s.toLowerCase(Locale.ROOT);
        return s.contains("\uD83C\uDFA4") || s.contains("\uD83C\uDFA7") || s.contains("\uD83C\uDFB5")
                || l.contains("голосов") || l.contains("voice message")
                || l.contains("аудио") || l.contains("audio")
                || l.endsWith(".opus") || l.endsWith(".m4a") || l.endsWith(".mp3") || l.endsWith(".ogg");
    }

    static boolean textMentionsVideo(String s) {
        if (s == null) return false;
        String l = s.toLowerCase(Locale.ROOT);
        return s.contains("\uD83C\uDFA5") || s.contains("\uD83D\uDCF9")
                || l.contains("видео") || l.contains("video") || l.contains("gif")
                || l.endsWith(".mp4") || l.endsWith(".3gp") || l.endsWith(".mkv") || l.endsWith(".mov");
    }

    static boolean textMentionsPhoto(String s) {
        if (s == null) return false;
        String l = s.toLowerCase(Locale.ROOT);
        return s.contains("\uD83D\uDCF7") || s.contains("\uD83D\uDDBC")
                || l.contains("фото") || l.contains("photo")
                || l.contains("изображен") || l.contains("image")
                || l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".png");
    }

    static boolean textMentionsSticker(String s) {
        if (s == null) return false;
        String l = s.toLowerCase(Locale.ROOT);
        return s.contains("\uD83D\uDC9F") || l.contains("стикер") || l.contains("sticker") || l.endsWith(".webp");
    }

    static long parseDurationHintMs(String s) {
        if (s == null) return -1L;
        int open = s.lastIndexOf('(');
        int close = s.lastIndexOf(')');
        if (open < 0 || close <= open + 2) return -1L;
        String inside = s.substring(open + 1, close).trim();
        if (inside.indexOf(':') < 0) return -1L;
        String[] parts = inside.split(":");
        if (parts.length < 2 || parts.length > 3) return -1L;
        try {
            long sec = 0L;
            for (String p : parts) {
                int v = Integer.parseInt(p.trim());
                if (v < 0) return -1L;
                sec = sec * 60L + v;
            }
            return sec > 0 ? sec * 1000L : -1L;
        } catch (Exception e) {
            return -1L;
        }
    }

    Item findLinkedItem(ArrayList<Item> pool, long t, String senderLabel,
                        HashSet<String> usedPaths, long beforeMs, long afterMs, long hintDurMs) {
        if (pool == null || pool.isEmpty()) return null;
        String sLow = senderLabel == null ? "" : senderLabel.toLowerCase(Locale.ROOT);
        int dot = sLow.indexOf(" · ");
        String shortSender = dot > 0 ? sLow.substring(0, dot).trim() : sLow;

        Item best = null;
        long bestScore = Long.MAX_VALUE;
        for (int i = 0; i < pool.size(); i++) {
            Item it = pool.get(i);
            if (it == null || it.path == null || it.sent) continue;
            if (usedPaths != null && usedPaths.contains(it.path)) continue;
            long delta = it.time - t;
            if (delta < -beforeMs || delta > afterMs) continue;

            if (hintDurMs > 0 && it.dur > 0) {
                if (Math.abs(it.dur - hintDurMs) > 3000L) continue;
            }

            long score = Math.abs(delta);
            if (it.label != null && !shortSender.isEmpty()) {
                String lbl = it.label.toLowerCase(Locale.ROOT);
                if (lbl.equals(sLow) || lbl.contains(shortSender) || sLow.contains(lbl)) {
                    score = score / 4;
                }
            }
            if (hintDurMs > 0 && it.dur > 0 && Math.abs(it.dur - hintDurMs) <= 2000L) {
                score = score / 5;
            }
            if (score < bestScore) {
                bestScore = score;
                best = it;
            }
        }
        if (best != null && usedPaths != null) usedPaths.add(best.path);
        return best;
    }

    void openSingleMediaViewer(Item target) {
        if (target == null || target.path == null) return;
        ArrayList<Item> mediaPool = rawItems.size() > KIND_MEDIA ? rawItems.get(KIND_MEDIA) : null;
        ArrayList<String> ps = new ArrayList<>();
        int idx = -1;
        if (mediaPool != null && !mediaPool.isEmpty()) {
            for (Item x : mediaPool) {
                if (x.path.equals(target.path)) idx = ps.size();
                ps.add(x.path);
            }
        }
        if (idx < 0) {
            ps.clear();
            ps.add(target.path);
            idx = 0;
        }
        int st = Math.max(0, idx - 100);
        int en = Math.min(ps.size(), st + 300);
        ArrayList<String> sub = new ArrayList<>(ps.subList(st, en));
        Intent i = new Intent(this, ViewerActivity.class);
        i.putStringArrayListExtra("paths", sub);
        i.putExtra("index", idx - st);
        fromViewer = true;
        startActivity(i);
    }

    ArrayList<Object> buildTextRows() {
        int ageH = sp.getInt("age_h", 0);
        long minT = ageH > 0 ? System.currentTimeMillis() - ageH * 3600000L : 0;
        ArrayList<Store.Msg> ms = Store.loadTexts(this, minT, searchQuery);
        ArrayList<Item> voicePool = rawItems.size() > KIND_VOICE ? new ArrayList<>(rawItems.get(KIND_VOICE)) : new ArrayList<>();
        ArrayList<Item> audioPool = rawItems.size() > KIND_AUDIO ? new ArrayList<>(rawItems.get(KIND_AUDIO)) : new ArrayList<>();
        ArrayList<Item> combinedAudio = new ArrayList<>(voicePool.size() + audioPool.size());
        combinedAudio.addAll(voicePool);
        combinedAudio.addAll(audioPool);

        ArrayList<Item> photoPool = new ArrayList<>();
        ArrayList<Item> videoPool = new ArrayList<>();
        if (rawItems.size() > KIND_MEDIA) {
            for (Item it : rawItems.get(KIND_MEDIA)) {
                if (it == null || it.path == null) continue;
                if (isVideo(it.path)) videoPool.add(it);
                else photoPool.add(it);
            }
        }
        ArrayList<Item> stickerPool = new ArrayList<>(stickerItems);

        HashSet<String> usedAudio = new HashSet<>();
        HashSet<String> usedPhoto = new HashSet<>();
        HashSet<String> usedVideo = new HashSet<>();
        HashSet<String> usedSticker = new HashSet<>();

        ArrayList<Object> out = new ArrayList<>();
        Calendar c = Calendar.getInstance();
        Calendar now = Calendar.getInstance();
        int nowY = now.get(Calendar.YEAR), nowD = now.get(Calendar.DAY_OF_YEAR);
        now.add(Calendar.DAY_OF_YEAR, -1);
        int yestY = now.get(Calendar.YEAR), yestD = now.get(Calendar.DAY_OF_YEAR);
        int lastKey = -1;
        for (Store.Msg m : ms) {
            c.setTimeInMillis(m.t);
            int y = c.get(Calendar.YEAR), d = c.get(Calendar.DAY_OF_YEAR);
            int key = y * 400 + d;
            if (key != lastKey) {
                out.add(dayLabelFast(m.t, y, d, nowY, nowD, yestY, yestD));
                lastKey = key;
            }
            TextEntry te = new TextEntry(m);
            te.mentionsAudio = textMentionsAudio(m.text);
            boolean mentionsVideo = textMentionsVideo(m.text);
            boolean mentionsPhoto = !mentionsVideo && textMentionsPhoto(m.text);
            te.mentionsMedia = mentionsVideo || mentionsPhoto;
            te.mentionsSticker = textMentionsSticker(m.text);

            long hintDur = parseDurationHintMs(m.text);
            if (te.mentionsAudio) {
                te.linkedAudio = findLinkedItem(combinedAudio, m.t, m.label, usedAudio, 20000L, 120000L, hintDur);
            }
            if (mentionsVideo) {
                te.linkedMedia = findLinkedItem(videoPool, m.t, m.label, usedVideo, 15000L, 90000L, hintDur);
            } else if (mentionsPhoto) {
                te.linkedMedia = findLinkedItem(photoPool, m.t, m.label, usedPhoto, 15000L, 45000L, -1L);
            }
            if (te.mentionsSticker) {
                te.linkedSticker = findLinkedItem(stickerPool, m.t, m.label, usedSticker, 20000L, 120000L, -1L);
            }
            out.add(te);
        }
        return out;
    }

    void openViewer(Item it) {
        ArrayList<String> ps = new ArrayList<>();
        int idx = 0;
        for (Object o : rows) {
            if (o instanceof Item && ((Item) o).kind >= KIND_MEDIA) {
                Item x = (Item) o;
                if (x.path.equals(it.path)) idx = ps.size();
                ps.add(x.path);
            } else if (o instanceof GridRow) {
                GridRow gr = (GridRow) o;
                for (int j = 0; j < gr.count; j++) {
                    Item x = gr.items[j];
                    if (x.path.equals(it.path)) idx = ps.size();
                    ps.add(x.path);
                }
            }
        }
        int st = Math.max(0, idx - 100);
        int en = Math.min(ps.size(), st + 300);
        ArrayList<String> sub = new ArrayList<>(ps.subList(st, en));
        Intent i = new Intent(this, ViewerActivity.class);
        i.putStringArrayListExtra("paths", sub);
        i.putExtra("index", idx - st);
        fromViewer = true;
        startActivity(i);
    }

    static void stopAnim(ImageView iv) {
        Drawable d = iv.getDrawable();
        if (Build.VERSION.SDK_INT >= 28 && d instanceof AnimatedImageDrawable) {
            ((AnimatedImageDrawable) d).stop();
        }
    }

    Bitmap makeThumb(String path) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                File f = new File(path);
                Size sz = new Size(240, 240);
                try {
                    Bitmap b = isVideo(path)
                            ? ThumbnailUtils.createVideoThumbnail(f, sz, null)
                            : ThumbnailUtils.createImageThumbnail(f, sz, null);
                    if (b != null) return b;
                } catch (Throwable ignored) {
                }
            }
            if (isVideo(path)) {
                return ThumbnailUtils.createVideoThumbnail(path, MediaStore.Images.Thumbnails.MINI_KIND);
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            int ss = 1;
            while (o.outWidth / (ss * 2) >= 240 && o.outHeight / (ss * 2) >= 240) ss *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = ss;
            return BitmapFactory.decodeFile(path, o);
        } catch (Throwable t) {
            return null;
        }
    }

    void bindThumb(final ImageView iv, final Item it) {
        stopAnim(iv);
        iv.setTag(it.path);
        Bitmap b = thumbs.get(it.path);
        if (b != null) {
            iv.setImageBitmap(b);
            return;
        }
        iv.setImageDrawable(new ColorDrawable(CARD));
        try {
            thumbEx.execute(() -> {
                if (!it.path.equals(iv.getTag())) return;
                final Bitmap bm = makeThumb(it.path);
                if (bm == null) return;
                thumbs.put(it.path, bm);
                h.post(() -> {
                    if (it.path.equals(iv.getTag())) iv.setImageBitmap(bm);
                });
            });
        } catch (Exception ignored) {
        }
    }

    void bindSticker(final ImageView iv, final Item it) {
        stopAnim(iv);
        iv.setTag(it.path);
        if (Build.VERSION.SDK_INT < 28) {
            bindThumb(iv, it);
            return;
        }
        Bitmap cached = thumbs.get(it.path);
        if (cached != null) {
            iv.setImageBitmap(cached);
            return;
        }
        iv.setImageDrawable(null);
        try {
            thumbEx.execute(() -> {
                if (!it.path.equals(iv.getTag())) return;
                Drawable dr = null;
                try {
                    ImageDecoder.Source src = ImageDecoder.createSource(new File(it.path));
                    dr = ImageDecoder.decodeDrawable(src, (decoder, info, s) -> {
                        int max = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                        if (max > 240) {
                            int ss = 1;
                            while (max / (ss * 2) >= 200) ss *= 2;
                            decoder.setTargetSampleSize(ss);
                        }
                    });
                } catch (Throwable ignored) {
                }
                if (dr instanceof AnimatedImageDrawable) {
                    final Drawable finalDr = dr;
                    h.post(() -> {
                        if (it.path.equals(iv.getTag())) {
                            iv.setImageDrawable(finalDr);
                            ((AnimatedImageDrawable) finalDr).start();
                        }
                    });
                } else {
                    final Bitmap bm = makeThumb(it.path);
                    if (bm != null) thumbs.put(it.path, bm);
                    final Drawable fallback = dr;
                    h.post(() -> {
                        if (!it.path.equals(iv.getTag())) return;
                        if (bm != null) iv.setImageBitmap(bm);
                        else if (fallback != null) iv.setImageDrawable(fallback);
                    });
                }
            });
        } catch (Exception ignored) {
        }
    }

    void rebuild() {
        rows = filter == TAB_TEXTS ? rowsText : listFor(filter - 1);
        boolean loading = (filter == TAB_MEDIA && mediaFastBusy)
                || (filter == TAB_AUDIO && audioFastBusy)
                || ((filter == TAB_VOICE || filter == TAB_STATUS) && voiceFastBusy);
        String emptyMsg;
        if (errText != null) emptyMsg = errText;
        else if (loading) emptyMsg = "Загрузка…";
        else if (!searchQuery.isEmpty()) emptyMsg = "Ничего не найдено";
        else emptyMsg = "Сообщений не найдено";
        emptyTv.setText(emptyMsg);
        adapter.notifyDataSetChanged();
    }

    static boolean same(Item a, Item b) {
        return a != null && b != null && a.path.equals(b.path);
    }

    // ---------- formatting ----------

    static String dayLabelFast(long t, int y, int d, int nowY, int nowD, int yestY, int yestD) {
        if (y == nowY && d == nowD) return "Сегодня";
        if (y == yestY && d == yestD) return "Вчера";
        return DAY_FMT.get().format(new Date(t));
    }

    static String timeFmt(long t) {
        return TIME_FMT.get().format(new Date(t));
    }

    static String fmt(long ms) {
        long s = ms / 1000;
        long hh = s / 3600, mm = (s % 3600) / 60, ss = s % 60;
        if (hh > 0) return String.format(Locale.US, "%d:%02d:%02d", hh, mm, ss);
        return String.format(Locale.US, "%d:%02d", mm, ss);
    }

    String titleOf(Item it) {
        if (it.kind == KIND_STATUS) return "Статус";
        if (it.sent) return "Вы";
        if (it.label != null) return it.label;
        if (it.kind == KIND_MEDIA) return isVideo(it.path) ? "Видео" : "Фото";
        return it.voice ? "Голосовое сообщение" : "Аудиофайл";
    }

    String durText(Item it) {
        if (it.dur > 0) return fmt(it.dur);
        Long d = durCache.get(it.key());
        if (d == null) {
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
                durCache.put(k, d);
                synchronized (durDirty) {
                    durDirty.put(k, d);
                }
                h.post(() -> {
                    pending.remove(k);
                    scheduleRefresh();
                    scheduleDurFlush();
                });
            });
        } catch (Exception ignored) {
        }
    }

    void scheduleDurFlush() {
        if (durFlushPosted) return;
        durFlushPosted = true;
        h.postDelayed(flushDurRun, 1200);
    }

    void flushDur() {
        durFlushPosted = false;
        h.removeCallbacks(flushDurRun);
        HashMap<String, Long> snap;
        synchronized (durDirty) {
            if (durDirty.isEmpty()) return;
            snap = new HashMap<>(durDirty);
            durDirty.clear();
        }
        SharedPreferences.Editor ed = durp.edit();
        for (Map.Entry<String, Long> e : snap.entrySet()) {
            ed.putLong(e.getKey(), e.getValue());
        }
        ed.apply();
    }

    void scheduleRefresh() {
        if (refreshPosted) return;
        refreshPosted = true;
        h.postDelayed(() -> {
            refreshPosted = false;
            adapter.notifyDataSetChanged();
        }, 250);
    }

    // ---------- audio focus & proximity ----------

    void requestFocus() {
        if (am == null || focusReq == null) return;
        try {
            int res = am.requestAudioFocus(focusReq);
            hasFocus = (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        } catch (Exception ignored) {
        }
    }

    void abandonFocus() {
        if (am == null || focusReq == null || !hasFocus) return;
        try {
            am.abandonAudioFocusRequest(focusReq);
        } catch (Exception ignored) {
        }
        hasFocus = false;
    }

    void onAudioFocusChange(int change) {
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            if (isPlayingNow()) {
                try {
                    mp.pause();
                } catch (Exception ignored) {
                }
                pausedByFocus = (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
                stopProx();
                updatePlayBtn();
                adapter.notifyDataSetChanged();
            }
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            if (mp != null) {
                try {
                    mp.setVolume(0.25f, 0.25f);
                } catch (Exception ignored) {
                }
            }
        } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
            if (mp != null) {
                try {
                    mp.setVolume(1f, 1f);
                    if (pausedByFocus && cur != null) {
                        pausedByFocus = false;
                        mp.start();
                        applySpeed();
                        startProx();
                        updatePlayBtn();
                        adapter.notifyDataSetChanged();
                    }
                } catch (Exception ignored) {
                }
            }
        }
    }

    boolean isHeadsetConnected() {
        if (am == null) return false;
        try {
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                int t = d.getType();
                if (t == AudioDeviceInfo.TYPE_WIRED_HEADSET
                        || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                        || t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                        || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        || t == AudioDeviceInfo.TYPE_USB_HEADSET) {
                    return true;
                }
                if (Build.VERSION.SDK_INT >= 31
                        && (t == AudioDeviceInfo.TYPE_BLE_HEADSET
                        || t == AudioDeviceInfo.TYPE_BLE_SPEAKER)) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    void startProx() {
        if (proxRegistered || sm == null || proxSensor == null || !sp.getBoolean("prox_on", true)) return;
        try {
            sm.registerListener(proxListener, proxSensor, SensorManager.SENSOR_DELAY_NORMAL);
            proxRegistered = true;
        } catch (Exception ignored) {
        }
    }

    void stopProx() {
        if (proxRegistered && sm != null) {
            try {
                sm.unregisterListener(proxListener);
            } catch (Exception ignored) {
            }
            proxRegistered = false;
        }
        if (proxLock != null && proxLock.isHeld()) {
            try {
                proxLock.release();
            } catch (Exception ignored) {
            }
        }
        if (earpieceActive && am != null) {
            try {
                am.setSpeakerphoneOn(true);
                am.setMode(AudioManager.MODE_NORMAL);
            } catch (Exception ignored) {
            }
        }
        nearEar = false;
        earpieceActive = false;
    }

    void pauseFromEar() {
        int pos = 0;
        try {
            if (mp != null) pos = mp.getCurrentPosition();
        } catch (Exception ignored) {
        }
        pausedPos = pos;
        releasePlayerOnly();
        stopProx();
        abandonFocus();
        updatePlayBtn();
        adapter.notifyDataSetChanged();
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
        if (same(it, cur)) {
            if (mp != null) {
                try {
                    if (mp.isPlaying()) {
                        mp.pause();
                        pausedByFocus = false;
                        stopProx();
                        abandonFocus();
                    } else {
                        requestFocus();
                        mp.start();
                        applySpeed();
                        startProx();
                    }
                } catch (Exception ignored) {
                }
                updatePlayBtn();
                adapter.notifyDataSetChanged();
            } else {
                playAt(it, pausedPos, false);
            }
        } else {
            playAt(it, 0, false);
        }
    }

    void playAt(Item it, int startPos, boolean useEar) {
        releasePlayerOnly();
        pausedByFocus = false;
        pausedPos = 0;
        requestFocus();

        if (useEar) {
            if (am != null) {
                try {
                    am.setMode(AudioManager.MODE_IN_COMMUNICATION);
                    am.setSpeakerphoneOn(false);
                } catch (Exception ignored) {
                }
            }
            if (proxLock != null && !proxLock.isHeld()) {
                try {
                    proxLock.acquire(600000L);
                } catch (Exception ignored) {
                }
            }
            earpieceActive = true;
            nearEar = true;
        } else if (earpieceActive) {
            stopProx();
        }

        MediaPlayer m = null;
        try {
            m = new MediaPlayer();
            m.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(useEar ? AudioAttributes.USAGE_VOICE_COMMUNICATION : AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            m.setDataSource(it.path);
            m.prepare();
            m.setOnCompletionListener(x -> onDone());
            mp = m;
            cur = it;
            markPlayed(it);
            if (startPos > 0 && startPos < m.getDuration()) {
                m.seekTo(startPos);
            }
            m.start();
            applySpeed();
            seek.setMax(m.getDuration());
            seek.setProgress(Math.max(0, startPos));
            pTitle.setText(titleOf(it) + "  ·  " + timeFmt(it.time));
            player.setVisibility(View.VISIBLE);
            startProx();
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
            stopProx();
            abandonFocus();
            adapter.notifyDataSetChanged();
        }
    }

    void closePlayer() {
        releasePlayer();
        cur = null;
        pausedPos = 0;
        player.setVisibility(View.GONE);
        adapter.notifyDataSetChanged();
    }

    void releasePlayerOnly() {
        h.removeCallbacks(tick);
        if (mp != null) {
            try {
                mp.release();
            } catch (Exception ignored) {
            }
            mp = null;
        }
    }

    void releasePlayer() {
        releasePlayerOnly();
        stopProx();
        abandonFocus();
    }

    void onDone() {
        final Item next = sp.getBoolean("auto_next", true) ? nextNewer(cur) : null;
        if (next != null) {
            final boolean keepEar = earpieceActive && nearEar;
            h.post(() -> playAt(next, 0, keepEar));
        } else {
            stopProx();
            abandonFocus();
            updatePlayBtn();
            adapter.notifyDataSetChanged();
        }
    }

    Item nextNewer(Item it) {
        if (it == null) return null;
        ArrayList<Object> src = listFor(it.kind);
        int i = -1;
        for (int k = 0; k < src.size(); k++) {
            Object ro = src.get(k);
            if (ro instanceof Item && same((Item) ro, it)) {
                i = k;
                break;
            }
        }
        if (i < 0) return null;
        for (int j = i - 1; j >= 0; j--) {
            Object o = src.get(j);
            if (o instanceof Item && ((Item) o).kind < KIND_MEDIA && !((Item) o).sent) {
                return (Item) o;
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
        if (mp != null) {
            try {
                int p = Math.max(0, Math.min(mp.getDuration(), mp.getCurrentPosition() + ms));
                mp.seekTo(p);
                seek.setProgress(p);
            } catch (Exception ignored) {
            }
        } else if (cur != null) {
            pausedPos = Math.max(0, Math.min(seek.getMax(), pausedPos + ms));
            seek.setProgress(pausedPos);
            pTime.setText(fmt(pausedPos) + " / " + fmt(seek.getMax()));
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
            reload(true);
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

        TextView hint2 = tv("Если переключатель серый: Настройки телефона → Приложения → WaSpy → "
                + "⋮ (три точки) → «Разрешить ограниченные настройки».", 13, SUB, false);
        l.addView(hint2);

        Switch swDedup = new Switch(this);
        swDedup.setText("Убирать дубликаты файлов");
        swDedup.setChecked(sp.getBoolean("dedup_on", true));
        swDedup.setPadding(0, dp(16), 0, dp(10));
        swDedup.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
            sp.edit().putBoolean("dedup_on", on).apply();
            reload(true);
        });
        l.addView(swDedup);

        Switch swSent = new Switch(this);
        swSent.setText("Показывать исходящие (папка Sent)");
        swSent.setChecked(sp.getBoolean("show_sent", true));
        swSent.setPadding(0, dp(10), 0, dp(10));
        swSent.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
            sp.edit().putBoolean("show_sent", on).apply();
            if (on) {
                audioSubDone = false;
                mediaSubDone = false;
                reload(false);
            } else {
                applySearch();
            }
        });
        l.addView(swSent);

        Switch swGrid = new Switch(this);
        swGrid.setText("Сетка 3 колонки для фото и статусов");
        swGrid.setChecked(sp.getBoolean("grid_on", true));
        swGrid.setPadding(0, dp(10), 0, dp(10));
        swGrid.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
            sp.edit().putBoolean("grid_on", on).apply();
            applySearch();
        });
        l.addView(swGrid);

        Switch swProx = new Switch(this);
        swProx.setText("Разговорный динамик у уха");
        swProx.setChecked(sp.getBoolean("prox_on", true));
        swProx.setPadding(0, dp(10), 0, dp(10));
        swProx.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
            sp.edit().putBoolean("prox_on", on).apply();
            if (!on) stopProx();
            else if (isPlayingNow()) startProx();
        });
        l.addView(swProx);

        Switch swAuto = new Switch(this);
        swAuto.setText("Автоматически включать следующее (более новое)");
        swAuto.setChecked(sp.getBoolean("auto_next", true));
        swAuto.setPadding(0, dp(10), 0, dp(10));
        swAuto.setOnCheckedChangeListener((CompoundButton b, boolean on) ->
                sp.edit().putBoolean("auto_next", on).apply());
        l.addView(swAuto);

        Switch swText = new Switch(this);
        swText.setText("Сохранять текст сообщений из уведомлений");
        swText.setChecked(sp.getBoolean("text_on", true));
        swText.setPadding(0, dp(10), 0, dp(10));
        swText.setOnCheckedChangeListener((CompoundButton b, boolean on) ->
                sp.edit().putBoolean("text_on", on).apply());
        l.addView(swText);

        TextView ageLbl = tv("Показывать сообщения за:", 14, TXT, true);
        ageLbl.setPadding(0, dp(8), 0, dp(4));
        l.addView(ageLbl);
        RadioGroup rg = new RadioGroup(this);
        String[] ageNames = {"Последние 24 часа", "Последние 12 часов", "Без ограничений"};
        int[] ageVals = {24, 12, 0};
        int curAge = sp.getInt("age_h", 0);
        for (int i = 0; i < 3; i++) {
            final int val = ageVals[i];
            RadioButton rb = new RadioButton(this);
            rb.setText(ageNames[i]);
            rb.setChecked(val == curAge);
            rb.setOnClickListener(vw -> {
                sp.edit().putInt("age_h", val).apply();
                applySearch();
            });
            rg.addView(rb);
        }
        l.addView(rg);

        Button bExportChat = new Button(this);
        bExportChat.setText("Экспорт чата из архива WhatsApp");
        bExportChat.setOnClickListener(v -> startActivity(new Intent(this, ChatExportActivity.class)));
        l.addView(bExportChat);

        Button bClear = new Button(this);
        bClear.setText("Очистить сохранённые имена");
        bClear.setOnClickListener(v -> {
            Store.clearNames(this);
            toast("Имена очищены");
            reload(true);
        });
        l.addView(bClear);

        Button bClearText = new Button(this);
        bClearText.setText("Очистить журнал текста");
        bClearText.setOnClickListener(v -> {
            Store.clearTexts(this);
            rowsText = new ArrayList<>();
            rebuild();
            toast("Журнал очищен");
        });
        l.addView(bClearText);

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
            return 4;
        }

        @Override
        public int getItemViewType(int i) {
            Object o = rows.get(i);
            if (o instanceof String) return 0;
            if (o instanceof Item) return 1;
            if (o instanceof TextEntry) return 2;
            return 3;
        }

        @Override
        public boolean isEnabled(int i) {
            Object o = rows.get(i);
            return !(o instanceof String) && !(o instanceof GridRow);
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
            if (o instanceof TextEntry) {
                final TextEntry te = (TextEntry) o;
                Store.Msg m = te.msg;
                MVH mv;
                if (cv == null) {
                    LinearLayout r = new LinearLayout(MainActivity.this);
                    r.setOrientation(LinearLayout.HORIZONTAL);
                    r.setGravity(Gravity.CENTER_VERTICAL);
                    r.setPadding(dp(16), dp(10), dp(14), dp(10));

                    LinearLayout col = new LinearLayout(MainActivity.this);
                    col.setOrientation(LinearLayout.VERTICAL);

                    mv = new MVH();
                    mv.name = tv("", 15, ACC, true);
                    mv.text = tv("", 15, TXT, false);
                    mv.text.setEllipsize(TextUtils.TruncateAt.END);

                    mv.thumbBox = new FrameLayout(MainActivity.this);
                    mv.thumbBox.setVisibility(View.GONE);
                    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(dp(156), dp(92));
                    tlp.topMargin = dp(6);
                    tlp.bottomMargin = dp(2);
                    mv.thumbBox.setLayoutParams(tlp);

                    mv.thumb = new ImageView(MainActivity.this);
                    mv.thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    mv.thumb.setBackgroundColor(CARD);
                    mv.thumbBox.addView(mv.thumb, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                    mv.mediaBadge = tv("", 11, TXT, true);
                    mv.mediaBadge.setBackgroundColor(0xAA000000);
                    mv.mediaBadge.setPadding(dp(6), dp(2), dp(6), dp(2));
                    FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                            Gravity.BOTTOM | Gravity.START);
                    blp.leftMargin = dp(6);
                    blp.bottomMargin = dp(6);
                    mv.thumbBox.addView(mv.mediaBadge, blp);

                    mv.sub = tv("", 12, SUB, false);
                    mv.sub.setPadding(0, dp(2), 0, 0);

                    col.addView(mv.name);
                    col.addView(mv.text);
                    col.addView(mv.thumbBox);
                    col.addView(mv.sub);

                    r.addView(col, new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    mv.playBtn = tv("▶", 15, 0xFF111111, true);
                    mv.playBtn.setGravity(Gravity.CENTER);
                    GradientDrawable bgPlay = new GradientDrawable();
                    bgPlay.setShape(GradientDrawable.OVAL);
                    bgPlay.setColor(ACC);
                    mv.playBtn.setBackground(bgPlay);
                    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(40), dp(40));
                    plp.leftMargin = dp(10);
                    mv.playBtn.setLayoutParams(plp);
                    mv.playBtn.setVisibility(View.GONE);
                    r.addView(mv.playBtn);

                    r.setTag(mv);
                    cv = r;
                } else {
                    mv = (MVH) cv.getTag();
                }

                mv.name.setText(m.label);
                mv.text.setText(m.text);
                mv.text.setMaxLines(expanded.contains(m.id + "|" + m.t) ? 1000 : 4);

                final Item la = te.linkedAudio;
                boolean isAudioCur = la != null && la == cur;
                if (la != null || te.mentionsAudio) {
                    mv.playBtn.setVisibility(View.VISIBLE);
                    mv.playBtn.setText(isAudioCur && isPlayingNow() ? "❚❚" : "▶");
                    GradientDrawable bg = (GradientDrawable) mv.playBtn.getBackground();
                    bg.setColor(la != null ? ACC : 0xFF3A3A3E);
                    mv.playBtn.setTextColor(la != null ? 0xFF111111 : SUB);
                    mv.playBtn.setOnClickListener(v -> {
                        if (la != null) toggle(la);
                        else toast("Аудиофайл не найден (не загружен в WhatsApp)");
                    });
                } else {
                    mv.playBtn.setVisibility(View.GONE);
                    mv.playBtn.setOnClickListener(null);
                }

                final Item lm = te.linkedMedia;
                final Item ls = te.linkedSticker;
                LinearLayout.LayoutParams tlp = (LinearLayout.LayoutParams) mv.thumbBox.getLayoutParams();
                if (lm != null && lm.path != null) {
                    if (tlp.width != dp(156) || tlp.height != dp(92)) {
                        tlp.width = dp(156);
                        tlp.height = dp(92);
                        mv.thumbBox.setLayoutParams(tlp);
                    }
                    mv.thumbBox.setVisibility(View.VISIBLE);
                    mv.thumb.setBackgroundColor(CARD);
                    mv.thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    mv.mediaBadge.setVisibility(View.VISIBLE);
                    boolean vid = isVideo(lm.path);
                    mv.mediaBadge.setText(vid
                            ? (lm.dur > 0 ? "▶ ВИДЕО " + fmt(lm.dur) : "▶ ВИДЕО")
                            : "ФОТО");
                    bindThumb(mv.thumb, lm);
                    mv.thumbBox.setOnClickListener(v -> openSingleMediaViewer(lm));
                } else if (ls != null && ls.path != null) {
                    if (tlp.width != dp(116) || tlp.height != dp(116)) {
                        tlp.width = dp(116);
                        tlp.height = dp(116);
                        mv.thumbBox.setLayoutParams(tlp);
                    }
                    mv.thumbBox.setVisibility(View.VISIBLE);
                    mv.thumb.setBackgroundColor(Color.TRANSPARENT);
                    mv.thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    mv.mediaBadge.setVisibility(View.GONE);
                    bindSticker(mv.thumb, ls);
                    mv.thumbBox.setOnClickListener(v -> openSingleMediaViewer(ls));
                } else {
                    stopAnim(mv.thumb);
                    mv.thumbBox.setVisibility(View.GONE);
                    mv.thumb.setTag(null);
                    mv.thumb.setImageDrawable(null);
                    mv.thumbBox.setOnClickListener(null);
                }

                String subStr = timeFmt(m.t);
                if (la != null) {
                    subStr += " · " + durText(la);
                } else if (te.mentionsAudio) {
                    subStr += " · аудио не найдено";
                }
                if (lm != null) {
                    subStr += isVideo(lm.path) ? " · видео" : " · фото";
                } else if (ls != null) {
                    subStr += " · стикер";
                } else if (te.mentionsSticker) {
                    subStr += " · стикер не найден";
                }
                mv.sub.setText(subStr);
                cv.setBackgroundColor(isAudioCur ? CARD : 0x00000000);
                return cv;
            }
            if (o instanceof GridRow) {
                GridRow gr = (GridRow) o;
                GVH gv;
                if (cv == null) {
                    LinearLayout r = new LinearLayout(MainActivity.this);
                    r.setOrientation(LinearLayout.HORIZONTAL);
                    r.setPadding(dp(4), 0, dp(4), dp(4));
                    gv = new GVH();
                    for (int j = 0; j < 3; j++) {
                        FrameLayout cell = new FrameLayout(MainActivity.this);
                        cell.setBackgroundColor(CARD);

                        ImageView im = new ImageView(MainActivity.this);
                        im.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        cell.addView(im, new FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                        TextView sent = tv("↗", 11, ACC, true);
                        GradientDrawable sb = new GradientDrawable();
                        sb.setColor(0xAA000000);
                        sb.setCornerRadius(dp(6));
                        sent.setBackground(sb);
                        sent.setPadding(dp(5), dp(1), dp(5), dp(1));
                        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                                Gravity.TOP | Gravity.START);
                        slp.setMargins(dp(4), dp(4), 0, 0);
                        cell.addView(sent, slp);

                        TextView vid = tv("▶", 11, TXT, true);
                        GradientDrawable vb = new GradientDrawable();
                        vb.setColor(0xAA000000);
                        vb.setCornerRadius(dp(6));
                        vid.setBackground(vb);
                        vid.setPadding(dp(5), dp(1), dp(5), dp(1));
                        FrameLayout.LayoutParams vlp = new FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                                Gravity.TOP | Gravity.END);
                        vlp.setMargins(0, dp(4), dp(4), 0);
                        cell.addView(vid, vlp);

                        TextView lbl = tv("", 11, TXT, false);
                        lbl.setSingleLine(true);
                        lbl.setEllipsize(TextUtils.TruncateAt.END);
                        lbl.setBackgroundColor(0x88000000);
                        lbl.setPadding(dp(5), dp(2), dp(5), dp(2));
                        cell.addView(lbl, new FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                                Gravity.BOTTOM));

                        cell.setOnClickListener(v -> {
                            Object tag = v.getTag();
                            if (tag instanceof Item) openViewer((Item) tag);
                        });
                        cell.setOnLongClickListener(v -> {
                            Object tag = v.getTag();
                            if (tag instanceof Item) {
                                showItemMenu((Item) tag);
                                return true;
                            }
                            return false;
                        });

                        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, tileSize, 1f);
                        clp.setMargins(dp(2), 0, dp(2), 0);
                        r.addView(cell, clp);

                        gv.cells[j] = cell;
                        gv.thumbs[j] = im;
                        gv.labels[j] = lbl;
                        gv.vids[j] = vid;
                        gv.sents[j] = sent;
                    }
                    r.setTag(gv);
                    cv = r;
                } else {
                    gv = (GVH) cv.getTag();
                }
                for (int j = 0; j < 3; j++) {
                    if (j < gr.count) {
                        Item it = gr.items[j];
                        gv.cells[j].setVisibility(View.VISIBLE);
                        gv.cells[j].setTag(it);
                        bindThumb(gv.thumbs[j], it);
                        gv.sents[j].setVisibility(it.sent ? View.VISIBLE : View.GONE);
                        if (isVideo(it.path)) {
                            gv.vids[j].setVisibility(View.VISIBLE);
                            gv.vids[j].setText(it.dur > 0 ? "▶ " + fmt(it.dur) : "▶");
                        } else {
                            gv.vids[j].setVisibility(View.GONE);
                        }
                        gv.labels[j].setText(it.label != null ? it.label : timeFmt(it.time));
                    } else {
                        gv.cells[j].setVisibility(View.INVISIBLE);
                        gv.cells[j].setTag(null);
                        gv.thumbs[j].setTag(null);
                        gv.thumbs[j].setImageDrawable(null);
                    }
                }
                return cv;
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
                vh.thumb = new ImageView(MainActivity.this);
                vh.thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                r.addView(vh.thumb, new LinearLayout.LayoutParams(dp(56), dp(56)));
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
            boolean media = it.kind >= KIND_MEDIA;
            vh.icon.setVisibility(media ? View.GONE : View.VISIBLE);
            vh.thumb.setVisibility(media ? View.VISIBLE : View.GONE);
            vh.name.setText(titleOf(it));
            vh.name.setTextColor(it.label != null || it.sent || media ? TXT : 0xFFB0B0B0);
            if (media) {
                bindThumb(vh.thumb, it);
                vh.name.setTypeface(Typeface.DEFAULT);
                vh.sub.setText((it.sent ? "Исходящее · " : "") + timeFmt(it.time)
                        + (isVideo(it.path) ? (it.dur > 0 ? " · видео " + fmt(it.dur) : " · видео") : ""));
                cv.setBackgroundColor(0x00000000);
            } else {
                boolean isCur = same(it, cur);
                vh.icon.setText(isCur && isPlayingNow() ? "❚❚" : "▶");
                vh.name.setTypeface(played.contains(it.path) ? Typeface.DEFAULT : Typeface.DEFAULT_BOLD);
                vh.sub.setText((it.sent ? "Исходящее · " : "") + timeFmt(it.time) + " · " + durText(it)
                        + (it.kind == KIND_AUDIO ? " · аудио" : ""));
                cv.setBackgroundColor(isCur ? CARD : 0x00000000);
            }
            return cv;
        }
    }
}
