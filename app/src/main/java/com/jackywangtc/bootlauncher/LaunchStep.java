package com.jackywangtc.bootlauncher;

import org.json.JSONException;
import org.json.JSONObject;

public class LaunchStep {
    public String label;
    public String packageName;
    public String activityName;
    public long delayMs;
    public boolean goHomeAfter;
    public boolean enabled;

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("label", label);
        o.put("packageName", packageName);
        o.put("activityName", activityName);
        o.put("delayMs", delayMs);
        o.put("goHomeAfter", goHomeAfter);
        o.put("enabled", enabled);
        return o;
    }

    public static LaunchStep fromJson(JSONObject o) throws JSONException {
        LaunchStep s = new LaunchStep();
        s.label = o.optString("label", o.optString("packageName"));
        s.packageName = o.getString("packageName");
        s.activityName = o.optString("activityName", "");
        s.delayMs = o.optLong("delayMs", 1500L);
        s.goHomeAfter = o.optBoolean("goHomeAfter", false);
        s.enabled = o.optBoolean("enabled", true);
        return s;
    }
}
