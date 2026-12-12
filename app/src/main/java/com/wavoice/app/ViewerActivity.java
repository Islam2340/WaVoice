package com.wavoice.app;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.PointF;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.ExifInterface;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.File;
import java.util.ArrayList;
import java.util.Locale;

public class ViewerActivity extends Activity {

    static final int ACC = 0xFF25D366, TXT = 0xFFEDEDED, SUB = 0xFFBBBBBB;
    static final float[] SPEEDS = {1f, 1.25f, 1.5f, 2f};
    static final String[] SPEED_NAMES = {"1x", "1.25x", "1.5x", "2x"};

    static final class ZoomImageView extends ImageView {
        private final Matrix matrix = new Matrix();
        private final float[] values = new float[9];
        private final ScaleGestureDetector scaleDetector;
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
                    if (!initialized) fitToScreen();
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
        }

        private float getCurrentScale() {
            matrix.getValues(values);
            return values[Matrix.MSCALE_X];
        }

        boolean isZoomed() {
            return initialized && getCurrentScale() > baseScale * 1.02f;
        }

        boolean isScaling() {
            return scaleDetector.isInProgress();
        }

        void toggleDoubleTapZoom(float x, float y) {
            if (!initialized) fitToScreen();
            if (!initialized) return;
            if (getCurrentScale() > baseScale * 1.2f) {
                fitToScreen();
            } else {
                matrix.postScale(2.5f, 2.5f, x, y);
                fixBounds();
                setImageMatrix(matrix);
            }
        }

        @Override
        public void setImageBitmap(Bitmap bm) {
            super.setImageBitmap(bm);
            initialized = false;
            fitToScreen();
        }

        @Override
        public void setImageDrawable(Drawable drawable) {
            super.setImageDrawable(drawable);
            initialized = false;
            if (drawable == null) {
                matrix.reset();
                baseScale = 1f;
                setImageMatrix(matrix);
            } else {
                fitToScreen();
            }
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            initialized = false;
            fitToScreen();
        }

        void fitToScreen() {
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

        void handleTouch(MotionEvent event) {
            if (getDrawable() == null) return;
            if (!initialized) fitToScreen();
            scaleDetector.onTouchEvent(event);
            int act = event.getActionMasked();
            switch (act) {
                case MotionEvent.ACTION_DOWN:
                    last.set(event.getX(), event.getY());
                    isDragging = true;
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    isDragging = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (isDragging && !scaleDetector.isInProgress() && event.getPointerCount() == 1 && isZoomed()) {
                        float cx = event.getX(), cy = event.getY();
                        matrix.postTranslate(cx - last.x, cy - last.y);
                        fixBounds();
                        setImageMatrix(matrix);
                        last.set(cx, cy);
                    }
                    break;
                case MotionEvent.ACTION_POINTER_UP:
                    isDragging = false;
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    isDragging = false;
                    break;
            }
        }
    }

    final Handler h = new Handler(Looper.getMainLooper());
    SharedPreferences sp;

    ArrayList<String> paths = new ArrayList<>();
    int idx = 0;
    int speedIdx = 0;
    boolean isVid = false;
    boolean controlsVisible = true;
    boolean dragging = false;
    boolean boosting = false;
    boolean touchInChrome = false;
    boolean completed = false;
    boolean prepared = false;

    FrameLayout root;
    ZoomImageView iv;
    VideoView vv;
    MediaPlayer vmp;
    LinearLayout topBar, vBar;
    TextView info, vTime, bPlay, bSpeed, boostBadge;
    SeekBar seek;
    GestureDetector gd;

    final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (isVid && prepared) {
                try {
                    int d = vv.getDuration();
                    int p = vv.getCurrentPosition();
                    if (d > 0) {
                        if (seek.getMax() != d) seek.setMax(d);
                        if (!dragging) seek.setProgress(Math.min(p, d));
                        vTime.setText(fmt(p) + " / " + fmt(d));
                    }
                } catch (Exception ignored) {
                }
                if (isPlayingNow()) {
                    h.postDelayed(this, 200);
                }
            }
        }
    };

    final Runnable autoHide = () -> {
        if (isVid && isPlayingNow() && !dragging && !boosting) {
            setControlsVisible(false);
        }
    };

    int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    static boolean isVideo(String p) {
        String l = p.toLowerCase(Locale.ROOT);
        return l.endsWith(".mp4") || l.endsWith(".3gp") || l.endsWith(".mkv") || l.endsWith(".mov")
                || l.endsWith(".webm") || l.endsWith(".avi");
    }

    static boolean isAnimFormat(String p) {
        String l = p.toLowerCase(Locale.ROOT);
        return l.endsWith(".webp") || l.endsWith(".gif");
    }

    static String fmt(long ms) {
        if (ms < 0) ms = 0;
        long s = ms / 1000;
        long hh = s / 3600, mm = (s % 3600) / 60, ss = s % 60;
        if (hh > 0) return String.format(Locale.US, "%d:%02d:%02d", hh, mm, ss);
        return String.format(Locale.US, "%d:%02d", mm, ss);
    }

    TextView mkTv(String s, int size, int color, boolean bold) {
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
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        sp = getSharedPreferences("wavoice", MODE_PRIVATE);
        speedIdx = Math.min(Math.max(sp.getInt("video_speed_idx", 0), 0), SPEEDS.length - 1);

        ArrayList<String> ps = getIntent().getStringArrayListExtra("paths");
        if (ps != null) paths = ps;
        idx = getIntent().getIntExtra("index", 0);

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        iv = new ZoomImageView(this);
        root.addView(iv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        vv = new VideoView(this);
        vv.setVisibility(View.GONE);
        root.addView(vv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));

        // Верхняя панель
        topBar = new LinearLayout(this);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(0x88000000);
        topBar.setPadding(dp(14), dp(8), dp(6), dp(8));
        info = mkTv("", 14, Color.WHITE, false);
        topBar.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView bShare = mkTv("Поделиться", 14, Color.WHITE, false);
        bShare.setPadding(dp(10), dp(8), dp(10), dp(8));
        bShare.setOnClickListener(v -> share());
        topBar.addView(bShare);

        TextView bSave = mkTv("Сохранить", 14, ACC, false);
        bSave.setPadding(dp(10), dp(8), dp(10), dp(8));
        bSave.setOnClickListener(v -> save());
        topBar.addView(bSave);

        TextView bClose = mkTv("✕", 20, Color.WHITE, false);
        bClose.setPadding(dp(10), dp(4), dp(10), dp(4));
        bClose.setOnClickListener(v -> finish());
        topBar.addView(bClose);

        root.addView(topBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // Индикатор временного ускорения при удержании пальца
        boostBadge = mkTv("2x ▶▶", 14, ACC, true);
        GradientDrawable bbg = new GradientDrawable();
        bbg.setColor(0xCC1A1A1C);
        bbg.setCornerRadius(dp(16));
        bbg.setStroke(dp(1), 0x5525D366);
        boostBadge.setBackground(bbg);
        boostBadge.setPadding(dp(14), dp(6), dp(14), dp(6));
        boostBadge.setVisibility(View.GONE);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        blp.topMargin = dp(58);
        root.addView(boostBadge, blp);

        // Нижняя панель управления видео
        vBar = new LinearLayout(this);
        vBar.setOrientation(LinearLayout.VERTICAL);
        vBar.setBackgroundColor(0xCC141416);
        vBar.setPadding(dp(14), dp(8), dp(14), dp(10));
        vBar.setVisibility(View.GONE);

        LinearLayout sRow = new LinearLayout(this);
        sRow.setGravity(Gravity.CENTER_VERTICAL);
        seek = new SeekBar(this);
        seek.setProgressTintList(ColorStateList.valueOf(ACC));
        seek.setThumbTintList(ColorStateList.valueOf(ACC));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser && prepared) {
                    try {
                        vv.seekTo(p);
                        completed = false;
                        vTime.setText(fmt(p) + " / " + fmt(s.getMax()));
                    } catch (Exception ignored) {
                    }
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
                dragging = true;
                h.removeCallbacks(autoHide);
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
                if (isPlayingNow()) applyVideoSpeed();
                scheduleAutoHide();
            }
        });
        sRow.addView(seek, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        vTime = mkTv("0:00 / 0:00", 12, SUB, false);
        vTime.setPadding(dp(6), 0, 0, 0);
        sRow.addView(vTime);
        vBar.addView(sRow);

        LinearLayout btns = new LinearLayout(this);
        btns.setGravity(Gravity.CENTER);
        TextView bBack = mkTv("−10 с", 15, TXT, false);
        bBack.setOnClickListener(v -> seekBy(-10000));
        bPlay = mkTv("❚❚", 22, ACC, true);
        bPlay.setOnClickListener(v -> togglePlay());
        TextView bFwd = mkTv("+10 с", 15, TXT, false);
        bFwd.setOnClickListener(v -> seekBy(10000));
        bSpeed = mkTv(SPEED_NAMES[speedIdx], 15, TXT, true);
        bSpeed.setOnClickListener(v -> cycleSpeed());

        TextView[] bs = {bBack, bPlay, bFwd, bSpeed};
        for (TextView t : bs) {
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(8), 0, dp(8));
            btns.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        vBar.addView(btns);
        updateSpeedBtn();

        root.addView(vBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (boosting || (!isVid && iv.isScaling())) return true;
                setControlsVisible(!controlsVisible);
                if (controlsVisible) scheduleAutoHide();
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (!isVid && !boosting) {
                    iv.toggleDoubleTapZoom(e.getX(), e.getY());
                    return true;
                }
                return false;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                if (isVid && prepared && isPlayingNow() && !boosting) {
                    startBoost();
                }
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (boosting || e1 == null || e2 == null) return false;
                if (!isVid && (iv.isZoomed() || iv.isScaling())) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) > dp(80) && Math.abs(vx) > 300 && Math.abs(dx) > Math.abs(dy)) {
                    show(dx < 0 ? idx + 1 : idx - 1);
                    return true;
                }
                return false;
            }
        });

        setContentView(root);
        show(idx);
    }

    void stopAnim() {
        Drawable d = iv != null ? iv.getDrawable() : null;
        if (Build.VERSION.SDK_INT >= 28 && d instanceof AnimatedImageDrawable) {
            ((AnimatedImageDrawable) d).stop();
        }
    }

    boolean hitView(View v, MotionEvent ev) {
        if (v == null || v.getVisibility() != View.VISIBLE) return false;
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        float x = ev.getRawX(), y = ev.getRawY();
        return x >= loc[0] && x <= loc[0] + v.getWidth()
                && y >= loc[1] && y <= loc[1] + v.getHeight();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        int act = ev.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN) {
            touchInChrome = hitView(topBar, ev) || hitView(vBar, ev);
            if (touchInChrome) h.removeCallbacks(autoHide);
        }
        if (!touchInChrome) {
            if (!isVid) {
                iv.handleTouch(ev);
            }
            if (isVid || (!iv.isScaling() && ev.getPointerCount() == 1)) {
                gd.onTouchEvent(ev);
            }
        }
        if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
            if (boosting) stopBoost();
            if (touchInChrome && !dragging) scheduleAutoHide();
            touchInChrome = false;
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!isVid && iv != null) {
            Drawable d = iv.getDrawable();
            if (Build.VERSION.SDK_INT >= 28 && d instanceof AnimatedImageDrawable) {
                ((AnimatedImageDrawable) d).start();
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopAnim();
        if (boosting) stopBoost();
        if (isVid && isPlayingNow()) {
            try {
                vv.pause();
            } catch (Exception ignored) {
            }
            h.removeCallbacks(tick);
            h.removeCallbacks(autoHide);
            updatePlayBtn();
            setControlsVisible(true);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopAnim();
        h.removeCallbacks(tick);
        h.removeCallbacks(autoHide);
        vmp = null;
        try {
            vv.stopPlayback();
        } catch (Exception ignored) {
        }
    }

    boolean isPlayingNow() {
        try {
            return vv != null && vv.isPlaying();
        } catch (Exception e) {
            return false;
        }
    }

    float targetSpeed() {
        if (boosting) {
            return SPEEDS[speedIdx] >= 2f ? 2.5f : 2f;
        }
        return SPEEDS[speedIdx];
    }

    void applyVideoSpeed() {
        if (vmp == null || !prepared) return;
        try {
            if (vv.isPlaying()) {
                vmp.setPlaybackParams(vmp.getPlaybackParams().setSpeed(targetSpeed()));
            }
        } catch (Exception ignored) {
        }
    }

    void cycleSpeed() {
        speedIdx = (speedIdx + 1) % SPEEDS.length;
        sp.edit().putInt("video_speed_idx", speedIdx).apply();
        updateSpeedBtn();
        applyVideoSpeed();
        scheduleAutoHide();
    }

    void updateSpeedBtn() {
        if (bSpeed == null) return;
        bSpeed.setText(SPEED_NAMES[speedIdx]);
        bSpeed.setTextColor(speedIdx > 0 ? ACC : TXT);
    }

    void startBoost() {
        boosting = true;
        float spVal = targetSpeed();
        boostBadge.setText((spVal == 2.5f ? "2.5x" : "2x") + " ▶▶");
        boostBadge.setVisibility(View.VISIBLE);
        h.removeCallbacks(autoHide);
        root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        applyVideoSpeed();
    }

    void stopBoost() {
        boosting = false;
        boostBadge.setVisibility(View.GONE);
        applyVideoSpeed();
        scheduleAutoHide();
    }

    void togglePlay() {
        if (!isVid || !prepared) return;
        try {
            if (vv.isPlaying()) {
                vv.pause();
                h.removeCallbacks(tick);
                h.removeCallbacks(autoHide);
                setControlsVisible(true);
            } else {
                if (completed) {
                    vv.seekTo(0);
                    completed = false;
                }
                vv.start();
                applyVideoSpeed();
                h.removeCallbacks(tick);
                h.post(tick);
                scheduleAutoHide();
            }
        } catch (Exception ignored) {
        }
        updatePlayBtn();
    }

    void seekBy(int ms) {
        if (!isVid || !prepared) return;
        try {
            int d = vv.getDuration();
            if (d <= 0) return;
            int p = Math.max(0, Math.min(d, vv.getCurrentPosition() + ms));
            vv.seekTo(p);
            completed = false;
            seek.setProgress(p);
            vTime.setText(fmt(p) + " / " + fmt(d));
            if (isPlayingNow()) applyVideoSpeed();
            scheduleAutoHide();
        } catch (Exception ignored) {
        }
    }

    void updatePlayBtn() {
        if (bPlay != null) bPlay.setText(isPlayingNow() ? "❚❚" : "▶");
    }

    void setControlsVisible(boolean vis) {
        controlsVisible = vis;
        topBar.setVisibility(vis ? View.VISIBLE : View.GONE);
        vBar.setVisibility((vis && isVid) ? View.VISIBLE : View.GONE);
    }

    void scheduleAutoHide() {
        h.removeCallbacks(autoHide);
        if (isVid && isPlayingNow() && !dragging && !boosting) {
            h.postDelayed(autoHide, 3500);
        }
    }

    void show(int i) {
        if (i < 0 || i >= paths.size()) return;
        idx = i;
        final int my = i;
        String p = paths.get(i);
        info.setText((i + 1) + " / " + paths.size());

        stopAnim();
        h.removeCallbacks(tick);
        h.removeCallbacks(autoHide);
        if (boosting) {
            boosting = false;
            boostBadge.setVisibility(View.GONE);
        }
        vmp = null;
        prepared = false;
        completed = false;
        try {
            vv.stopPlayback();
        } catch (Exception ignored) {
        }

        isVid = isVideo(p);
        setControlsVisible(true);
        if (isVid) {
            iv.setVisibility(View.GONE);
            vv.setVisibility(View.VISIBLE);
            seek.setProgress(0);
            vTime.setText("0:00 / 0:00");
            bPlay.setText("❚❚");
            updateSpeedBtn();
            vv.setVideoPath(p);
            vv.setOnPreparedListener(m -> {
                if (my != idx) return;
                vmp = m;
                prepared = true;
                completed = false;
                m.setOnSeekCompleteListener(mp -> {
                    if (my == idx) applyVideoSpeed();
                });
                int d = m.getDuration();
                if (d > 0) {
                    seek.setMax(d);
                    vTime.setText("0:00 / " + fmt(d));
                }
                vv.start();
                applyVideoSpeed();
                updatePlayBtn();
                h.removeCallbacks(tick);
                h.post(tick);
                scheduleAutoHide();
            });
            vv.setOnCompletionListener(m -> {
                if (my != idx) return;
                completed = true;
                if (boosting) stopBoost();
                h.removeCallbacks(tick);
                h.removeCallbacks(autoHide);
                int d = seek.getMax();
                if (d > 0) {
                    seek.setProgress(d);
                    vTime.setText(fmt(d) + " / " + fmt(d));
                }
                updatePlayBtn();
                setControlsVisible(true);
            });
            vv.setOnErrorListener((m, what, extra) -> {
                if (my == idx) {
                    prepared = false;
                    vmp = null;
                    updatePlayBtn();
                    Toast.makeText(ViewerActivity.this, "Не удалось воспроизвести видео", Toast.LENGTH_SHORT).show();
                }
                return true;
            });
        } else {
            vv.setVisibility(View.GONE);
            iv.setVisibility(View.VISIBLE);
            iv.setImageDrawable(null);
            final String path = p;
            new Thread(() -> {
                if (Build.VERSION.SDK_INT >= 28 && isAnimFormat(path)) {
                    Drawable dr = null;
                    try {
                        dr = ImageDecoder.decodeDrawable(ImageDecoder.createSource(new File(path)));
                    } catch (Throwable ignored) {
                    }
                    if (dr != null) {
                        final Drawable finalDr = dr;
                        runOnUiThread(() -> {
                            if (my == idx) {
                                iv.setImageDrawable(finalDr);
                                if (finalDr instanceof AnimatedImageDrawable) {
                                    ((AnimatedImageDrawable) finalDr).start();
                                }
                            }
                        });
                        return;
                    }
                }
                final Bitmap bm = decode(path);
                runOnUiThread(() -> {
                    if (my == idx && bm != null) iv.setImageBitmap(bm);
                });
            }).start();
        }
    }

    static Bitmap decode(String path) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            int ss = 1;
            while (o.outWidth / ss > 2048 || o.outHeight / ss > 2048) ss *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = ss;
            Bitmap b = BitmapFactory.decodeFile(path, o);
            if (b == null) return null;
            int deg = 0;
            try {
                ExifInterface ex = new ExifInterface(path);
                int ori = ex.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                if (ori == ExifInterface.ORIENTATION_ROTATE_90) deg = 90;
                else if (ori == ExifInterface.ORIENTATION_ROTATE_180) deg = 180;
                else if (ori == ExifInterface.ORIENTATION_ROTATE_270) deg = 270;
            } catch (Exception ignored) {
            }
            if (deg != 0) {
                Matrix m = new Matrix();
                m.postRotate(deg);
                b = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            }
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    void share() {
        if (idx < 0 || idx >= paths.size()) return;
        ShareProvider.shareFile(this, new File(paths.get(idx)));
    }

    void save() {
        if (idx < 0 || idx >= paths.size()) return;
        final File src = new File(paths.get(idx));
        new Thread(() -> {
            final String msg = ShareProvider.saveToDownloads(ViewerActivity.this, src);
            runOnUiThread(() -> Toast.makeText(ViewerActivity.this, msg, Toast.LENGTH_SHORT).show());
        }).start();
    }
}
