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
import android.provider.Settings;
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
    private static final long STEP_DELAY_DELTA_MS = 500L;

    private StepStore store;
    private List<LaunchStep> steps;
    private LauncherRunner runner;

    private View layoutSettings;
    private View layoutCountdown;
    private TextView tvAutoRunDesc;
    private TextView tvSummary;
    private TextView tvCountdownNumber;
    private TextView tvCountdownTitle;
    private TextView tvCountdownSteps;
    private Switch swAutoRun;
    private Button btnCancelCountdown;
    private LinearLayout containerSteps;

    private final Handler countdownHandler = new Handler(Looper.getMainLooper());
    private int remainingPreDelaySec = 0;
    private int remainingCountdownSec = StepStore.DEFAULT_COUNTDOWN_SEC;
    private boolean countdownActive = false;

    // 兩段式計時：先跑「載入前緩衝等待」，再進入「倒數等待取消」
    private final Runnable countdownTick = new Runnable() {
        @Override
        public void run() {
            if (!countdownActive) return;

            if (remainingPreDelaySec > 0) {
                tvCountdownNumber.setBackgroundColor(Color.parseColor("#334155"));
                tvCountdownNumber.setText(String.valueOf(remainingPreDelaySec));
                tvCountdownTitle.setText("等待系統就緒中（" + remainingPreDelaySec + " 秒後倒數）");
                remainingPreDelaySec--;
                countdownHandler.postDelayed(this, 1000L);
                return;
            }

            if (remainingCountdownSec > 0) {
                tvCountdownNumber.setBackgroundColor(Color.parseColor("#4F46E5"));
                tvCountdownNumber.setText(String.valueOf(remainingCountdownSec));
                tvCountdownTitle.setText("開機自動啟動中（" + remainingCountdownSec + " 秒後開始）");
                remainingCountdownSec--;
                countdownHandler.postDelayed(this, 1000L);
                return;
            }

            countdownActive = false;
            startSequence(true);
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
        tvAutoRunDesc = findViewById(R.id.tvAutoRunDesc);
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
            showSettingsMode("已取消自動啟動\n目前為設定模式");
        });

        findViewById(R.id.btnAddApp).setOnClickListener(v -> showAddAppDialog());
        findViewById(R.id.btnRunNow).setOnClickListener(v -> startSequence(false));
        findViewById(R.id.btnOpenSettings).setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class))
        );

        renderSteps();
        refreshSettingsLabels();
        updateSummary();

        long elapsed = SystemClock.elapsedRealtime();
        long bootWindowMs = store.getBootWindowSec() * 1000L;
        int bootCount = readBootCount();
        boolean onlyOnce = store.isOnlyOncePerBoot();
        boolean alreadyRanThisBoot = onlyOnce && bootCount >= 0 && bootCount == store.getLastAutoRunBootCount();
        boolean autoEnabled = store.isAutoRunEnabled();
        boolean hasSteps = hasEnabledSteps();

        Log.d(LauncherRunner.TAG, "onCreate elapsed=" + elapsed + "ms, window=" + bootWindowMs
                + "ms, preDelay=" + store.getPreDelaySec() + "s, countdown=" + store.getCountdownSec()
                + "s, autoEnabled=" + autoEnabled + ", onlyOnce=" + onlyOnce
                + ", bootCount=" + bootCount + ", alreadyRan=" + alreadyRanThisBoot
                + ", hasSteps=" + hasSteps + ", stepCount=" + steps.size());

        if (autoEnabled && elapsed < bootWindowMs && hasSteps && !alreadyRanThisBoot) {
            if (bootCount >= 0) {
                store.setLastAutoRunBootCount(bootCount);
            }
            enterCountdownMode();
        } else {
            showSettingsMode(null);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 從系統參數設定頁返回時，立即同步顯示最新參數
        refreshSettingsLabels();
    }

    private void refreshSettingsLabels() {
        tvAutoRunDesc.setText("視窗 " + store.getBootWindowSec() + "s・緩衝 "
                + store.getPreDelaySec() + "s・倒數 " + store.getCountdownSec() + "s");
    }

    private boolean hasEnabledSteps() {
        for (LaunchStep s : steps) {
            if (s.enabled) return true;
        }
        return false;
    }

    private void enterCountdownMode() {
        countdownActive = true;
        remainingPreDelaySec = store.getPreDelaySec();
        remainingCountdownSec = store.getCountdownSec();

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
        refreshSettingsLabels();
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
        String state = store.isAutoRunEnabled() ? "自動啟動已開啟" : "自動啟動已關閉";
        tvSummary.setText(state + "\n已啟用 " + enabledCount + " 個步驟");
    }

    private void startSequence(boolean isBootRun) {
        if (isBootRun) {
            layoutSettings.setVisibility(View.GONE);
            layoutCountdown.setVisibility(View.VISIBLE);
            btnCancelCountdown.setVisibility(View.VISIBLE);
            tvCountdownNumber.setBackgroundColor(Color.parseColor("#4F46E5"));
            tvCountdownNumber.setText("▶");
        } else {
            tvSummary.setText("試跑中…");
        }

        runner.runSequence(
                this,
                steps,
                store.getHomeGapMs(),
                store.getStepGapMs(),
                new LauncherRunner.Listener() {
                    @Override
                    public void onProgress(String text) {
                        if (isBootRun) {
                            tvCountdownTitle.setText(text);
                        } else {
                            tvSummary.setText(text);
                        }
                    }

                    @Override
                    public void onFinished(boolean wasCancelled) {
                        if (isBootRun && !wasCancelled && store.isAutoFinishOnBoot()) {
                            finish();
                            return;
                        }
                        showSettingsMode(wasCancelled ? "已取消試跑" : "啟動序列完成");
                    }
                }
        );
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

            Button btnUp = createActionButton("↑", "#334155", idx > 0 ? "#FFFFFF" : "#64748B", 0);
            btnUp.setEnabled(idx > 0);
            btnUp.setOnClickListener(v -> {
                Collections.swap(steps, idx, idx - 1);
                store.saveSteps(steps);
                renderSteps();
            });
            topRow.addView(btnUp);

            Button btnDown = createActionButton("↓", "#334155", idx < steps.size() - 1 ? "#FFFFFF" : "#64748B", 8);
            btnDown.setEnabled(idx < steps.size() - 1);
            btnDown.setOnClickListener(v -> {
                Collections.swap(steps, idx, idx + 1);
                store.saveSteps(steps);
                renderSteps();
            });
            topRow.addView(btnDown);

            Button btnDel = createActionButton("✕", "#7F1D1D", "#FCA5A5", 8);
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

    private Button createActionButton(String text, String bgColor, String textColor, int leftMarginDp) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setTextSize(18f);
        btn.setAllCaps(false);
        btn.setTextColor(Color.parseColor(textColor));
        btn.setBackgroundColor(Color.parseColor(bgColor));
        btn.setPadding(0, 0, 0, 0);
        btn.setMinWidth(0);
        btn.setMinimumWidth(0);
        btn.setMinHeight(0);
        btn.setMinimumHeight(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(44));
        lp.leftMargin = dp(leftMarginDp);
        btn.setLayoutParams(lp);
        return btn;
    }

    private int readBootCount() {
        try {
            return Settings.Global.getInt(getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (Throwable t) {
            return -1;
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        countdownHandler.removeCallbacks(countdownTick);
        if (runner != null) runner.cancel();
        super.onDestroy();
    }
}
