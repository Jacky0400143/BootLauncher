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

    public List<LaunchStep> loadSteps() {
        String raw = prefs.getString(KEY_STEPS, null);
        List<LaunchStep> list = new ArrayList<>();
        if (raw == null) {
            // 預設第 1 步：解鎖方向盤上下首鍵後退回桌面
            LaunchStep btMusic = new LaunchStep();
            btMusic.label = "OneStepBTMusic（解鎖上下首）";
            btMusic.packageName = "com.suding.onstepbtmusic";
            btMusic.activityName = "com.suding.onstepbtmusic.MainActivity";
            btMusic.delayMs = 1500L;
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
}
