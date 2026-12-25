package com.jackywangtc.bootlauncher;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public class LauncherRunner {
    static final String TAG = "BootLauncher";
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

    public void runSequence(
            final Context context,
            final List<LaunchStep> steps,
            final long homeGapMs,
            final long stepGapMs,
            final Listener listener
    ) {
        cancelled.set(false);
        final Context appCtx = context.getApplicationContext();
        final long safeHomeGap = Math.max(0L, homeGapMs);
        final long safeStepGap = Math.max(0L, stepGapMs);

        new Thread(() -> {
            for (int i = 0; i < steps.size(); i++) {
                if (cancelled.get()) {
                    postFinished(listener, true);
                    return;
                }
                LaunchStep step = steps.get(i);
                if (!step.enabled) continue;

                final String msg = "執行 (" + (i + 1) + "/" + steps.size() + "): " + step.label
                        + " [delay=" + step.delayMs + "ms, goHome=" + step.goHomeAfter + "]";
                Log.d(TAG, msg);
                postProgress(listener, "執行中：" + step.label);

                // 統一走 com.carsyso.main 代執行 am start，避開 Android 13 背景啟動第 2 個 App 被擋
                launchStepViaShell(appCtx, step);

                if (step.delayMs > 0) {
                    sleepQuietly(step.delayMs);
                }

                if (cancelled.get()) {
                    postFinished(listener, true);
                    return;
                }

                if (step.goHomeAfter) {
                    Log.d(TAG, "Step " + (i + 1) + " requests Home -> keyevent 3 (gap=" + safeHomeGap + "ms)");
                    sendShellCommand(appCtx, "input keyevent 3");
                    // 先關閉內層 if，else 才會正確對應到 step.goHomeAfter
                    if (safeHomeGap > 0) {
                        sleepQuietly(safeHomeGap);
                    }
                } else {
                    Log.d(TAG, "Step " + (i + 1) + " goHomeAfter=false (gap=" + safeStepGap + "ms)");
                    if (safeStepGap > 0) {
                        sleepQuietly(safeStepGap);
                    }
                }
            }
            Log.d(TAG, "Sequence finished normally");
            postFinished(listener, false);
        }).start();
    }

    private void launchStepViaShell(Context ctx, LaunchStep step) {
        if (step.activityName != null && !step.activityName.isEmpty()) {
            String component = step.packageName + "/" + step.activityName;
            sendShellCommand(ctx, "am start -n " + component);
            return;
        }
        // 若缺乏明確 Activity 名稱，改用 monkey 保底拉起
        sendShellCommand(ctx, "monkey -p " + step.packageName + " -c android.intent.category.LAUNCHER 1");
    }

    private static void sendShellCommand(Context ctx, String cmd) {
        Intent broadcast = new Intent(ACTION_EXECUTE_SH);
        broadcast.setPackage(PKG_CARSYSO);
        broadcast.putExtra("cmd", cmd);
        ctx.sendBroadcast(broadcast);
        Log.d(TAG, "Shell broadcast sent: " + cmd);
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
