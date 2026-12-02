package com.bakir.makhzan;

import android.app.Activity;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.View;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceRequest;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

/**
 * المخزن — تطبيق أندرويد.
 * غلاف WebView يعرض الواجهة المشتركة (assets/index.html) مع جسر "AndroidBridge":
 *  - loadDb/saveDb : حفظ البيانات في ملف داخلي خاص بالتطبيق (+ نسخة احتياطية يومية)
 *  - saveFile      : تصدير ملف إلى التنزيلات/Makhzan (ومشاركته اختيارياً)
 */
public class MainActivity extends Activity {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final int REQ_FILE = 1001;
    private static final int KEEP_BACKUPS = 14;

    private final Object dbLock = new Object();
    private WebView web;
    private ValueCallback<Uri[]> fileCallback;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        w.setStatusBarColor(0xFF0F766E);

        web = new WebView(this);
        setContentView(web);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        // الصفحة تُحمَّل من assets (لا يتأثر بهذا الإعداد)؛ نمنع أي وصول آخر للملفات
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setTextZoom(100);

        web.addJavascriptInterface(new Bridge(), "AndroidBridge");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                // لا ننتقل خارج الواجهة المحلية أبداً
                return !request.getUrl().toString().startsWith("file:///android_asset/");
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                try {
                    Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    startActivityForResult(Intent.createChooser(i, "اختر ملف النسخة الاحتياطية"), REQ_FILE);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });

        web.loadUrl("file:///android_asset/index.html");
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_FILE || fileCallback == null) return;
        Uri[] result = null;
        if (resultCode == RESULT_OK && data != null && data.getData() != null) {
            result = new Uri[] { data.getData() };
        }
        fileCallback.onReceiveValue(result);
        fileCallback = null;
    }

    @Override
    public void onBackPressed() {
        // نسأل الواجهة أولاً: هل أغلقت نافذة منبثقة؟
        web.evaluateJavascript("(window.__onBack && window.__onBack()) ? '1' : '0'", new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String value) {
                if (value != null && value.contains("1")) return;
                if (web.canGoBack()) web.goBack();
                else finish();
            }
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        // يضمن تفريغ الحفظ المؤجّل في الواجهة قبل أن يُقتل التطبيق
        if (web != null) web.evaluateJavascript("window.Platform && Platform.flush && Platform.flush()", null);
    }

    /* ---------------- الجسر ---------------- */
    private File dbFile() { return new File(getFilesDir(), "data.json"); }

    private static String readAll(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), UTF8);
        } finally {
            in.close();
        }
    }

    private static void copy(File from, File to) throws IOException {
        InputStream in = new FileInputStream(from);
        try {
            OutputStream out = new FileOutputStream(to);
            try {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
    }

    /** أول كتابة في اليوم تنسخ الحالة السابقة إلى files/backups (آخر 14 يوماً). */
    private void dailyBackup(File current) {
        try {
            if (!current.exists() || current.length() == 0) return;
            File dir = new File(getFilesDir(), "backups");
            if (!dir.exists() && !dir.mkdirs()) return;
            String day = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
            File dst = new File(dir, "data-" + day + ".json");
            if (dst.exists()) return;
            copy(current, dst);
            File[] all = dir.listFiles();
            if (all == null) return;
            Arrays.sort(all);
            for (int i = 0; i < all.length - KEEP_BACKUPS; i++) all[i].delete();
        } catch (IOException ignored) {
            // النسخة الاحتياطية ثانوية: لا تُفشل الحفظ الأساسي
        }
    }

    private static String safeName(String name) {
        String n = name == null ? "" : name.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1).replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (n.length() == 0 || n.equals(".") || n.equals("..")) {
            n = "export-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        }
        return n;
    }

    private class Bridge {
        @JavascriptInterface
        public String loadDb() {
            synchronized (dbLock) {
                File f = dbFile();
                if (!f.exists()) return "";
                try {
                    return readAll(f);
                } catch (IOException e) {
                    throw new RuntimeException("تعذّر قراءة ملف البيانات: " + e.getMessage());
                }
            }
        }

        @JavascriptInterface
        public boolean saveDb(String json) {
            if (json == null || json.length() == 0) return false;
            synchronized (dbLock) {
                File f = dbFile();
                File tmp = new File(getFilesDir(), "data.json.tmp");
                try {
                    dailyBackup(f);
                    OutputStream out = new FileOutputStream(tmp);
                    try {
                        out.write(json.getBytes(UTF8));
                        out.flush();
                        ((FileOutputStream) out).getFD().sync();
                    } finally {
                        out.close();
                    }
                    return tmp.renameTo(f); // استبدال ذرّي على نفس القرص
                } catch (IOException e) {
                    tmp.delete();
                    return false;
                }
            }
        }

        @JavascriptInterface
        public String saveFile(String name, String mime, String text, boolean share) {
            String fileName = safeName(name);
            try {
                ContentResolver r = getContentResolver();
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
                v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Makhzan");
                final Uri uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) throw new IOException("MediaStore");
                OutputStream out = r.openOutputStream(uri);
                try {
                    out.write(text.getBytes(UTF8));
                } finally {
                    out.close();
                }
                if (share) {
                    final String type = mime;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Intent i = new Intent(Intent.ACTION_SEND);
                            i.setType(type);
                            i.putExtra(Intent.EXTRA_STREAM, uri);
                            i.setClipData(ClipData.newRawUri("", uri));
                            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            startActivity(Intent.createChooser(i, "مشاركة النسخة الاحتياطية"));
                        }
                    });
                }
                return "تم الحفظ في: التنزيلات/Makhzan/" + fileName;
            } catch (final Exception e) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(MainActivity.this, "تعذّر الحفظ: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                });
                throw new RuntimeException("تعذّر حفظ الملف: " + e.getMessage());
            }
        }
    }
}
