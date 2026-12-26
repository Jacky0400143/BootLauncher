package com.jackywangtc.bootlauncher;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class StepStore {
    private static final String PREFS = "boot_launcher_prefs";
    private static final String KEY_STEPS = "steps_json";
    private static final String KEY_AUTO_RUN = "auto_run_enabled";

    // 系統參數鍵名與預設值（倒數預設 3 秒）
    private static final String KEY_PRE_DELAY_SEC = "pre_delay_sec";
    private static final String KEY_COUNTDOWN_SEC = "countdown_sec";
    private static final String KEY_BOOT_WINDOW_SEC = "boot_window_sec";
    private static final String KEY_HOME_GAP_MS = "home_gap_ms";
    private static final String KEY_STEP_GAP_MS = "step_gap_ms";
    private static final String KEY_ONLY_ONCE_PER_BOOT = "only_once_per_boot";
    private static final String KEY_AUTO_FINISH_ON_BOOT = "auto_finish_on_boot";
    private static final String KEY_LAST_AUTORUN_BOOT_COUNT = "last_autorun_boot_count";

    // 備份與還原設定鍵名（不寫入 JSON 備份檔，避免跨機/跨重裝造成 URI 失效）
    private static final String KEY_BACKUP_TARGET = "backup_target";
    private static final String KEY_BACKUP_TREE_URI = "backup_tree_uri";
    private static final String KEY_BACKUP_TREE_LABEL = "backup_tree_label";
    private static final String KEY_AUTO_BACKUP_ENABLED = "auto_backup_enabled";
    private static final String KEY_BACKUP_MAX_HISTORY = "backup_max_history";
    private static final String KEY_BACKUP_LAST_TIME = "backup_last_time";
    private static final String KEY_BACKUP_LAST_STATUS = "backup_last_status";
    private static final String KEY_BACKUP_LAST_PATH = "backup_last_path";
    private static final String KEY_BACKUP_LAST_OK = "backup_last_ok";
    private static final String KEY_BACKUP_DIRTY = "backup_dirty";

    public static final String BACKUP_FORMAT_TAG = "bootlauncher_backup";
    public static final int BACKUP_SCHEMA_VERSION = 1;

    public static final String TARGET_INTERNAL = "internal";
    public static final String TARGET_SAF_TREE = "saf_tree";

    public static final int DEFAULT_PRE_DELAY_SEC = 0;
    public static final int DEFAULT_COUNTDOWN_SEC = 3;
    public static final int DEFAULT_BOOT_WINDOW_SEC = 150;
    public static final int DEFAULT_HOME_GAP_MS = 700;
    public static final int DEFAULT_STEP_GAP_MS = 300;
    public static final boolean DEFAULT_ONLY_ONCE_PER_BOOT = false;
    public static final boolean DEFAULT_AUTO_FINISH_ON_BOOT = true;
    public static final boolean DEFAULT_AUTO_BACKUP_ENABLED = false;
    public static final int DEFAULT_BACKUP_MAX_HISTORY = 10;

    private final Context appCtx;
    private final SharedPreferences prefs;
    private boolean suppressBackupNotify = false;

    public StepStore(Context context) {
        this.appCtx = context.getApplicationContext();
        this.prefs = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---------- 既有開機與系統參數 ----------

    public boolean isAutoRunEnabled() {
        return prefs.getBoolean(KEY_AUTO_RUN, true);
    }

    public void setAutoRunEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_RUN, enabled).apply();
        notifyConfigChanged();
    }

    public int getPreDelaySec() {
        return clamp(prefs.getInt(KEY_PRE_DELAY_SEC, DEFAULT_PRE_DELAY_SEC), 0, 60);
    }

    public void setPreDelaySec(int sec) {
        prefs.edit().putInt(KEY_PRE_DELAY_SEC, clamp(sec, 0, 60)).apply();
        notifyConfigChanged();
    }

    public int getCountdownSec() {
        return clamp(prefs.getInt(KEY_COUNTDOWN_SEC, DEFAULT_COUNTDOWN_SEC), 0, 30);
    }

    public void setCountdownSec(int sec) {
        prefs.edit().putInt(KEY_COUNTDOWN_SEC, clamp(sec, 0, 30)).apply();
        notifyConfigChanged();
    }

    public int getBootWindowSec() {
        return clamp(prefs.getInt(KEY_BOOT_WINDOW_SEC, DEFAULT_BOOT_WINDOW_SEC), 15, 600);
    }

    public void setBootWindowSec(int sec) {
        prefs.edit().putInt(KEY_BOOT_WINDOW_SEC, clamp(sec, 15, 600)).apply();
        notifyConfigChanged();
    }

    public int getHomeGapMs() {
        return clamp(prefs.getInt(KEY_HOME_GAP_MS, DEFAULT_HOME_GAP_MS), 100, 5000);
    }

    public void setHomeGapMs(int ms) {
        prefs.edit().putInt(KEY_HOME_GAP_MS, clamp(ms, 100, 5000)).apply();
        notifyConfigChanged();
    }

    public int getStepGapMs() {
        return clamp(prefs.getInt(KEY_STEP_GAP_MS, DEFAULT_STEP_GAP_MS), 0, 5000);
    }

    public void setStepGapMs(int ms) {
        prefs.edit().putInt(KEY_STEP_GAP_MS, clamp(ms, 0, 5000)).apply();
        notifyConfigChanged();
    }

    public boolean isOnlyOncePerBoot() {
        return prefs.getBoolean(KEY_ONLY_ONCE_PER_BOOT, DEFAULT_ONLY_ONCE_PER_BOOT);
    }

    public void setOnlyOncePerBoot(boolean enabled) {
        prefs.edit().putBoolean(KEY_ONLY_ONCE_PER_BOOT, enabled).apply();
        notifyConfigChanged();
    }

    public boolean isAutoFinishOnBoot() {
        return prefs.getBoolean(KEY_AUTO_FINISH_ON_BOOT, DEFAULT_AUTO_FINISH_ON_BOOT);
    }

    public void setAutoFinishOnBoot(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_FINISH_ON_BOOT, enabled).apply();
        notifyConfigChanged();
    }

    public int getLastAutoRunBootCount() {
        return prefs.getInt(KEY_LAST_AUTORUN_BOOT_COUNT, -1);
    }

    public void setLastAutoRunBootCount(int count) {
        prefs.edit().putInt(KEY_LAST_AUTORUN_BOOT_COUNT, count).apply();
    }

    // 僅重設系統參數，保留 App 啟動清單與備份路徑設定
    public void resetSystemSettings() {
        prefs.edit()
                .putInt(KEY_PRE_DELAY_SEC, DEFAULT_PRE_DELAY_SEC)
                .putInt(KEY_COUNTDOWN_SEC, DEFAULT_COUNTDOWN_SEC)
                .putInt(KEY_BOOT_WINDOW_SEC, DEFAULT_BOOT_WINDOW_SEC)
                .putInt(KEY_HOME_GAP_MS, DEFAULT_HOME_GAP_MS)
                .putInt(KEY_STEP_GAP_MS, DEFAULT_STEP_GAP_MS)
                .putBoolean(KEY_ONLY_ONCE_PER_BOOT, DEFAULT_ONLY_ONCE_PER_BOOT)
                .putBoolean(KEY_AUTO_FINISH_ON_BOOT, DEFAULT_AUTO_FINISH_ON_BOOT)
                .apply();
        notifyConfigChanged();
    }

    public List<LaunchStep> loadSteps() {
        String raw = prefs.getString(KEY_STEPS, null);
        List<LaunchStep> list = new ArrayList<>();
        if (raw == null) {
            LaunchStep btMusic = new LaunchStep();
            btMusic.label = "OneStepBTMusic（解鎖上下首）";
            btMusic.packageName = "com.suding.onstepbtmusic";
            btMusic.activityName = "com.suding.onstepbtmusic.MainActivity";
            btMusic.delayMs = 2000L;
            btMusic.goHomeAfter = true;
            btMusic.enabled = true;
            list.add(btMusic);
            saveStepsInternal(list, false);
            return list;
        }
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                list.add(LaunchStep.fromJson(arr.getJSONObject(i)));
            }
        } catch (JSONException ignored) {
        }
        return list;
    }

    public void saveSteps(List<LaunchStep> steps) {
        saveStepsInternal(steps, true);
    }

    private void saveStepsInternal(List<LaunchStep> steps, boolean notify) {
        JSONArray arr = new JSONArray();
        for (LaunchStep s : steps) {
            try {
                arr.put(s.toJson());
            } catch (JSONException ignored) {
            }
        }
        prefs.edit().putString(KEY_STEPS, arr.toString()).apply();
        if (notify) {
            notifyConfigChanged();
        }
    }

    // ---------- 備份選項與狀態 ----------

    public String getBackupTarget() {
        String target = prefs.getString(KEY_BACKUP_TARGET, TARGET_INTERNAL);
        return TARGET_SAF_TREE.equals(target) ? TARGET_SAF_TREE : TARGET_INTERNAL;
    }

    public void setBackupTarget(String target) {
        String normalized = TARGET_SAF_TREE.equals(target) ? TARGET_SAF_TREE : TARGET_INTERNAL;
        prefs.edit().putString(KEY_BACKUP_TARGET, normalized).apply();
    }

    public String getBackupTreeUri() {
        return prefs.getString(KEY_BACKUP_TREE_URI, "");
    }

    public void setBackupTreeUri(String uriStr) {
        prefs.edit().putString(KEY_BACKUP_TREE_URI, uriStr == null ? "" : uriStr).apply();
    }

    public String getBackupTreeLabel() {
        return prefs.getString(KEY_BACKUP_TREE_LABEL, "");
    }

    public void setBackupTreeLabel(String label) {
        prefs.edit().putString(KEY_BACKUP_TREE_LABEL, label == null ? "" : label).apply();
    }

    public boolean isAutoBackupEnabled() {
        return prefs.getBoolean(KEY_AUTO_BACKUP_ENABLED, DEFAULT_AUTO_BACKUP_ENABLED);
    }

    public void setAutoBackupEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_BACKUP_ENABLED, enabled).apply();
    }

    public int getBackupMaxHistory() {
        return clamp(prefs.getInt(KEY_BACKUP_MAX_HISTORY, DEFAULT_BACKUP_MAX_HISTORY), 1, 30);
    }

    public void setBackupMaxHistory(int count) {
        prefs.edit().putInt(KEY_BACKUP_MAX_HISTORY, clamp(count, 1, 30)).apply();
    }

    public long getBackupLastTime() {
        return prefs.getLong(KEY_BACKUP_LAST_TIME, 0L);
    }

    public String getBackupLastStatus() {
        return prefs.getString(KEY_BACKUP_LAST_STATUS, "尚未建立備份");
    }

    public String getBackupLastPath() {
        return prefs.getString(KEY_BACKUP_LAST_PATH, "");
    }

    public boolean isBackupLastOk() {
        return prefs.getBoolean(KEY_BACKUP_LAST_OK, false);
    }

    public void recordBackupResult(boolean ok, long timeMs, String status, String path) {
        SharedPreferences.Editor ed = prefs.edit()
                .putBoolean(KEY_BACKUP_LAST_OK, ok)
                .putString(KEY_BACKUP_LAST_STATUS, status == null ? "" : status)
                .putString(KEY_BACKUP_LAST_PATH, path == null ? "" : path);
        if (ok) {
            ed.putLong(KEY_BACKUP_LAST_TIME, timeMs)
              .putBoolean(KEY_BACKUP_DIRTY, false);
        }
        ed.apply();
    }

    public boolean isBackupDirty() {
        return prefs.getBoolean(KEY_BACKUP_DIRTY, false);
    }

    public void setBackupDirty(boolean dirty) {
        prefs.edit().putBoolean(KEY_BACKUP_DIRTY, dirty).apply();
    }

    // ---------- JSON 匯出 / 匯入 ----------

    public String exportConfigJson(String appVersion, String trigger) throws JSONException {
        JSONObject root = new JSONObject();
        root.put("format", BACKUP_FORMAT_TAG);
        root.put("schema_version", BACKUP_SCHEMA_VERSION);
        root.put("app_package", appCtx.getPackageName());
        root.put("app_version", appVersion == null ? "" : appVersion);
        root.put("exported_at", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(new Date()));
        root.put("backup_trigger", trigger == null ? "manual" : trigger);

        JSONObject sys = new JSONObject();
        sys.put(KEY_AUTO_RUN, isAutoRunEnabled());
        sys.put(KEY_PRE_DELAY_SEC, getPreDelaySec());
        sys.put(KEY_COUNTDOWN_SEC, getCountdownSec());
        sys.put(KEY_BOOT_WINDOW_SEC, getBootWindowSec());
        sys.put(KEY_HOME_GAP_MS, getHomeGapMs());
        sys.put(KEY_STEP_GAP_MS, getStepGapMs());
        sys.put(KEY_ONLY_ONCE_PER_BOOT, isOnlyOncePerBoot());
        sys.put(KEY_AUTO_FINISH_ON_BOOT, isAutoFinishOnBoot());
        root.put("system_settings", sys);

        JSONArray stepsArr = new JSONArray();
        for (LaunchStep s : loadSteps()) {
            stepsArr.put(s.toJson());
        }
        root.put("steps", stepsArr);

        return root.toString(2);
    }

    public void importConfigJson(String rawJson) throws JSONException {
        JSONObject root = new JSONObject(rawJson);
        String format = root.optString("format", "");
        if (!BACKUP_FORMAT_TAG.equals(format) && !root.has("system_settings") && !root.has("steps")) {
            throw new JSONException("檔案格式不符合開機啟動助手備份檔");
        }

        suppressBackupNotify = true;
        try {
            if (root.has("system_settings")) {
                JSONObject sys = root.getJSONObject("system_settings");
                SharedPreferences.Editor ed = prefs.edit();
                if (sys.has(KEY_AUTO_RUN)) {
                    ed.putBoolean(KEY_AUTO_RUN, sys.optBoolean(KEY_AUTO_RUN, true));
                }
                if (sys.has(KEY_PRE_DELAY_SEC)) {
                    ed.putInt(KEY_PRE_DELAY_SEC, clamp(sys.optInt(KEY_PRE_DELAY_SEC, DEFAULT_PRE_DELAY_SEC), 0, 60));
                }
                if (sys.has(KEY_COUNTDOWN_SEC)) {
                    ed.putInt(KEY_COUNTDOWN_SEC, clamp(sys.optInt(KEY_COUNTDOWN_SEC, DEFAULT_COUNTDOWN_SEC), 0, 30));
                }
                if (sys.has(KEY_BOOT_WINDOW_SEC)) {
                    ed.putInt(KEY_BOOT_WINDOW_SEC, clamp(sys.optInt(KEY_BOOT_WINDOW_SEC, DEFAULT_BOOT_WINDOW_SEC), 15, 600));
                }
                if (sys.has(KEY_HOME_GAP_MS)) {
                    ed.putInt(KEY_HOME_GAP_MS, clamp(sys.optInt(KEY_HOME_GAP_MS, DEFAULT_HOME_GAP_MS), 100, 5000));
                }
                if (sys.has(KEY_STEP_GAP_MS)) {
                    ed.putInt(KEY_STEP_GAP_MS, clamp(sys.optInt(KEY_STEP_GAP_MS, DEFAULT_STEP_GAP_MS), 0, 5000));
                }
                if (sys.has(KEY_ONLY_ONCE_PER_BOOT)) {
                    ed.putBoolean(KEY_ONLY_ONCE_PER_BOOT, sys.optBoolean(KEY_ONLY_ONCE_PER_BOOT, DEFAULT_ONLY_ONCE_PER_BOOT));
                }
                if (sys.has(KEY_AUTO_FINISH_ON_BOOT)) {
                    ed.putBoolean(KEY_AUTO_FINISH_ON_BOOT, sys.optBoolean(KEY_AUTO_FINISH_ON_BOOT, DEFAULT_AUTO_FINISH_ON_BOOT));
                }
                ed.apply();
            }

            if (root.has("steps")) {
                JSONArray arr = root.getJSONArray("steps");
                List<LaunchStep> restored = new ArrayList<>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.optJSONObject(i);
                    if (obj == null) continue;
                    LaunchStep step = LaunchStep.fromJson(obj);
                    if (step.packageName == null || step.packageName.trim().isEmpty()) continue;
                    step.delayMs = Math.max(0L, Math.min(30_000L, step.delayMs));
                    restored.add(step);
                }
                saveStepsInternal(restored, false);
            }

            // 還原後與備份檔一致，清除待備份標記
            setBackupDirty(false);
        } finally {
            suppressBackupNotify = false;
        }
    }

    private void notifyConfigChanged() {
        if (suppressBackupNotify) return;
        BackupManager.onConfigChanged(appCtx);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
