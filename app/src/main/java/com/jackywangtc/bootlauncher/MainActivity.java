package com.jackywangtc.bootlauncher;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class MainActivity extends AppCompatActivity {
    // 放寬開機自動倒數判斷視窗到 150 秒，避免 TBox 載入較慢而錯過
    private static final long BOOT_AUTO_WINDOW_MS = 150_000L;
    // 原本是 2 秒，改為 10～12 秒，等系統 BOOT_COMPLETED 完成後再開始啟動序列
    private static final int COUNTDOWN_SECONDS = 10;
   // private static final int COUNTDOWN_SECONDS = 2;
    private static final long STEP_DELAY_DELTA_MS = 500L;

    private StepStore store;
    private List<LaunchStep> steps;
    private LauncherRunner runner;

    private View layoutSettings;
    private View layoutCountdown;
    private TextView tvSummary;
    private TextView tvCountdownNumber;
    private TextView tvCountdownTitle;
    private TextView tvCountdownSteps;
    private Switch swAutoRun;
    private Button btnCancelCountdown;
    private LinearLayout containerSteps;

    private final Handler countdownHandler = new Handler(Looper.getMainLooper());
    private int remainingSec = COUNTDOWN_SECONDS;
    private boolean countdownActive = false;

    private final Runnable countdownTick = new Runnable() {
        @Override
        public void run() {
            if (!countdownActive) return;
            if (remainingSec <= 0) {
                countdownActive = false;
                startSequence(true);
                return;
            }
            tvCountdownNumber.setText(String.valueOf(remainingSec));
            tvCountdownTitle.setText("開機自動啟動中（" + remainingSec + " 秒後開始）");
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

        layoutSettings = findViewById(R.id.layoutSettings);
        layoutCountdown = findViewById(R.id.layoutCountdown);
        tvSummary = findViewById(R.id.tvSummary);
        tvCountdownNumber = findViewById(R.id.tvCountdownNumber);
        tvCountdownTitle = findViewById(R.id.tvCountdownTitle);
        tvCountdownSteps = findViewById(R.id.tvCountdownSteps);
        swAutoRun = findViewById(R.id.swAutoRun);
        btnCancelCountdown = findViewById(R.id.btnCancelCountdown);
        containerSteps = findViewById(R.id.containerSteps);

        swAutoRun.setChecked(store.isAutoRunEnabled());
        swAutoRun.setOnCheckedChangeListener((btn, checked) -> {
            store.setAutoRunEnabled(checked);
            updateSummary();
        });

        btnCancelCountdown.setOnClickListener(v -> {
            countdownActive = false;
            countdownHandler.removeCallbacks(countdownTick);
            runner.cancel();
            showSettingsMode("已取消自動啟動（設定模式）");
        });

        findViewById(R.id.btnAddApp).setOnClickListener(v -> showAddAppDialog());
        // 立即試跑時不切換到全螢幕倒數頁，避免取消按鈕閃現一下就被第 1 個 App 蓋掉
        findViewById(R.id.btnRunNow).setOnClickListener(v -> startSequence(false));

        renderSteps();
        updateSummary();

        long elapsed = SystemClock.elapsedRealtime();
        boolean autoEnabled = store.isAutoRunEnabled();
        boolean hasSteps = hasEnabledSteps();
        Log.d(LauncherRunner.TAG, "onCreate elapsed=" + elapsed + "ms, autoEnabled="
                + autoEnabled + ", hasSteps=" + hasSteps + ", stepCount=" + steps.size());

        if (autoEnabled && elapsed < BOOT_AUTO_WINDOW_MS && hasSteps) {
            enterCountdownMode();
        } else {
            showSettingsMode(null);
        }
    }

    private boolean hasEnabledSteps() {
        for (LaunchStep s : steps) {
            if (s.enabled) return true;
        }
        return false;
    }

    private void enterCountdownMode() {
        countdownActive = true;
        remainingSec = COUNTDOWN_SECONDS;
        layoutSettings.setVisibility(View.GONE);
        layoutCountdown.setVisibility(View.VISIBLE);
        btnCancelCountdown.setVisibility(View.VISIBLE);

        StringBuilder sb = new StringBuilder();
        int n = 1;
        for (LaunchStep s : steps) {
            if (!s.enabled) continue;
            if (sb.length() > 0) sb.append("  →  ");
            sb.append(n++).append(". ").append(s.label);
        }
        tvCountdownSteps.setText(sb.toString());
        countdownHandler.post(countdownTick);
    }

    private void showSettingsMode(String overrideSummary) {
        layoutCountdown.setVisibility(View.GONE);
        layoutSettings.setVisibility(View.VISIBLE);
        if (overrideSummary != null) {
            tvSummary.setText(overrideSummary);
        } else {
            updateSummary();
        }
    }

    private void updateSummary() {
        int enabledCount = 0;
        for (LaunchStep s : steps) {
            if (s.enabled) enabledCount++;
        }
        String state = store.isAutoRunEnabled() ? "自動啟動已開" : "自動啟動已關";
        tvSummary.setText(state + "・已啟用 " + enabledCount + " 個步驟");
    }

    private void startSequence(boolean finishWhenDone) {
        if (finishWhenDone) {
            // 開機自動執行模式：保留倒數頁進度顯示
            layoutSettings.setVisibility(View.GONE);
            layoutCountdown.setVisibility(View.VISIBLE);
            btnCancelCountdown.setVisibility(View.VISIBLE);
            tvCountdownNumber.setText("▶");
        } else {
            // 手動試跑模式：直接留在設定頁更新狀態列，避免取消鈕閃現
            tvSummary.setText("試跑中…");
        }

        runner.runSequence(this, steps, new LauncherRunner.Listener() {
            @Override
            public void onProgress(String text) {
                if (finishWhenDone) {
                    tvCountdownTitle.setText(text);
                } else {
                    tvSummary.setText(text);
                }
            }

            @Override
            public void onFinished(boolean wasCancelled) {
                if (finishWhenDone && !wasCancelled) {
                    finish();
                    return;
                }
                showSettingsMode(wasCancelled ? "已取消試跑" : "啟動序列完成");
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
                    updateSummary();
                })
                .show();
    }

    private void renderSteps() {
        containerSteps.removeAllViews();
        for (int i = 0; i < steps.size(); i++) {
            final int idx = i;
            LaunchStep s = steps.get(i);

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundColor(Color.parseColor("#1E293B"));
            card.setPadding(20, 16, 20, 16);
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            cardLp.bottomMargin = 14;
            card.setLayoutParams(cardLp);

            LinearLayout topRow = new LinearLayout(this);
            topRow.setOrientation(LinearLayout.HORIZONTAL);
            topRow.setGravity(Gravity.CENTER_VERTICAL);

            CheckBox cbEnable = new CheckBox(this);
            cbEnable.setText((i + 1) + ". " + s.label);
            cbEnable.setTextColor(Color.parseColor("#F8FAFC"));
            cbEnable.setTextSize(19f);
            cbEnable.setChecked(s.enabled);
            cbEnable.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            cbEnable.setOnCheckedChangeListener((b, c) -> {
                s.enabled = c;
                store.saveSteps(steps);
                updateSummary();
            });
            topRow.addView(cbEnable);

            // 上移按鈕
            Button btnUp = new Button(this);
            btnUp.setText("↑");
            btnUp.setEnabled(idx > 0);
            btnUp.setBackgroundColor(Color.parseColor("#334155"));
            btnUp.setTextColor(idx > 0 ? Color.WHITE : Color.parseColor("#64748B"));
            btnUp.setOnClickListener(v -> {
                Collections.swap(steps, idx, idx - 1);
                store.saveSteps(steps);
                renderSteps();
            });
            topRow.addView(btnUp);

            // 下移按鈕
            Button btnDown = new Button(this);
            btnDown.setText("↓");
            btnDown.setEnabled(idx < steps.size() - 1);
            btnDown.setBackgroundColor(Color.parseColor("#334155"));
            btnDown.setTextColor(idx < steps.size() - 1 ? Color.WHITE : Color.parseColor("#64748B"));
            LinearLayout.LayoutParams downLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            downLp.leftMargin = 8;
            btnDown.setLayoutParams(downLp);
            btnDown.setOnClickListener(v -> {
                Collections.swap(steps, idx, idx + 1);
                store.saveSteps(steps);
                renderSteps();
            });
            topRow.addView(btnDown);

            // 刪除按鈕
            Button btnDel = new Button(this);
            btnDel.setText("刪");
            btnDel.setBackgroundColor(Color.parseColor("#7F1D1D"));
            btnDel.setTextColor(Color.parseColor("#FCA5A5"));
            LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            delLp.leftMargin = 8;
            btnDel.setLayoutParams(delLp);
            btnDel.setOnClickListener(v -> {
                steps.remove(idx);
                store.saveSteps(steps);
                renderSteps();
                updateSummary();
            });
            topRow.addView(btnDel);

            card.addView(topRow);

            TextView tvPkg = new TextView(this);
            tvPkg.setText(s.packageName);
            tvPkg.setTextColor(Color.parseColor("#94A3B8"));
            tvPkg.setTextSize(13f);
            tvPkg.setPadding(0, 4, 0, 12);
            card.addView(tvPkg);

            LinearLayout bottomRow = new LinearLayout(this);
            bottomRow.setOrientation(LinearLayout.HORIZONTAL);
            bottomRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView tvDelayLabel = new TextView(this);
            tvDelayLabel.setText("停留：");
            tvDelayLabel.setTextColor(Color.parseColor("#CBD5E1"));
            tvDelayLabel.setTextSize(16f);
            bottomRow.addView(tvDelayLabel);

            Button btnMinus = new Button(this);
            btnMinus.setText("−");
            btnMinus.setBackgroundColor(Color.parseColor("#334155"));
            btnMinus.setTextColor(Color.WHITE);
            bottomRow.addView(btnMinus);

            TextView tvDelayVal = new TextView(this);
            tvDelayVal.setText(String.format("%.1fs", s.delayMs / 1000f));
            tvDelayVal.setTextColor(Color.parseColor("#60A5FA"));
            tvDelayVal.setTextSize(18f);
            tvDelayVal.setPadding(14, 0, 14, 0);
            bottomRow.addView(tvDelayVal);

            Button btnPlus = new Button(this);
            btnPlus.setText("＋");
            btnPlus.setBackgroundColor(Color.parseColor("#334155"));
            btnPlus.setTextColor(Color.WHITE);
            bottomRow.addView(btnPlus);

            btnMinus.setOnClickListener(v -> {
                s.delayMs = Math.max(0L, s.delayMs - STEP_DELAY_DELTA_MS);
                store.saveSteps(steps);
                tvDelayVal.setText(String.format("%.1fs", s.delayMs / 1000f));
            });
            btnPlus.setOnClickListener(v -> {
                s.delayMs = Math.min(30_000L, s.delayMs + STEP_DELAY_DELTA_MS);
                store.saveSteps(steps);
                tvDelayVal.setText(String.format("%.1fs", s.delayMs / 1000f));
            });

            CheckBox cbHome = new CheckBox(this);
            cbHome.setText("完成後退回桌面");
            cbHome.setTextColor(Color.parseColor("#E2E8F0"));
            cbHome.setTextSize(16f);
            cbHome.setChecked(s.goHomeAfter);
            LinearLayout.LayoutParams homeLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            homeLp.leftMargin = 24;
            cbHome.setLayoutParams(homeLp);
            cbHome.setOnCheckedChangeListener((b, c) -> {
                s.goHomeAfter = c;
                store.saveSteps(steps);
            });
            bottomRow.addView(cbHome);

            card.addView(bottomRow);
            containerSteps.addView(card);
        }
    }

    @Override
    protected void onDestroy() {
        countdownHandler.removeCallbacks(countdownTick);
        if (runner != null) runner.cancel();
        super.onDestroy();
    }
}
