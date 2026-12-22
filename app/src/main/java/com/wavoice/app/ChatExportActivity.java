package com.wavoice.app;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.DownloadManager;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public class ChatExportActivity extends Activity {

    static final int BG = 0xFF111111, CARD = 0xFF1E1E20, TXT = 0xFFEDEDED, SUB = 0xFF9A9A9A, ACC = 0xFF25D366;
    static final int REQ_PICK = 401;

    static final Pattern LINE_P = Pattern.compile(
            "^\\u200E?\\[?(\\d{1,2}[./]\\d{1,2}[./]\\d{2,4}),?\\s+(\\d{1,2}:\\d{2}(?::\\d{2})?(?:\\s?[APap][Mm])?)\\]?\\s*(?:-\\s*)?(.*)$"
    );
    static final Pattern MEDIA_P = Pattern.compile(
            "([\\w\\-\\.\\s]+\\.(?:jpg|jpeg|png|webp|gif|mp4|opus|m4a|mp3|pdf))",
            Pattern.CASE_INSENSITIVE
    );

    static class ChatMsg {
        long time;
        String sender;
        String text;
        String mediaName;
    }

    final Handler h = new Handler(Looper.getMainLooper());
    final ArrayList<ChatMsg> allMsgs = new ArrayList<>();
    final HashMap<String, File> mediaFiles = new HashMap<>();
    File workDir;
    String chatTitle = "Чат WhatsApp";

    long fromMs = 0L, toMs = Long.MAX_VALUE;
    boolean userPickedPeriod = false;
    int formatIdx = 0; // 0 = HTML, 1 = PDF, 2 = TXT
    boolean includeMedia = true;
    float density;

    TextView tvInfo, tvStats, tvFrom, tvTo, tvStatus;
    Switch swMedia;
    Button bExport, bShareLast, bOpenFolder;
    RadioButton[] formatButtons = new RadioButton[3];
    File lastExported;

    int dp(int v) {
        return (int) (v * density + 0.5f);
    }

    TextView mkTv(String s, int sz, int col, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sz);
        t.setTextColor(col);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        density = getResources().getDisplayMetrics().density;
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        if (b != null) {
            fromMs = b.getLong("fromMs", 0L);
            toMs = b.getLong("toMs", Long.MAX_VALUE);
            userPickedPeriod = b.getBoolean("userPickedPeriod", false);
            formatIdx = b.getInt("formatIdx", 0);
            includeMedia = b.getBoolean("includeMedia", true);
        }

        workDir = new File(getCacheDir(), "chat_export_tmp");
        buildUi();
        handleIntent(getIntent());
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putLong("fromMs", fromMs);
        out.putLong("toMs", toMs);
        out.putBoolean("userPickedPeriod", userPickedPeriod);
        out.putInt("formatIdx", formatIdx);
        out.putBoolean("includeMedia", includeMedia);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        clearDir(workDir);
    }

    void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(16), dp(12), dp(8), dp(8));
        head.addView(mkTv("Экспорт чата", 20, TXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView bClose = mkTv("✕", 22, SUB, false);
        bClose.setPadding(dp(12), dp(4), dp(12), dp(4));
        bClose.setOnClickListener(v -> finish());
        head.addView(bClose);
        root.addView(head);

        ScrollView sv = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(4), dp(16), dp(24));

        Button bPick = new Button(this);
        bPick.setText("Выбрать .zip или .txt экспорта WhatsApp");
        bPick.setOnClickListener(v -> pickFile());
        body.addView(bPick);

        tvInfo = mkTv("Ожидание файла…", 14, TXT, true);
        tvInfo.setPadding(0, dp(12), 0, dp(4));
        body.addView(tvInfo);

        tvStats = mkTv("", 13, ACC, false);
        tvStats.setPadding(0, 0, 0, dp(12));
        body.addView(tvStats);

        // Быстрые периоды
        body.addView(mkTv("Период:", 14, TXT, true));
        LinearLayout presets = new LinearLayout(this);
        presets.setPadding(0, dp(6), 0, dp(8));
        String[] pNames = {"Всё время", "7 дней", "30 дней", "Год"};
        int[] pDays = {0, 7, 30, 365};
        for (int i = 0; i < pNames.length; i++) {
            final int days = pDays[i];
            TextView chip = mkTv(pNames[i], 13, TXT, false);
            GradientDrawable g = new GradientDrawable();
            g.setColor(CARD);
            g.setCornerRadius(dp(14));
            chip.setBackground(g);
            chip.setPadding(dp(10), dp(6), dp(10), dp(6));
            chip.setOnClickListener(v -> applyPresetDays(days));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            presets.addView(chip, lp);
        }
        body.addView(presets);

        // Даты С и По
        LinearLayout dateRow = new LinearLayout(this);
        tvFrom = mkTv("С: начало", 14, TXT, false);
        tvTo = mkTv("По: конец", 14, TXT, false);
        for (TextView t : new TextView[]{tvFrom, tvTo}) {
            GradientDrawable g = new GradientDrawable();
            g.setColor(CARD);
            g.setCornerRadius(dp(10));
            t.setBackground(g);
            t.setPadding(dp(12), dp(10), dp(12), dp(10));
            t.setGravity(Gravity.CENTER);
        }
        tvFrom.setOnClickListener(v -> pickDate(true));
        tvTo.setOnClickListener(v -> pickDate(false));
        LinearLayout.LayoutParams d1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        d1.rightMargin = dp(8);
        dateRow.addView(tvFrom, d1);
        dateRow.addView(tvTo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(dateRow);

        // Фото
        swMedia = new Switch(this);
        swMedia.setText("Включить фото и медиафайлы");
        swMedia.setTextColor(TXT);
        swMedia.setChecked(includeMedia);
        swMedia.setPadding(0, dp(16), 0, dp(12));
        swMedia.setOnCheckedChangeListener((b, on) -> {
            includeMedia = on;
            updateStats();
        });
        body.addView(swMedia);

        // Формат
        body.addView(mkTv("Формат сохранения:", 14, TXT, true));
        RadioGroup rg = new RadioGroup(this);
        String[] fmts = {
                "HTML (открывается в браузере, фото внутри файла)",
                "PDF (удобно для печати и пересылки)",
                "TXT (текст, либо ZIP с папкой media при фото)"
        };
        for (int i = 0; i < fmts.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setId(View.generateViewId());
            rb.setText(fmts[i]);
            rb.setTextColor(TXT);
            rg.addView(rb);
            formatButtons[i] = rb;
        }
        rg.check(formatButtons[Math.min(Math.max(formatIdx, 0), 2)].getId());
        rg.setOnCheckedChangeListener((group, checkedId) -> {
            for (int i = 0; i < formatButtons.length; i++) {
                if (formatButtons[i].getId() == checkedId) {
                    formatIdx = i;
                    break;
                }
            }
        });
        body.addView(rg);

        bExport = new Button(this);
        bExport.setText("Сохранить в Загрузки/WaSpy");
        bExport.setEnabled(false);
        bExport.setOnClickListener(v -> runExport());
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = dp(16);
        body.addView(bExport, elp);

        bShareLast = new Button(this);
        bShareLast.setText("Поделиться готовым файлом");
        bShareLast.setVisibility(View.GONE);
        bShareLast.setOnClickListener(v -> {
            if (lastExported != null && lastExported.exists()) {
                ShareProvider.shareFile(this, lastExported);
            }
        });
        body.addView(bShareLast);

        bOpenFolder = new Button(this);
        bOpenFolder.setText("Открыть папку");
        bOpenFolder.setVisibility(View.GONE);
        bOpenFolder.setOnClickListener(v -> openExportFolder());
        body.addView(bOpenFolder);

        tvStatus = mkTv("", 13, SUB, false);
        tvStatus.setPadding(0, dp(10), 0, 0);
        body.addView(tvStatus);

        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    void openExportFolder() {
        File dl = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "WaSpy");
        if (!dl.exists()) dl.mkdirs();
        try {
            Uri uri = DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents", "primary:Download/WaSpy");
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "vnd.android.document/directory");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return;
        } catch (Exception ignored) {
        }
        try {
            startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));
        } catch (Exception e) {
            Toast.makeText(this, "Папка: Downloads/WaSpy", Toast.LENGTH_LONG).show();
        }
    }

    void pickFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, REQ_PICK);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_PICK && res == RESULT_OK && data != null && data.getData() != null) {
            userPickedPeriod = false;
            ArrayList<Uri> uris = new ArrayList<>();
            uris.add(data.getData());
            loadUris(uris);
        }
    }

    void handleIntent(Intent intent) {
        if (intent == null) return;
        String act = intent.getAction();
        ArrayList<Uri> uris = new ArrayList<>();
        if (Intent.ACTION_SEND.equals(act)) {
            Uri u = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) uris.add(u);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(act)) {
            ArrayList<Uri> list = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (list != null) uris.addAll(list);
        }
        if (!uris.isEmpty()) {
            loadUris(uris);
        } else {
            tvInfo.setText("Выберите файл экспорта WhatsApp (.zip или .txt), либо отправьте чат из WhatsApp через «Поделиться → WaSpy».");
        }
    }

    static boolean isZipFile(File f) {
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] h = new byte[4];
            return fis.read(h) == 4 && h[0] == 0x50 && h[1] == 0x4B;
        } catch (Exception e) {
            return false;
        }
    }

    void loadUris(final ArrayList<Uri> uris) {
        tvInfo.setText("Чтение архива WhatsApp…");
        bExport.setEnabled(false);
        bShareLast.setVisibility(View.GONE);
        bOpenFolder.setVisibility(View.GONE);
        new Thread(() -> {
            try {
                clearDir(workDir);
                workDir.mkdirs();
                allMsgs.clear();
                mediaFiles.clear();
                File chatTxt = null;
                int fileIdx = 0;

                for (Uri u : uris) {
                    String name = queryDisplayName(u);
                    String mime = getContentResolver().getType(u);
                    if (name == null || name.trim().isEmpty()) {
                        name = "file_" + (++fileIdx);
                    }
                    File raw = new File(workDir, "raw_" + (++fileIdx) + "_" + name.replace('/', '_'));
                    try (InputStream is = getContentResolver().openInputStream(u);
                         FileOutputStream fos = new FileOutputStream(raw)) {
                        if (is == null) continue;
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = is.read(buf)) > 0) fos.write(buf, 0, n);
                    }

                    String low = name.toLowerCase(Locale.ROOT);
                    if (low.endsWith(".zip") || "application/zip".equals(mime) || isZipFile(raw)) {
                        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(raw))) {
                            ZipEntry ze;
                            byte[] buf = new byte[16384];
                            while ((ze = zis.getNextEntry()) != null) {
                                if (ze.isDirectory()) continue;
                                String en = new File(ze.getName()).getName();
                                File out = new File(workDir, en);
                                try (FileOutputStream fos = new FileOutputStream(out)) {
                                    int n;
                                    while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
                                }
                                if (en.toLowerCase(Locale.ROOT).endsWith(".txt")) {
                                    chatTxt = out;
                                    chatTitle = cleanTitle(en);
                                } else {
                                    mediaFiles.put(en.toLowerCase(Locale.ROOT), out);
                                }
                            }
                        }
                        raw.delete();
                    } else if (low.endsWith(".txt") || (mime != null && mime.startsWith("text/"))) {
                        chatTxt = raw;
                        chatTitle = cleanTitle(name);
                    } else {
                        mediaFiles.put(low, raw);
                    }
                }

                if (chatTxt == null) {
                    h.post(() -> tvInfo.setText("Не найден текстовый файл чата (.txt) внутри выбранного файла."));
                    return;
                }
                parseChatFile(chatTxt);
                h.post(() -> {
                    if (allMsgs.isEmpty()) {
                        tvInfo.setText("Не удалось распознать сообщения в файле.");
                        return;
                    }
                    if (!userPickedPeriod) {
                        fromMs = allMsgs.get(0).time;
                        toMs = allMsgs.get(allMsgs.size() - 1).time;
                    }
                    tvInfo.setText(chatTitle + " · всего " + allMsgs.size() + " сообщ., медиафайлов: " + mediaFiles.size());
                    updateDateLabels();
                    updateStats();
                    bExport.setEnabled(true);
                });
            } catch (Exception e) {
                h.post(() -> tvInfo.setText("Ошибка чтения: " + e.getMessage()));
            }
        }).start();
    }

    String queryDisplayName(Uri u) {
        Cursor c = null;
        try {
            c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String n = c.getString(idx);
                    if (n != null && !n.trim().isEmpty()) return n.trim();
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        String s = u.getLastPathSegment();
        if (s == null) return null;
        int sl = Math.max(s.lastIndexOf('/'), s.lastIndexOf(':'));
        return sl >= 0 ? s.substring(sl + 1) : s;
    }

    static String cleanTitle(String fn) {
        String s = fn.replace(".txt", "").replace("Чат WhatsApp с ", "").replace("WhatsApp Chat with ", "").trim();
        return s.isEmpty() || "_chat".equals(s) ? "Чат WhatsApp" : s;
    }

    void parseChatFile(File f) throws Exception {
        try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            ChatMsg cur = null;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("\uFEFF")) line = line.substring(1);
                Matcher m = LINE_P.matcher(line);
                if (m.matches()) {
                    long t = parseDateTime(m.group(1), m.group(2));
                    if (t > 0) {
                        String rest = m.group(3);
                        ChatMsg msg = new ChatMsg();
                        msg.time = t;
                        int colon = rest.indexOf(": ");
                        if (colon > 0 && colon < 60) {
                            msg.sender = rest.substring(0, colon).trim();
                            msg.text = rest.substring(colon + 2);
                        } else {
                            msg.sender = "";
                            msg.text = rest;
                        }
                        msg.mediaName = findMediaRef(msg.text);
                        allMsgs.add(msg);
                        cur = msg;
                        continue;
                    }
                }
                if (cur != null) {
                    cur.text = cur.text + "\n" + line;
                    if (cur.mediaName == null) cur.mediaName = findMediaRef(line);
                }
            }
        }
    }

    String findMediaRef(String s) {
        if (s == null) return null;
        Matcher m = MEDIA_P.matcher(s);
        while (m.find()) {
            String cand = m.group(1).trim();
            if (mediaFiles.containsKey(cand.toLowerCase(Locale.ROOT))) return cand;
        }
        return null;
    }

    static long parseDateTime(String d, String t) {
        String norm = d.replace('/', '.') + " " + t.trim();
        String[] fmts = {
                "dd.MM.yyyy HH:mm", "dd.MM.yy HH:mm", "dd.MM.yyyy HH:mm:ss",
                "M.d.yy h:mm a", "dd.MM.yyyy h:mm a", "MM.dd.yyyy HH:mm"
        };
        for (String p : fmts) {
            try {
                SimpleDateFormat sdf = new SimpleDateFormat(p, Locale.US);
                sdf.setLenient(false);
                Date dt = sdf.parse(norm);
                if (dt != null) return dt.getTime();
            } catch (Exception ignored) {
            }
        }
        return -1L;
    }

    static long endOfTodayMs() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 23);
        c.set(Calendar.MINUTE, 59);
        c.set(Calendar.SECOND, 59);
        c.set(Calendar.MILLISECOND, 999);
        return c.getTimeInMillis();
    }

    static long startOfTodayMs() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    void applyPresetDays(int days) {
        if (allMsgs.isEmpty()) return;
        userPickedPeriod = true;
        if (days <= 0) {
            fromMs = allMsgs.get(0).time;
            toMs = allMsgs.get(allMsgs.size() - 1).time;
        } else {
            toMs = endOfTodayMs();
            fromMs = toMs - days * 86400000L;
        }
        updateDateLabels();
        updateStats();
    }

    void pickDate(final boolean isFrom) {
        Calendar c = Calendar.getInstance();
        long cur = isFrom ? fromMs : toMs;
        if (cur > 0 && cur < Long.MAX_VALUE) c.setTimeInMillis(cur);
        DatePickerDialog dlg = new DatePickerDialog(this, (view, y, m, d) -> {
            Calendar sel = Calendar.getInstance();
            sel.set(y, m, d, isFrom ? 0 : 23, isFrom ? 0 : 59, isFrom ? 0 : 59);
            sel.set(Calendar.MILLISECOND, isFrom ? 0 : 999);
            userPickedPeriod = true;
            if (isFrom) fromMs = sel.getTimeInMillis();
            else toMs = sel.getTimeInMillis();
            updateDateLabels();
            updateStats();
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));

        dlg.setButton(DialogInterface.BUTTON_NEUTRAL, "Сегодня", (dialog, which) -> {
            userPickedPeriod = true;
            if (isFrom) fromMs = startOfTodayMs();
            else toMs = endOfTodayMs();
            updateDateLabels();
            updateStats();
        });
        dlg.show();
    }

    void updateDateLabels() {
        SimpleDateFormat sdf = new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());
        tvFrom.setText("С: " + sdf.format(new Date(fromMs)));
        tvTo.setText("По: " + sdf.format(new Date(toMs)));
    }

    ArrayList<ChatMsg> filtered() {
        ArrayList<ChatMsg> out = new ArrayList<>();
        for (ChatMsg m : allMsgs) {
            if (m.time >= fromMs && m.time <= toMs) out.add(m);
        }
        return out;
    }

    void updateStats() {
        ArrayList<ChatMsg> f = filtered();
        int photos = 0;
        for (ChatMsg m : f) {
            if (m.mediaName != null && isImage(m.mediaName)) photos++;
        }
        tvStats.setText("Попадёт в экспорт: " + f.size() + " сообщ." + (includeMedia ? " (фото: " + photos + ")" : " (без фото)"));
    }

    static boolean isImage(String n) {
        String l = n.toLowerCase(Locale.ROOT);
        return l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".png") || l.endsWith(".webp");
    }

    void runExport() {
        final ArrayList<ChatMsg> msgs = filtered();
        if (msgs.isEmpty()) {
            Toast.makeText(this, "За выбранный период сообщений нет", Toast.LENGTH_SHORT).show();
            return;
        }
        bExport.setEnabled(false);
        tvStatus.setText("Формирование файла…");
        new Thread(() -> {
            try {
                File dl = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "WaSpy");
                if (!dl.exists()) dl.mkdirs();
                String stamp = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
                String safeName = chatTitle.replaceAll("[^\\p{L}\\p{N}_\\- ]", "").trim();
                if (safeName.isEmpty()) safeName = "chat";
                File out;
                if (formatIdx == 0) {
                    out = new File(dl, safeName + "_" + stamp + ".html");
                    exportHtml(msgs, out);
                } else if (formatIdx == 1) {
                    out = new File(dl, safeName + "_" + stamp + ".pdf");
                    exportPdf(msgs, out);
                } else {
                    if (includeMedia && !mediaFiles.isEmpty()) {
                        out = new File(dl, safeName + "_" + stamp + ".zip");
                        exportTxtZip(msgs, out);
                    } else {
                        out = new File(dl, safeName + "_" + stamp + ".txt");
                        exportTxt(msgs, out);
                    }
                }
                lastExported = out;
                h.post(() -> {
                    bExport.setEnabled(true);
                    bShareLast.setVisibility(View.VISIBLE);
                    bOpenFolder.setVisibility(View.VISIBLE);
                    tvStatus.setText("Сохранено: Downloads/WaSpy/" + out.getName());
                    Toast.makeText(this, "Готово!", Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                h.post(() -> {
                    bExport.setEnabled(true);
                    tvStatus.setText("Ошибка экспорта: " + e.getMessage());
                });
            }
        }).start();
    }

    void exportTxt(ArrayList<ChatMsg> msgs, File out) throws Exception {
        SimpleDateFormat sdf = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault());
        try (OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(out), StandardCharsets.UTF_8)) {
            for (ChatMsg m : msgs) {
                w.write("[" + sdf.format(new Date(m.time)) + "] ");
                if (!m.sender.isEmpty()) w.write(m.sender + ": ");
                w.write(m.text + "\n");
            }
        }
    }

    void exportTxtZip(ArrayList<ChatMsg> msgs, File out) throws Exception {
        File tmpTxt = new File(workDir, "chat_filtered.txt");
        exportTxt(msgs, tmpTxt);
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(out))) {
            addZipFile(zos, tmpTxt, "chat.txt");
            for (ChatMsg m : msgs) {
                if (m.mediaName != null) {
                    File mf = mediaFiles.get(m.mediaName.toLowerCase(Locale.ROOT));
                    if (mf != null && mf.exists()) addZipFile(zos, mf, "media/" + mf.getName());
                }
            }
        }
    }

    void addZipFile(ZipOutputStream zos, File f, String entryName) throws Exception {
        zos.putNextEntry(new ZipEntry(entryName));
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = fis.read(buf)) > 0) zos.write(buf, 0, n);
        }
        zos.closeEntry();
    }

    void exportHtml(ArrayList<ChatMsg> msgs, File out) throws Exception {
        SimpleDateFormat sdf = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault());
        try (OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(out), StandardCharsets.UTF_8)) {
            w.write("<!DOCTYPE html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>");
            w.write("<title>" + esc(chatTitle) + "</title>");
            w.write("<style>body{background:#111;color:#eee;font-family:sans-serif;max-width:720px;margin:0 auto;padding:12px}");
            w.write(".m{background:#1e1e20;border-radius:10px;padding:10px 12px;margin:8px 0}.s{color:#25D366;font-weight:700;font-size:13px}");
            w.write(".t{white-space:pre-wrap;margin:4px 0;font-size:15px}.d{color:#9a9a9a;font-size:11px;text-align:right}");
            w.write("img{max-width:100%;max-height:360px;border-radius:8px;margin-top:6px}</style></head><body>");
            w.write("<h2>" + esc(chatTitle) + "</h2>");
            for (ChatMsg m : msgs) {
                w.write("<div class='m'>");
                if (!m.sender.isEmpty()) w.write("<div class='s'>" + esc(m.sender) + "</div>");
                w.write("<div class='t'>" + esc(m.text) + "</div>");
                if (includeMedia && m.mediaName != null && isImage(m.mediaName)) {
                    File mf = mediaFiles.get(m.mediaName.toLowerCase(Locale.ROOT));
                    if (mf != null && mf.exists()) {
                        String b64 = imgToBase64(mf, 1200);
                        if (b64 != null) w.write("<img src='data:image/jpeg;base64," + b64 + "'/>");
                    }
                }
                w.write("<div class='d'>" + sdf.format(new Date(m.time)) + "</div></div>\n");
            }
            w.write("</body></html>");
        }
    }

    void exportPdf(ArrayList<ChatMsg> msgs, File out) throws Exception {
        int pageW = 595, pageH = 842, pad = 32, contentW = pageW - pad * 2;
        PdfDocument doc = new PdfDocument();
        SimpleDateFormat sdf = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault());

        TextPaint pHead = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        pHead.setColor(0xFF1B5E20);
        pHead.setTextSize(10f);
        pHead.setTypeface(Typeface.DEFAULT_BOLD);

        TextPaint pBody = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        pBody.setColor(Color.BLACK);
        pBody.setTextSize(11f);

        Paint pImg = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        int pageNum = 1;
        PdfDocument.Page page = doc.startPage(new PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create());
        Canvas canvas = page.getCanvas();
        float y = pad;

        for (ChatMsg m : msgs) {
            String header = (m.sender.isEmpty() ? "" : m.sender + " · ") + sdf.format(new Date(m.time));
            StaticLayout sl = StaticLayout.Builder.obtain(m.text, 0, m.text.length(), pBody, contentW)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
            Bitmap bm = null;
            float drawW = 0f, drawH = 0f;
            if (includeMedia && m.mediaName != null && isImage(m.mediaName)) {
                File mf = mediaFiles.get(m.mediaName.toLowerCase(Locale.ROOT));
                if (mf != null && mf.exists()) {
                    bm = decodeForPdf(mf, 900);
                    if (bm != null) {
                        float maxW = contentW;
                        float maxH = 440f;
                        float sc = Math.min(maxW / bm.getWidth(), maxH / bm.getHeight());
                        if (sc > 1f) sc = 1f;
                        drawW = bm.getWidth() * sc;
                        drawH = bm.getHeight() * sc;
                    }
                }
            }
            float blockH = 16 + sl.getHeight() + (bm != null ? drawH + 8 : 0) + 12;
            if (y + blockH > pageH - pad && y > pad) {
                doc.finishPage(page);
                page = doc.startPage(new PdfDocument.PageInfo.Builder(pageW, pageH, ++pageNum).create());
                canvas = page.getCanvas();
                y = pad;
            }
            canvas.drawText(header, pad, y + 10, pHead);
            y += 14;
            canvas.save();
            canvas.translate(pad, y);
            sl.draw(canvas);
            canvas.restore();
            y += sl.getHeight() + 4;
            if (bm != null) {
                RectF dst = new RectF(pad, y, pad + drawW, y + drawH);
                canvas.drawBitmap(bm, null, dst, pImg);
                y += drawH + 6;
                bm.recycle();
            }
            y += 8;
        }
        doc.finishPage(page);
        try (FileOutputStream fos = new FileOutputStream(out)) {
            doc.writeTo(fos);
        }
        doc.close();
    }

    static Bitmap decodeForPdf(File f, int maxSide) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            int ss = 1;
            while (o.outWidth / (ss * 2) >= maxSide || o.outHeight / (ss * 2) >= maxSide) ss *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = ss;
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap raw = BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            if (raw == null) return null;
            int w = raw.getWidth(), h = raw.getHeight();
            if (w <= maxSide && h <= maxSide) return raw;
            float sc = Math.min((float) maxSide / w, (float) maxSide / h);
            Bitmap scaled = Bitmap.createScaledBitmap(raw, Math.max(1, (int) (w * sc)), Math.max(1, (int) (h * sc)), true);
            raw.recycle();
            return scaled;
        } catch (Throwable t) {
            return null;
        }
    }

    static Bitmap decodeScaled(File f, int maxSide) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            int ss = 1;
            while (o.outWidth / (ss * 2) >= maxSide || o.outHeight / (ss * 2) >= maxSide) ss *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = ss;
            Bitmap raw = BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            if (raw == null) return null;
            int w = raw.getWidth(), h = raw.getHeight();
            if (w <= maxSide && h <= maxSide) return raw;
            float sc = Math.min((float) maxSide / w, (float) maxSide / h);
            Bitmap scaled = Bitmap.createScaledBitmap(raw, Math.max(1, (int) (w * sc)), Math.max(1, (int) (h * sc)), true);
            raw.recycle();
            return scaled;
        } catch (Throwable t) {
            return null;
        }
    }

    static String imgToBase64(File f, int maxSide) {
        Bitmap bm = decodeScaled(f, maxSide);
        if (bm == null) return null;
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bm.compress(Bitmap.CompressFormat.JPEG, 80, bos);
        bm.recycle();
        return Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
    }

    static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static void clearDir(File d) {
        if (d == null || !d.exists()) return;
        File[] fs = d.listFiles();
        if (fs != null) {
            for (File f : fs) {
                if (f.isDirectory()) clearDir(f);
                else f.delete();
            }
        }
    }
}
