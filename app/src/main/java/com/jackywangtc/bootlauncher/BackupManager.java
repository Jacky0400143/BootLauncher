package com.jackywangtc.bootlauncher;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class BackupManager {
    public static final String LATEST_FILE_NAME = "bootlauncher_backup_latest.json";
    public static final String SNAPSHOT_PREFIX = "bootlauncher_backup_";
    private static final String REL_DIR_NAME = "BootLauncher";
    private static final String REL_PATH_WITH_SLASH = Environment.DIRECTORY_DOWNLOADS + "/" + REL_DIR_NAME + "/";
    private static final String REL_PATH_NO_SLASH = Environment.DIRECTORY_DOWNLOADS + "/" + REL_DIR_NAME;
    private static final long AUTO_BACKUP_DEBOUNCE_MS = 2000L;
    private static final int MAX_BACKUP_BYTES = 1024 * 1024; // 1 MB 上限避免誤選大檔

    public interface Callback {
        void onComplete(BackupResult result);
    }

    public interface ListCallback {
        void onLoaded(List<BackupFileItem> items, String error);
    }

    public interface PreviewCallback {
        void onLoaded(BackupPreview preview);
    }

    public static class BackupResult {
        public final boolean ok;
        public final String message;
        public final String path;
        public final String savedFileName;

        BackupResult(boolean ok, String message, String path, String savedFileName) {
            this.ok = ok;
            this.message = message;
            this.path = path;
            this.savedFileName = savedFileName;
        }
    }

    public static class BackupFileItem {
        public final String displayName;
        public final Uri uri;
        public final long lastModifiedMs;
        public final long sizeBytes;
        public final String sourceLabel;

        BackupFileItem(String displayName, Uri uri, long lastModifiedMs, long sizeBytes, String sourceLabel) {
            this.displayName = displayName;
            this.uri = uri;
            this.lastModifiedMs = lastModifiedMs;
            this.sizeBytes = sizeBytes;
            this.sourceLabel = sourceLabel;
        }
    }

    public static class BackupPreview {
        public boolean valid;
        public String error;
        public String rawJson;
        public String appVersion;
        public String exportedAt;
        public String trigger;
        public boolean autoRunEnabled;
        public int preDelaySec;
        public int countdownSec;
        public int bootWindowSec;
        public int stepCount;
        public int enabledStepCount;
        public final List<String> missingPackages = new ArrayList<>();
    }

    private static volatile BackupManager instance;

    private final Context appCtx;
    private final StepStore store;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private boolean pendingAutoBackup = false;
    private final Runnable autoBackupTask;

    public static BackupManager getInstance(Context context) {
        if (instance == null) {
            synchronized (BackupManager.class) {
                if (instance == null) {
                    instance = new BackupManager(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    private BackupManager(Context appCtx) {
        this.appCtx = appCtx;
        this.store = new StepStore(appCtx);
        // 移至建構子且在 this.store 賦值後才建立 lambda，符合 Java final 欄位初始化規則
        this.autoBackupTask = () -> {
            pendingAutoBackup = false;
            if (this.store.isAutoBackupEnabled()) {
                performBackupAsync("auto", false, null);
            }
        };
    }

    // 供 StepStore 在參數或步驟異動後通知
    static void onConfigChanged(Context context) {
        BackupManager mgr = getInstance(context);
        mgr.store.setBackupDirty(true);
        if (mgr.store.isAutoBackupEnabled()) {
            mgr.scheduleAutoBackup();
        }
    }

    public void scheduleAutoBackup() {
        if (!store.isAutoBackupEnabled()) return;
        pendingAutoBackup = true;
        mainHandler.removeCallbacks(autoBackupTask);
        mainHandler.postDelayed(autoBackupTask, AUTO_BACKUP_DEBOUNCE_MS);
    }

    // 離開頁面（onStop）時若有尚未寫入的防抖排程，立刻送出背景備份
    public void flushPendingAutoBackup() {
        if (!pendingAutoBackup) return;
        mainHandler.removeCallbacks(autoBackupTask);
        pendingAutoBackup = false;
        if (store.isAutoBackupEnabled()) {
            performBackupAsync("auto", false, null);
        }
    }

    // 若啟用自動備份且先前因記憶卡未掛載導致 dirty，於開機序列結束或進設定頁時補寫一次
    public void retryAutoBackupIfDirty(Callback cb) {
        if (!store.isAutoBackupEnabled() || !store.isBackupDirty()) {
            return;
        }
        performBackupAsync("auto_retry", false, cb);
    }

    public void performManualBackup(Callback cb) {
        mainHandler.removeCallbacks(autoBackupTask);
        pendingAutoBackup = false;
        performBackupAsync("manual", true, cb);
    }

    private void performBackupAsync(final String trigger, final boolean saveSnapshot, final Callback cb) {
        ioExecutor.execute(() -> {
            BackupResult res = executeBackupBlocking(trigger, saveSnapshot);
            long now = System.currentTimeMillis();
            store.recordBackupResult(res.ok, now, res.message, res.path);
            if (cb != null) {
                mainHandler.post(() -> cb.onComplete(res));
            }
        });
    }

    private BackupResult executeBackupBlocking(String trigger, boolean saveSnapshot) {
        String json;
        try {
            json = store.exportConfigJson(readAppVersion(), trigger);
        } catch (Throwable t) {
            Log.e(LauncherRunner.TAG, "Backup export JSON failed", t);
            return new BackupResult(false, "序列化設定失敗：" + t.getMessage(), "", "");
        }

        byte[] data = json.getBytes(StandardCharsets.UTF_8);
        String target = store.getBackupTarget();

        if (StepStore.TARGET_SAF_TREE.equals(target)) {
            return backupToSafTree(data, saveSnapshot, trigger);
        }
        return backupToInternalDownloads(data, saveSnapshot, trigger);
    }

    // ---------- 寫入 SAF 資料夾（記憶卡 / 自訂資料夾） ----------

    private BackupResult backupToSafTree(byte[] data, boolean saveSnapshot, String trigger) {
        String uriStr = store.getBackupTreeUri();
        if (uriStr == null || uriStr.isEmpty()) {
            return new BackupResult(false, "尚未選擇記憶卡或備份資料夾", "", "");
        }

        Uri treeUri = Uri.parse(uriStr);
        if (!hasPersistedWritePermission(treeUri)) {
            return new BackupResult(false, "資料夾讀寫權限已失效，請重新選擇位置", formatSafLabel(treeUri), "");
        }

        ContentResolver cr = appCtx.getContentResolver();
        String label = formatSafLabel(treeUri);
        try {
            String treeDocId = DocumentsContract.getTreeDocumentId(treeUri);
            Uri parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId);

            // 1. 覆寫或建立最新檔
            writeSafDocument(cr, treeUri, parentDocUri, LATEST_FILE_NAME, data);
            String primaryFile = LATEST_FILE_NAME;

            // 2. 手動備份另存時間戳記快照並清理舊檔
            if (saveSnapshot) {
                String snapName = buildSnapshotFileName();
                writeSafDocument(cr, treeUri, parentDocUri, snapName, data);
                pruneSafSnapshots(cr, treeUri, treeDocId, store.getBackupMaxHistory());
                primaryFile = snapName;
            }

            String prefix = "manual".equals(trigger) ? "手動備份完成" : "自動備份完成";
            Log.d(LauncherRunner.TAG, prefix + " (SAF): " + label + "/" + primaryFile);
            return new BackupResult(true, prefix, label, primaryFile);
        } catch (Throwable t) {
            Log.e(LauncherRunner.TAG, "Backup to SAF failed", t);
            return new BackupResult(false, "無法寫入記憶卡/資料夾（請確認是否已掛載）", label, "");
        }
    }

    private void writeSafDocument(
            ContentResolver cr,
            Uri treeUri,
            Uri parentDocUri,
            String displayName,
            byte[] data
    ) throws IOException {
        Uri existing = findSafChildUri(cr, treeUri, displayName);
        Uri targetUri = existing;
        if (targetUri == null) {
            targetUri = DocumentsContract.createDocument(cr, parentDocUri, "application/json", displayName);
            if (targetUri == null) {
                throw new IOException("無法建立檔案：" + displayName);
            }
        }
        try (OutputStream os = openOutputStreamTruncate(cr, targetUri)) {
            if (os == null) {
                throw new IOException("無法開啟輸出串流：" + displayName);
            }
            os.write(data);
            os.flush();
        }
    }

    private Uri findSafChildUri(ContentResolver cr, Uri treeUri, String targetName) {
        String treeDocId = DocumentsContract.getTreeDocumentId(treeUri);
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId);
        String[] projection = new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
        };
        try (Cursor c = cr.query(childrenUri, projection, null, null, null)) {
            if (c == null) return null;
            while (c.moveToNext()) {
                String docId = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) continue;
                if (targetName.equals(name)) {
                    return DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                }
            }
        } catch (Throwable t) {
            Log.w(LauncherRunner.TAG, "findSafChildUri error", t);
        }
        return null;
    }

    private void pruneSafSnapshots(ContentResolver cr, Uri treeUri, String treeDocId, int maxKeep) {
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId);
        String[] projection = new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
        };
        List<BackupFileItem> snaps = new ArrayList<>();
        try (Cursor c = cr.query(childrenUri, projection, null, null, null)) {
            if (c == null) return;
            while (c.moveToNext()) {
                String docId = c.getString(0);
                String name = c.getString(1);
                long modified = c.isNull(2) ? 0L : c.getLong(2);
                if (isSnapshotName(name)) {
                    Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                    snaps.add(new BackupFileItem(name, docUri, modified, 0L, ""));
                }
            }
        } catch (Throwable t) {
            return;
        }
        sortNewestFirst(snaps);
        for (int i = maxKeep; i < snaps.size(); i++) {
            try {
                DocumentsContract.deleteDocument(cr, snaps.get(i).uri);
            } catch (Throwable ignored) {
            }
        }
    }

    // ---------- 寫入內建儲存空間 Download/BootLauncher ----------

    private BackupResult backupToInternalDownloads(byte[] data, boolean saveSnapshot, String trigger) {
        String displayPath = "內建空間 / Download/" + REL_DIR_NAME;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                ContentResolver cr = appCtx.getContentResolver();
                writeMediaStoreDownload(cr, LATEST_FILE_NAME, data);
                String primaryFile = LATEST_FILE_NAME;

                if (saveSnapshot) {
                    String snapName = buildSnapshotFileName();
                    writeMediaStoreDownload(cr, snapName, data);
                    pruneMediaStoreSnapshots(cr, store.getBackupMaxHistory());
                    primaryFile = snapName;
                }

                String prefix = "manual".equals(trigger) ? "手動備份完成" : "自動備份完成";
                Log.d(LauncherRunner.TAG, prefix + " (MediaStore): " + displayPath + "/" + primaryFile);
                return new BackupResult(true, prefix, displayPath, primaryFile);
            } catch (Throwable t) {
                Log.e(LauncherRunner.TAG, "Backup to MediaStore failed", t);
                return new BackupResult(false, "內建空間寫入失敗：" + t.getMessage(), displayPath, "");
            }
        }

        // Android 8–9（API 26–28）相容路徑
        try {
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), REL_DIR_NAME);
            if (!dir.exists() && !dir.mkdirs()) {
                return new BackupResult(false, "無法建立 Download/BootLauncher 目錄（請確認儲存權限）", displayPath, "");
            }
            writeFile(new File(dir, LATEST_FILE_NAME), data);
            String primaryFile = LATEST_FILE_NAME;
            if (saveSnapshot) {
                String snapName = buildSnapshotFileName();
                writeFile(new File(dir, snapName), data);
                pruneLegacySnapshots(dir, store.getBackupMaxHistory());
                primaryFile = snapName;
            }
            String prefix = "manual".equals(trigger) ? "手動備份完成" : "自動備份完成";
            return new BackupResult(true, prefix, displayPath, primaryFile);
        } catch (Throwable t) {
            Log.e(LauncherRunner.TAG, "Backup to legacy Download failed", t);
            return new BackupResult(false, "內建空間寫入失敗（請確認儲存權限）", displayPath, "");
        }
    }

    private void writeMediaStoreDownload(ContentResolver cr, String displayName, byte[] data) throws IOException {
        Uri existing = findMediaStoreDownloadUri(cr, displayName);
        if (existing != null) {
            try (OutputStream os = openOutputStreamTruncate(cr, existing)) {
                if (os != null) {
                    os.write(data);
                    os.flush();
                    return;
                }
            } catch (SecurityException ignored) {
                // 若檔案由重裝前的舊 App 建立而無覆寫權限，改以新檔寫入
            }
        }

        ContentValues cv = new ContentValues();
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, displayName);
        cv.put(MediaStore.MediaColumns.MIME_TYPE, "application/json");
        cv.put(MediaStore.MediaColumns.RELATIVE_PATH, REL_PATH_WITH_SLASH);
        cv.put(MediaStore.MediaColumns.IS_PENDING, 1);

        Uri inserted = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
        if (inserted == null) {
            throw new IOException("MediaStore 無法建立：" + displayName);
        }
        try (OutputStream os = cr.openOutputStream(inserted, "w")) {
            if (os == null) {
                throw new IOException("無法開啟 MediaStore 串流：" + displayName);
            }
            os.write(data);
            os.flush();
        } catch (Throwable t) {
            try {
                cr.delete(inserted, null, null);
            } catch (Throwable ignored) {
            }
            throw (t instanceof IOException) ? (IOException) t : new IOException(t.getMessage(), t);
        }

        ContentValues done = new ContentValues();
        done.put(MediaStore.MediaColumns.IS_PENDING, 0);
        cr.update(inserted, done, null, null);
    }

    private Uri findMediaStoreDownloadUri(ContentResolver cr, String displayName) {
        String[] projection = new String[]{MediaStore.MediaColumns._ID};
        String selection = MediaStore.MediaColumns.DISPLAY_NAME + "=? AND ("
                + MediaStore.MediaColumns.RELATIVE_PATH + "=? OR "
                + MediaStore.MediaColumns.RELATIVE_PATH + "=?)";
        String[] args = new String[]{displayName, REL_PATH_WITH_SLASH, REL_PATH_NO_SLASH};
        try (Cursor c = cr.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, selection, args, null)) {
            if (c != null && c.moveToFirst()) {
                long id = c.getLong(0);
                return ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private void pruneMediaStoreSnapshots(ContentResolver cr, int maxKeep) {
        String[] projection = new String[]{
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATE_MODIFIED
        };
        String selection = MediaStore.MediaColumns.RELATIVE_PATH + "=? OR "
                + MediaStore.MediaColumns.RELATIVE_PATH + "=?";
        String[] args = new String[]{REL_PATH_WITH_SLASH, REL_PATH_NO_SLASH};
        List<BackupFileItem> snaps = new ArrayList<>();
        try (Cursor c = cr.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, selection, args, null)) {
            if (c == null) return;
            while (c.moveToNext()) {
                long id = c.getLong(0);
                String name = c.getString(1);
                long modSec = c.isNull(2) ? 0L : c.getLong(2);
                if (isSnapshotName(name)) {
                    Uri u = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id);
                    snaps.add(new BackupFileItem(name, u, modSec * 1000L, 0L, ""));
                }
            }
        } catch (Throwable t) {
            return;
        }
        sortNewestFirst(snaps);
        for (int i = maxKeep; i < snaps.size(); i++) {
            try {
                cr.delete(snaps.get(i).uri, null, null);
            } catch (Throwable ignored) {
            }
        }
    }

    private void pruneLegacySnapshots(File dir, int maxKeep) {
        File[] files = dir.listFiles();
        if (files == null) return;
        List<File> snaps = new ArrayList<>();
        for (File f : files) {
            if (f.isFile() && isSnapshotName(f.getName())) {
                snaps.add(f);
            }
        }
        Collections.sort(snaps, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (int i = maxKeep; i < snaps.size(); i++) {
            //noinspection ResultOfMethodCallIgnored
            snaps.get(i).delete();
        }
    }

    // ---------- 列出目前備份位置內的檔案 & 預覽還原 ----------

    public void listAvailableBackupsAsync(ListCallback cb) {
        ioExecutor.execute(() -> {
            List<BackupFileItem> items = new ArrayList<>();
            String err = null;
            try {
                if (StepStore.TARGET_SAF_TREE.equals(store.getBackupTarget())) {
                    String uriStr = store.getBackupTreeUri();
                    if (uriStr != null && !uriStr.isEmpty()) {
                        Uri treeUri = Uri.parse(uriStr);
                        if (hasPersistedWritePermission(treeUri)) {
                            String label = formatSafLabel(treeUri);
                            String treeDocId = DocumentsContract.getTreeDocumentId(treeUri);
                            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId);
                            String[] projection = new String[]{
                                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                                    DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                                    DocumentsContract.Document.COLUMN_SIZE,
                                    DocumentsContract.Document.COLUMN_MIME_TYPE
                            };
                            try (Cursor c = appCtx.getContentResolver().query(childrenUri, projection, null, null, null)) {
                                if (c != null) {
                                    while (c.moveToNext()) {
                                        String mime = c.getString(4);
                                        String name = c.getString(1);
                                        if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) continue;
                                        if (name != null && name.endsWith(".json")) {
                                            Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, c.getString(0));
                                            long mod = c.isNull(2) ? 0L : c.getLong(2);
                                            long size = c.isNull(3) ? 0L : c.getLong(3);
                                            items.add(new BackupFileItem(name, docUri, mod, size, label));
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    String[] projection = new String[]{
                            MediaStore.MediaColumns._ID,
                            MediaStore.MediaColumns.DISPLAY_NAME,
                            MediaStore.MediaColumns.DATE_MODIFIED,
                            MediaStore.MediaColumns.SIZE
                    };
                    String selection = MediaStore.MediaColumns.RELATIVE_PATH + "=? OR "
                            + MediaStore.MediaColumns.RELATIVE_PATH + "=?";
                    String[] args = new String[]{REL_PATH_WITH_SLASH, REL_PATH_NO_SLASH};
                    try (Cursor c = appCtx.getContentResolver().query(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, selection, args, null)) {
                        if (c != null) {
                            while (c.moveToNext()) {
                                String name = c.getString(1);
                                if (name != null && name.endsWith(".json")) {
                                    Uri u = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0));
                                    long mod = c.isNull(2) ? 0L : c.getLong(2) * 1000L;
                                    long size = c.isNull(3) ? 0L : c.getLong(3);
                                    items.add(new BackupFileItem(name, u, mod, size, "Download/" + REL_DIR_NAME));
                                }
                            }
                        }
                    }
                } else {
                    File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), REL_DIR_NAME);
                    File[] files = dir.listFiles();
                    if (files != null) {
                        for (File f : files) {
                            if (f.isFile() && f.getName().endsWith(".json")) {
                                items.add(new BackupFileItem(
                                        f.getName(),
                                        Uri.fromFile(f),
                                        f.lastModified(),
                                        f.length(),
                                        "Download/" + REL_DIR_NAME
                                ));
                            }
                        }
                    }
                }
                sortNewestFirst(items);
            } catch (Throwable t) {
                err = t.getMessage();
            }

            final String finalErr = err;
            mainHandler.post(() -> cb.onLoaded(items, finalErr));
        });
    }

    public void loadBackupPreviewAsync(final Uri uri, final PreviewCallback cb) {
        ioExecutor.execute(() -> {
            BackupPreview preview = new BackupPreview();
            try {
                String raw = readUriUtf8(uri);
                JSONObject root = new JSONObject(raw);
                String format = root.optString("format", "");
                if (!StepStore.BACKUP_FORMAT_TAG.equals(format)
                        && !root.has("system_settings")
                        && !root.has("steps")) {
                    throw new IOException("此檔案並非開機啟動助手備份檔");
                }

                preview.valid = true;
                preview.rawJson = raw;
                preview.appVersion = root.optString("app_version", "未知");
                preview.exportedAt = root.optString("exported_at", "未知");
                preview.trigger = root.optString("backup_trigger", "");

                if (root.has("system_settings")) {
                    JSONObject sys = root.getJSONObject("system_settings");
                    preview.autoRunEnabled = sys.optBoolean("auto_run_enabled", true);
                    preview.preDelaySec = sys.optInt("pre_delay_sec", StepStore.DEFAULT_PRE_DELAY_SEC);
                    preview.countdownSec = sys.optInt("countdown_sec", StepStore.DEFAULT_COUNTDOWN_SEC);
                    preview.bootWindowSec = sys.optInt("boot_window_sec", StepStore.DEFAULT_BOOT_WINDOW_SEC);
                }

                if (root.has("steps")) {
                    JSONArray arr = root.getJSONArray("steps");
                    PackageManager pm = appCtx.getPackageManager();
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject obj = arr.optJSONObject(i);
                        if (obj == null) continue;
                        LaunchStep s = LaunchStep.fromJson(obj);
                        if (s.packageName == null || s.packageName.trim().isEmpty()) continue;
                        preview.stepCount++;
                        if (s.enabled) preview.enabledStepCount++;
                        if (!isPackageInstalled(pm, s.packageName)) {
                            preview.missingPackages.add(s.label + " (" + s.packageName + ")");
                        }
                    }
                }
            } catch (Throwable t) {
                preview.valid = false;
                preview.error = t.getMessage() == null ? "讀取失敗" : t.getMessage();
            }
            mainHandler.post(() -> cb.onLoaded(preview));
        });
    }

    // ---------- 儲存位置與 SD 卡偵測輔助 ----------

    public String describeCurrentLocation() {
        if (StepStore.TARGET_SAF_TREE.equals(store.getBackupTarget())) {
            String uriStr = store.getBackupTreeUri();
            if (uriStr == null || uriStr.isEmpty()) {
                return "記憶卡 / 自訂資料夾：尚未選擇";
            }
            Uri uri = Uri.parse(uriStr);
            String label = store.getBackupTreeLabel();
            if (label == null || label.isEmpty()) label = formatSafLabel(uri);
            if (!hasPersistedWritePermission(uri)) {
                return label + "（權限已失效，請重選）";
            }
            return label + "（已授權）";
        }
        return "內建儲存空間：Download/" + REL_DIR_NAME + "（免授權）";
    }

    public boolean saveSafTreeUri(Intent data) {
        if (data == null || data.getData() == null) return false;
        Uri treeUri = data.getData();
        int takeFlags = data.getFlags()
                & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        if (takeFlags == 0) {
            takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        }
        try {
            appCtx.getContentResolver().takePersistableUriPermission(treeUri, takeFlags);
        } catch (Throwable t) {
            Log.e(LauncherRunner.TAG, "takePersistableUriPermission failed", t);
            return false;
        }
        if (!hasPersistedWritePermission(treeUri)) {
            return false;
        }
        store.setBackupTreeUri(treeUri.toString());
        store.setBackupTreeLabel(formatSafLabel(treeUri));
        store.setBackupTarget(StepStore.TARGET_SAF_TREE);
        return true;
    }

    public Intent buildSdCardPickerIntent() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            StorageVolume sd = findRemovableSdVolume(appCtx);
            if (sd != null) {
                Intent intent = sd.createOpenDocumentTreeIntent();
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
                return intent;
            }
        }
        return buildCustomFolderPickerIntent();
    }

    public Intent buildCustomFolderPickerIntent() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        return intent;
    }

    public Intent buildRestoreFilePickerIntent() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        // 使用 */* 搭配 EXTRA_MIME_TYPES，避免車機檔案管理員未正確辨識 .json
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/json",
                "text/plain",
                "application/octet-stream"
        });
        return intent;
    }

    public boolean hasMountedRemovableSd() {
        return findRemovableSdVolume(appCtx) != null;
    }

    public String getRemovableSdDescription() {
        StorageVolume vol = findRemovableSdVolume(appCtx);
        if (vol == null) return "未偵測到記憶卡";
        String desc = vol.getDescription(appCtx);
        return (desc == null || desc.isEmpty()) ? "外接記憶卡" : desc;
    }

    public boolean hasPersistedWritePermission(Uri treeUri) {
        if (treeUri == null) return false;
        List<UriPermission> perms = appCtx.getContentResolver().getPersistedUriPermissions();
        for (UriPermission p : perms) {
            if (p.getUri().equals(treeUri) && p.isReadPermission() && p.isWritePermission()) {
                return true;
            }
        }
        return false;
    }

    private static StorageVolume findRemovableSdVolume(Context ctx) {
        StorageManager sm = (StorageManager) ctx.getSystemService(Context.STORAGE_SERVICE);
        if (sm == null) return null;
        for (StorageVolume vol : sm.getStorageVolumes()) {
            if (!vol.isPrimary() && vol.isRemovable()
                    && Environment.MEDIA_MOUNTED.equals(vol.getState())) {
                return vol;
            }
        }
        return null;
    }

    public static String formatSafLabel(Uri treeUri) {
        try {
            String docId = DocumentsContract.getTreeDocumentId(treeUri);
            if (docId == null || docId.isEmpty()) return treeUri.toString();
            int colon = docId.indexOf(':');
            if (colon < 0) return docId;
            String volume = docId.substring(0, colon);
            String rel = docId.substring(colon + 1);
            String volLabel = "primary".equalsIgnoreCase(volume)
                    ? "內建空間"
                    : ("記憶卡 (" + volume + ")");
            return rel.isEmpty() ? (volLabel + "（根目錄）") : (volLabel + " / " + rel);
        } catch (Throwable t) {
            return treeUri.toString();
        }
    }

    // ---------- 檔案與字串工具 ----------

    private OutputStream openOutputStreamTruncate(ContentResolver cr, Uri uri) throws IOException {
        try {
            return cr.openOutputStream(uri, "wt");
        } catch (IllegalArgumentException e) {
            return cr.openOutputStream(uri, "w");
        }
    }

    private String readUriUtf8(Uri uri) throws IOException {
        InputStream rawIn = "file".equals(uri.getScheme()) && uri.getPath() != null
                ? new FileInputStream(new File(uri.getPath()))
                : appCtx.getContentResolver().openInputStream(uri);
        if (rawIn == null) {
            throw new IOException("無法開啟選擇的檔案");
        }
        try (InputStream is = rawIn; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int total = 0;
            int n;
            while ((n = is.read(buf)) != -1) {
                total += n;
                if (total > MAX_BACKUP_BYTES) {
                    throw new IOException("檔案超過 1 MB，請確認是否選到有效的設定檔");
                }
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private void writeFile(File file, byte[] data) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(file, false)) {
            fos.write(data);
            fos.flush();
        }
    }

    private String readAppVersion() {
        try {
            PackageInfo pi = appCtx.getPackageManager().getPackageInfo(appCtx.getPackageName(), 0);
            return pi.versionName == null ? "" : pi.versionName;
        } catch (Throwable t) {
            return "";
        }
    }

    private boolean isPackageInstalled(PackageManager pm, String pkg) {
        try {
            pm.getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private static String buildSnapshotFileName() {
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        return SNAPSHOT_PREFIX + ts + ".json";
    }

    private static boolean isSnapshotName(String name) {
        return name != null
                && name.startsWith(SNAPSHOT_PREFIX)
                && name.endsWith(".json")
                && !LATEST_FILE_NAME.equals(name);
    }

    private static void sortNewestFirst(List<BackupFileItem> list) {
        Collections.sort(list, Comparator.comparingLong((BackupFileItem f) -> f.lastModifiedMs).reversed());
    }
}
