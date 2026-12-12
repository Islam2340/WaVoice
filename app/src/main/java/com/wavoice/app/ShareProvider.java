package com.wavoice.app;

import android.content.ClipData;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.webkit.MimeTypeMap;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

public class ShareProvider extends ContentProvider {

    static Uri uriFor(Context c, File f) {
        String enc = Base64.encodeToString(
                f.getAbsolutePath().getBytes(StandardCharsets.UTF_8),
                Base64.URL_SAFE | Base64.NO_WRAP);
        return new Uri.Builder()
                .scheme("content")
                .authority(c.getPackageName() + ".share")
                .appendPath(enc)
                .appendPath(f.getName())
                .build();
    }

    static String mimeOf(String name) {
        String l = name.toLowerCase(Locale.ROOT);
        int dot = l.lastIndexOf('.');
        String ext = dot >= 0 ? l.substring(dot + 1) : "";
        switch (ext) {
            case "opus":
            case "ogg":
            case "oga":
                return "audio/ogg";
            case "m4a":
                return "audio/mp4";
            case "mp3":
                return "audio/mpeg";
            case "aac":
                return "audio/aac";
            case "amr":
                return "audio/amr";
            case "wav":
                return "audio/wav";
            case "mp4":
                return "video/mp4";
            case "3gp":
                return "video/3gpp";
            case "mkv":
                return "video/x-matroska";
            case "mov":
                return "video/quicktime";
            case "webm":
                return "video/webm";
            case "avi":
                return "video/x-msvideo";
            case "jpg":
            case "jpeg":
                return "image/jpeg";
            case "png":
                return "image/png";
            case "webp":
                return "image/webp";
            case "gif":
                return "image/gif";
            default:
                String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                return m != null ? m : "application/octet-stream";
        }
    }

    static void shareFile(Context ctx, File f) {
        try {
            if (!f.isFile()) {
                Toast.makeText(ctx, "Файл не найден", Toast.LENGTH_SHORT).show();
                return;
            }
            Uri uri = uriFor(ctx, f);
            String mime = mimeOf(f.getName());
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType(mime);
            i.putExtra(Intent.EXTRA_STREAM, uri);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.setClipData(ClipData.newRawUri(f.getName(), uri));
            ctx.startActivity(Intent.createChooser(i, "Поделиться"));
        } catch (Exception e) {
            Toast.makeText(ctx, "Не удалось поделиться", Toast.LENGTH_SHORT).show();
        }
    }

    static String saveToDownloads(Context ctx, File src) {
        try {
            if (!src.isFile()) return "Файл не найден";
            File dir = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS), "WaVoice");
            dir.mkdirs();
            File dst = new File(dir, src.getName());
            if (dst.exists()) return "Уже сохранено: Загрузки/WaVoice";
            InputStream in = new FileInputStream(src);
            OutputStream out = new FileOutputStream(dst);
            try {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            } finally {
                in.close();
                out.close();
            }
            MediaScannerConnection.scanFile(ctx.getApplicationContext(),
                    new String[]{dst.getPath()}, null, null);
            return "Сохранено: Загрузки/WaVoice";
        } catch (Exception e) {
            return "Не удалось сохранить";
        }
    }

    private File resolve(Uri uri) {
        try {
            List<String> segs = uri.getPathSegments();
            if (segs == null || segs.isEmpty()) return null;
            byte[] raw = Base64.decode(segs.get(0), Base64.URL_SAFE | Base64.NO_WRAP);
            String path = new String(raw, StandardCharsets.UTF_8);
            File f = new File(path);
            String root = Environment.getExternalStorageDirectory().getCanonicalPath();
            String cf = f.getCanonicalPath();
            if (!cf.startsWith(root + File.separator) || !f.isFile()) return null;
            return f;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String sel, String[] selArgs, String sort) {
        File f = resolve(uri);
        if (f == null) return null;
        if (projection == null) {
            projection = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        }
        String[] cols = new String[projection.length];
        Object[] vals = new Object[projection.length];
        int n = 0;
        for (String col : projection) {
            if (OpenableColumns.DISPLAY_NAME.equals(col)) {
                cols[n] = OpenableColumns.DISPLAY_NAME;
                vals[n++] = f.getName();
            } else if (OpenableColumns.SIZE.equals(col)) {
                cols[n] = OpenableColumns.SIZE;
                vals[n++] = f.length();
            }
        }
        String[] fc = new String[n];
        Object[] fv = new Object[n];
        System.arraycopy(cols, 0, fc, 0, n);
        System.arraycopy(vals, 0, fv, 0, n);
        MatrixCursor mc = new MatrixCursor(fc, 1);
        mc.addRow(fv);
        return mc;
    }

    @Override
    public String getType(Uri uri) {
        File f = resolve(uri);
        return f == null ? "application/octet-stream" : mimeOf(f.getName());
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode != null && !mode.equals("r")) {
            throw new SecurityException("Read-only provider");
        }
        File f = resolve(uri);
        if (f == null) throw new FileNotFoundException("Not found: " + uri);
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }
}
