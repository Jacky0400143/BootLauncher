package com.jackywangtc.bootlauncher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public class LauncherRunner {
    private static final String TAG = "BootLauncher";
    private static final String ACTION_EXECUTE_SH = "com.suding.main.ACTION_EXECUTE_SH";
    private static final String PKG_CARSYSO = "com.carsyso.main";

    public interface Listener {
        void onProgress(String text);
        void onFinished(boolean cancelled);
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    public void cancel() {
        cancelled.set(true);
        handler.removeCallbacksAndMessages(null);
    }

    public void runSequence(final Context context, final List<LaunchStep> steps, final Listener listener) {
        cancelled.set(false);
        final Context appCtx = context.getApplicationContext();

        new Thread(() -> {
            for (int i = 0; i < steps.size(); i++) {
                if (cancelled.get()) {
                    postFinished(listener, true);
                    return;
                }
                LaunchStep step = steps.get(i);
                if (!step.enabled) continue;

                final String msg = "執行 (" + (i + 1) + "/" + steps.size() + "): " + step.label;
                Log.d(TAG, msg);
                postProgress(listener, msg);

                launchStepApp(appCtx, step);

                if (step.delayMs > 0) {
                    sleepQuietly(step.delayMs);
                }

                if (cancelled.get()) {
                    postFinished(listener, true);
                    return;
                }

                if (step.goHomeAfter) {
                    sendHomeBroadcast(appCtx);
                    sleepQuietly(600L);
                }
            }
            postFinished(listener, false);
        }).start();
    }

    private void launchStepApp(Context ctx, LaunchStep step) {
        try {
            Intent intent;
            if (step.activityName != null && !step.activityName.isEmpty()) {
                intent = new Intent(Intent.ACTION_MAIN);
                intent.addCategory(Intent.CATEGORY_LAUNCHER);
                intent.setComponent(new ComponentName(step.packageName, step.activityName));
            } else {
                intent = ctx.getPackageManager().getLaunchIntentForPackage(step.packageName);
            }
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(intent);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Launch failed: " + step.packageName, t);
        }
    }

    private static void sendHomeBroadcast(Context ctx) {
        Intent broadcast = new Intent(ACTION_EXECUTE_SH);
        broadcast.setPackage(PKG_CARSYSO);
        broadcast.putExtra("cmd", "input keyevent 3");
        ctx.sendBroadcast(broadcast);
        Log.d(TAG, "Sent Home broadcast via com.carsyso.main");
    }

    private void sleepQuietly(long ms) {
        long end = System.currentTimeMillis() + ms;
        while (!cancelled.get() && System.currentTimeMillis() < end) {
            try {
                Thread.sleep(Math.min(150L, end - System.currentTimeMillis()));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private void postProgress(Listener l, String text) {
        if (l != null) handler.post(() -> l.onProgress(text));
    }

    private void postFinished(Listener l, boolean wasCancelled) {
        if (l != null) handler.post(() -> l.onFinished(wasCancelled));
    }
}
