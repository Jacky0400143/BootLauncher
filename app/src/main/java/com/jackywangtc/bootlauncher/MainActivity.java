package com.jackywangtc.bootlauncher;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class MainActivity extends AppCompatActivity {
    // 開機 90 秒內由系統自動拉起時進倒數；之後手動點開直接進設定頁，避免改設定時被打斷
    private static final long BOOT_AUTO_WINDOW_MS = 90_000L;
    private static final int COUNTDOWN_SECONDS = 2;

    private StepStore store;
    private List<LaunchStep> steps;
    private LauncherRunner runner;
    private LinearLayout containerSteps;
    private TextView tvStatus;
    private Switch swAutoRun;
    private Button btnCancelCountdown;

    private final Handler countdownHandler = new Handler(Looper.getMainLooper());
    private int remainingSec = COUNTDOWN_SECONDS;
    private boolean countdownActive = false;

    private final Runnable countdownTick = new Runnable() {
        @Override
        public void run() {
            if (!countdownActive) return;
            if (remainingSec <= 0) {
                countdownActive = false;
                btnCancelCountdown.setVisibility(View.GONE);
                startSequence(true);
                return;
            }
            tvStatus.setText("開機自動啟動中（" + remainingSec + " 秒後開始）");
            remainingSec--;
            countdownHandler.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        store = new StepStore(this);
        steps = store.loadSteps();
        runner = new LauncherRunner();

        tvStatus = findViewById(R.id.tvStatus);
        swAutoRun = findViewById(R.id.swAutoRun);
        btnCancelCountdown = findViewById(R.id.btnCancelCountdown);
        containerSteps = findViewById(R.id.containerSteps);

        swAutoRun.setChecked(store.isAutoRunEnabled());
        swAutoRun.setOnCheckedChangeListener((btn, checked) -> store.setAutoRunEnabled(checked));

        btnCancelCountdown.setOnClickListener(v -> {
            countdownActive = false;
            countdownHandler.removeCallbacks(countdownTick);
            runner.cancel();
            btnCancelCountdown.setVisibility(View.GONE);
            tvStatus.setText("已取消自動啟動（設定模式）");
        });

        findViewById(R.id.btnAddApp).setOnClickListener(v -> showAddAppDialog());
        findViewById(R.id.btnRunNow).setOnClickListener(v -> startSequence(false));

        renderSteps();

        if (store.isAutoRunEnabled() && SystemClock.elapsedRealtime() < BOOT_AUTO_WINDOW_MS) {
            countdownActive = true;
            remainingSec = COUNTDOWN_SECONDS;
            btnCancelCountdown.setVisibility(View.VISIBLE);
            countdownHandler.post(countdownTick);
        }
    }

    private void startSequence(boolean finishWhenDone) {
        btnCancelCountdown.setVisibility(View.GONE);
        runner.runSequence(this, steps, new LauncherRunner.Listener() {
            @Override
            public void onProgress(String text) {
                tvStatus.setText(text);
            }

            @Override
            public void onFinished(boolean wasCancelled) {
                tvStatus.setText(wasCancelled ? "已取消" : "啟動序列完成");
                if (finishWhenDone && !wasCancelled) {
                    finish();
                }
            }
        });
    }

    private void showAddAppDialog() {
        PackageManager pm = getPackageManager();
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = pm.queryIntentActivities(query, 0);
        Collections.sort(apps, Comparator.comparing(a -> a.loadLabel(pm).toString()));

        String[] labels = new String[apps.size()];
        for (int i = 0; i < apps.size(); i++) {
            ResolveInfo ri = apps.get(i);
            labels[i] = ri.loadLabel(pm).toString() + "\n" + ri.activityInfo.packageName;
        }

        new AlertDialog.Builder(this)
                .setTitle("選擇要加入開機序列的 App")
                .setItems(labels, (dialog, which) -> {
                    ResolveInfo ri = apps.get(which);
                    LaunchStep step = new LaunchStep();
                    step.label = ri.loadLabel(pm).toString();
                    step.packageName = ri.activityInfo.packageName;
                    step.activityName = ri.activityInfo.name;
                    step.delayMs = 1500L;
                    step.goHomeAfter = false;
                    step.enabled = true;
                    steps.add(step);
                    store.saveSteps(steps);
                    renderSteps();
                })
                .show();
    }

    private void renderSteps() {
        containerSteps.removeAllViews();
        for (int i = 0; i < steps.size(); i++) {
            final int idx = i;
            LaunchStep s = steps.get(i);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, 12, 0, 12);

            CheckBox cbEnable = new CheckBox(this);
            cbEnable.setText((i + 1) + ". " + s.label + " (" + s.packageName + ")");
            cbEnable.setChecked(s.enabled);
            cbEnable.setOnCheckedChangeListener((b, c) -> {
                s.enabled = c;
                store.saveSteps(steps);
            });
            row.addView(cbEnable);

            LinearLayout controls = new LinearLayout(this);
            controls.setOrientation(LinearLayout.HORIZONTAL);

            EditText etDelay = new EditText(this);
            etDelay.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            etDelay.setText(String.valueOf(s.delayMs));
            etDelay.setHint("停留ms");
            etDelay.setOnFocusChangeListener((v, hasFocus) -> {
                if (!hasFocus) {
                    try {
                        s.delayMs = Long.parseLong(etDelay.getText().toString().trim());
                        store.saveSteps(steps);
                    } catch (NumberFormatException ignored) {
                    }
                }
            });
            controls.addView(etDelay);

            CheckBox cbHome = new CheckBox(this);
            cbHome.setText("後回桌面");
            cbHome.setChecked(s.goHomeAfter);
            cbHome.setOnCheckedChangeListener((b, c) -> {
                s.goHomeAfter = c;
                store.saveSteps(steps);
            });
            controls.addView(cbHome);

            Button btnUp = new Button(this);
            btnUp.setText("↑");
            btnUp.setEnabled(idx > 0);
            btnUp.setOnClickListener(v -> {
                Collections.swap(steps, idx, idx - 1);
                store.saveSteps(steps);
                renderSteps();
            });
            controls.addView(btnUp);

            Button btnDel = new Button(this);
            btnDel.setText("刪");
            btnDel.setOnClickListener(v -> {
                steps.remove(idx);
                store.saveSteps(steps);
                renderSteps();
            });
            controls.addView(btnDel);

            row.addView(controls);
            containerSteps.addView(row);
        }
    }

    @Override
    protected void onDestroy() {
        countdownHandler.removeCallbacks(countdownTick);
        if (runner != null) runner.cancel();
        super.onDestroy();
    }
}
