package com.jackywangtc.bootlauncher;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import java.util.ArrayList;
import java.util.List;

public class StepStore {
    private static final String PREFS = "boot_launcher_prefs";
    private static final String KEY_STEPS = "steps_json";
    private static final String KEY_AUTO_RUN = "auto_run_enabled";
    
    // 系統參數鍵名與預設值（倒數預設改為 3 秒）
    private static final String KEY_PRE_DELAY_SEC = "pre_delay_sec";
    private static final String KEY_COUNTDOWN_SEC = "countdown_sec";
    private static final String KEY_BOOT_WINDOW_SEC = "boot_window_sec";
    private static final String KEY_HOME_GAP_MS = "home_gap_ms";
    private static final String KEY_STEP_GAP_MS = "step_gap_ms";
    private static final String KEY_ONLY_ONCE_PER_BOOT = "only_once_per_boot";
    private static final String KEY_AUTO_FINISH_ON_BOOT = "auto_finish_on_boot";
    private static final String KEY_LAST_AUTORUN_BOOT_COUNT = "last_autorun_boot_count";

    public static final int DEFAULT_PRE_DELAY_SEC = 0;
    public static final int DEFAULT_COUNTDOWN_SEC = 3;
    public static final int DEFAULT_BOOT_WINDOW_SEC = 150;
    public static final int DEFAULT_HOME_GAP_MS = 700;
    public static final int DEFAULT_STEP_GAP_MS = 300;
    public static final boolean DEFAULT_ONLY_ONCE_PER_BOOT = false;
    public static final boolean DEFAULT_AUTO_FINISH_ON_BOOT = true;
    
    private final SharedPreferences prefs;

    public StepStore(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public boolean isAutoRunEnabled() {
        return prefs.getBoolean(KEY_AUTO_RUN, true);
    }

    public void setAutoRunEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_RUN, enabled).apply();
    }

    public int getPreDelaySec() {
        return clamp(prefs.getInt(KEY_PRE_DELAY_SEC, DEFAULT_PRE_DELAY_SEC), 0, 60);
    }

    public void setPreDelaySec(int sec) {
        prefs.edit().putInt(KEY_PRE_DELAY_SEC, clamp(sec, 0, 60)).apply();
    }

    public int getCountdownSec() {
        return clamp(prefs.getInt(KEY_COUNTDOWN_SEC, DEFAULT_COUNTDOWN_SEC), 0, 30);
    }

    public void setCountdownSec(int sec) {
        prefs.edit().putInt(KEY_COUNTDOWN_SEC, clamp(sec, 0, 30)).apply();
    }

    public int getBootWindowSec() {
        return clamp(prefs.getInt(KEY_BOOT_WINDOW_SEC, DEFAULT_BOOT_WINDOW_SEC), 15, 600);
    }

    public void setBootWindowSec(int sec) {
        prefs.edit().putInt(KEY_BOOT_WINDOW_SEC, clamp(sec, 15, 600)).apply();
    }

    public int getHomeGapMs() {
        return clamp(prefs.getInt(KEY_HOME_GAP_MS, DEFAULT_HOME_GAP_MS), 100, 5000);
    }

    public void setHomeGapMs(int ms) {
        prefs.edit().putInt(KEY_HOME_GAP_MS, clamp(ms, 100, 5000)).apply();
    }

    public int getStepGapMs() {
        return clamp(prefs.getInt(KEY_STEP_GAP_MS, DEFAULT_STEP_GAP_MS), 0, 5000);
    }

    public void setStepGapMs(int ms) {
        prefs.edit().putInt(KEY_STEP_GAP_MS, clamp(ms, 0, 5000)).apply();
    }

    public boolean isOnlyOncePerBoot() {
        return prefs.getBoolean(KEY_ONLY_ONCE_PER_BOOT, DEFAULT_ONLY_ONCE_PER_BOOT);
    }

    public void setOnlyOncePerBoot(boolean enabled) {
        prefs.edit().putBoolean(KEY_ONLY_ONCE_PER_BOOT, enabled).apply();
    }

    public boolean isAutoFinishOnBoot() {
        return prefs.getBoolean(KEY_AUTO_FINISH_ON_BOOT, DEFAULT_AUTO_FINISH_ON_BOOT);
    }

    public void setAutoFinishOnBoot(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_FINISH_ON_BOOT, enabled).apply();
    }

    public int getLastAutoRunBootCount() {
        return prefs.getInt(KEY_LAST_AUTORUN_BOOT_COUNT, -1);
    }

    public void setLastAutoRunBootCount(int count) {
        prefs.edit().putInt(KEY_LAST_AUTORUN_BOOT_COUNT, count).apply();
    }

    // 僅重設系統參數，保留使用者已設定好的 App 啟動清單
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
    }
    
    public List<LaunchStep> loadSteps() {
        String raw = prefs.getString(KEY_STEPS, null);
        List<LaunchStep> list = new ArrayList<>();
        if (raw == null) {
            // 預設第 1 步：解鎖方向盤上下首鍵後退回桌面
            LaunchStep btMusic = new LaunchStep();
            btMusic.label = "OneStepBTMusic（解鎖上下首）";
            btMusic.packageName = "com.suding.onstepbtmusic";
            btMusic.activityName = "com.suding.onstepbtmusic.MainActivity";
            btMusic.delayMs = 2000L;
            btMusic.goHomeAfter = true;
            btMusic.enabled = true;
            list.add(btMusic);
            saveSteps(list);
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
        JSONArray arr = new JSONArray();
        for (LaunchStep s : steps) {
            try {
                arr.put(s.toJson());
            } catch (JSONException ignored) {
            }
        }
        prefs.edit().putString(KEY_STEPS, arr.toString()).apply();
    }
    
    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
