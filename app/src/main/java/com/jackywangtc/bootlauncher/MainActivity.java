package com.jackywangtc.bootlauncher;

import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Switch;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class MainActivity extends AppCompatActivity {
    private static final long STEP_DELAY_DELTA_MS = 500L;
    // 略過緩衝／取消倒數後，在同尺寸卡片內停留的回饋時間
    private static final long FEEDBACK_HOLD_MS = 1200L;
    private static final long OVERLAY_FADE_MS = 200L;

    private StepStore store;
    private List<LaunchStep> steps;
    private LauncherRunner runner;

    private View layoutSettings;
    private View layoutStatusOverlay;
    private View layoutStatusCard;
    private ProgressBar pbBufferSpinner;
    private TextView tvStatusBadge;
    private TextView tvStatusTitle;
    private TextView tvStatusSub;
    private Button btnCancelCountdown;
    private View layoutSlotHint;
    private TextView tvSlotHint;
    private ProgressBar pbSlotProgress;

    private TextView tvAutoRunDesc;
    private TextView tvSummary;
    private Switch swAutoRun;
    private LinearLayout containerSteps;

    // 避免冷啟動 onCreate -> onResume 重複載入與繪製，以及同步開關時誤觸備份
    private boolean isSyncingAutoRun = false;
    private boolean skipNextResumeSync = false;
    private boolean stepsRendered = false;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ValueAnimator slotAnimator;
    private int initialPreDelaySec = 0;
    private int initialCountdownSec = StepStore.DEFAULT_COUNTDOWN_SEC;
    private int remainingCountdownSec = StepStore.DEFAULT_COUNTDOWN_SEC;
    private boolean waitingPhaseActive = false;
    private boolean sequenceRunning = false;
    private boolean feedbackActive = false;
    private String stepsSummaryText = "";

    // 階段 1 緩衝等待結束後，切換進入階段 2（取消倒數或直接啟動）
    private final Runnable startPhase2Runnable = () -> {
        if (!waitingPhaseActive) return;
        beginCancelCountdownOrSequence();
    };

    // 階段 2 倒數計時：於同一張主卡片內切換為藍紫底大字倒數＋紅色取消鈕
    private final Runnable countdownTick = new Runnable() {
        @Override
        public void run() {
            if (!waitingPhaseActive) return;

            if (remainingCountdownSec <= 0) {
                waitingPhaseActive = false;
                Log.d(LauncherRunner.TAG, "Phase 2 finished -> startSequence(true)");
                startSequence(true);
                return;
            }

            tvStatusBadge.setText(String.valueOf(remainingCountdownSec));
            tvStatusTitle.setText("開機自動啟動中（" + remainingCountdownSec + " 秒後開始）");
            remainingCountdownSec--;
            mainHandler.postDelayed(this, 1000L);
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
        layoutStatusOverlay = findViewById(R.id.layoutStatusOverlay);
        layoutStatusCard = findViewById(R.id.layoutStatusCard);
        pbBufferSpinner = findViewById(R.id.pbBufferSpinner);
        tvStatusBadge = findViewById(R.id.tvStatusBadge);
        tvStatusTitle = findViewById(R.id.tvStatusTitle);
        tvStatusSub = findViewById(R.id.tvStatusSub);
        btnCancelCountdown = findViewById(R.id.btnCancelCountdown);
        layoutSlotHint = findViewById(R.id.layoutSlotHint);
        tvSlotHint = findViewById(R.id.tvSlotHint);
        pbSlotProgress = findViewById(R.id.pbSlotProgress);

        tvAutoRunDesc = findViewById(R.id.tvAutoRunDesc);
        tvSummary = findViewById(R.id.tvSummary);
        swAutoRun = findViewById(R.id.swAutoRun);
        containerSteps = findViewById(R.id.containerSteps);

        // 動態套用預覽定案的圓角與邊框（免額外新增 drawable 檔）
        layoutStatusCard.setBackground(roundedRect("#1E293B", 22f, "#334155", 1f));
        btnCancelCountdown.setBackground(roundedRect("#DC2626", 12f, null, 0f));
        tvStatusBadge.setBackground(roundedRect("#4F46E5", 16f, null, 0f));

        swAutoRun.setChecked(store.isAutoRunEnabled());
        swAutoRun.setOnCheckedChangeListener((btn, checked) -> {
            if (isSyncingAutoRun) return;
            store.setAutoRunEnabled(checked);
            updateSummary();
        });

        btnCancelCountdown.setOnClickListener(v -> {
            if (feedbackActive) return;
            enterFeedbackMode(
                    "✕",
                    "#7F1D1D",
                    "已取消本次自動啟動",
                    "即將進入設定頁面…",
                    "返回設定頁面…",
                    "#F87171",
                    "已取消自動啟動\n目前為設定模式"
            );
        });

        findViewById(R.id.btnAddApp).setOnClickListener(v -> showAddAppDialog());
        findViewById(R.id.btnRunNow).setOnClickListener(v -> startSequence(false));
        findViewById(R.id.btnOpenSettings).setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class))
        );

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
            enterBootFlow();
        } else {
            showSettingsMode(null, false);
        }

        // onCreate 後系統會緊接呼叫 onResume，標記略過第一次同步避免重複繪製
        skipNextResumeSync = true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (skipNextResumeSync) {
            skipNextResumeSync = false;
            return;
        }
        // 開機等待、序列執行或回饋動畫期間不重整設定頁，避免干擾畫面狀態
        if (waitingPhaseActive || sequenceRunning || feedbackActive) {
            return;
        }
        // 從系統參數頁還原備份返回時，立即同步步驟清單、總開關與參數文字
        steps = store.loadSteps();
        isSyncingAutoRun = true;
        try {
            swAutoRun.setChecked(store.isAutoRunEnabled());
        } finally {
            isSyncingAutoRun = false;
        }
        renderSteps();
        refreshSettingsLabels();
        updateSummary();
    }

    @Override
    protected void onStop() {
        BackupManager.getInstance(this).flushPendingAutoBackup();
        super.onStop();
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

    private void enterBootFlow() {
        waitingPhaseActive = true;
        sequenceRunning = false;
        feedbackActive = false;
        initialPreDelaySec = store.getPreDelaySec();
        initialCountdownSec = store.getCountdownSec();

        StringBuilder sb = new StringBuilder();
        int n = 1;
        for (LaunchStep s : steps) {
            if (!s.enabled) continue;
            if (sb.length() > 0) sb.append("  →  ");
            sb.append(n++).append(". ").append(s.label);
        }
        stepsSummaryText = sb.toString();

        layoutStatusOverlay.animate().cancel();
        layoutStatusOverlay.setAlpha(1f);
        layoutStatusOverlay.setVisibility(View.VISIBLE);
        layoutSettings.setVisibility(View.GONE);

        // 階段 1：同尺寸主卡片內顯示轉圈＋細進度條，不放數字與紅鈕
        if (initialPreDelaySec > 0) {
            pbBufferSpinner.setVisibility(View.VISIBLE);
            tvStatusBadge.setVisibility(View.GONE);
            tvStatusTitle.setText("系統緩衝等待中…");
            tvStatusSub.setText((initialCountdownSec > 0)
                    ? ("系統就緒後將進入 " + initialCountdownSec + " 秒取消倒數")
                    : "系統就緒後將直接啟動序列");

            btnCancelCountdown.setVisibility(View.GONE);
            layoutSlotHint.setVisibility(View.VISIBLE);
            tvSlotHint.setText("輕觸畫面可略過並進入設定");
            startSlotProgress(initialPreDelaySec * 1000L, "#60A5FA");

            // 緩衝期間輕觸畫面可略過，進入同尺寸回饋畫面
            layoutStatusOverlay.setClickable(true);
            layoutStatusOverlay.setOnClickListener(v -> enterFeedbackMode(
                    "⏭",
                    "#334155",
                    "已略過緩衝等待",
                    "即將進入設定頁面…",
                    "返回設定頁面…",
                    "#60A5FA",
                    "已略過緩衝等待\n目前為設定模式"
            ));

            Log.d(LauncherRunner.TAG, "Phase 1: buffer wait started (" + initialPreDelaySec + "s)");
            mainHandler.postDelayed(startPhase2Runnable, initialPreDelaySec * 1000L);
        } else {
            beginCancelCountdownOrSequence();
        }
    }

    private void beginCancelCountdownOrSequence() {
        // 進入倒數或執行階段後吸收空白處點擊，避免行車誤觸穿透
        layoutStatusOverlay.setClickable(true);
        layoutStatusOverlay.setOnClickListener(null);
        stopSlotProgress();

        if (initialCountdownSec > 0) {
            remainingCountdownSec = initialCountdownSec;
            pbBufferSpinner.setVisibility(View.GONE);
            tvStatusBadge.setVisibility(View.VISIBLE);
            tvStatusBadge.setBackground(roundedRect("#4F46E5", 16f, null, 0f));
            tvStatusSub.setText(stepsSummaryText);

            layoutSlotHint.setVisibility(View.GONE);
            btnCancelCountdown.setText("取消本次自動啟動");
            btnCancelCountdown.setVisibility(View.VISIBLE);

            Log.d(LauncherRunner.TAG, "Phase 2: cancel countdown started (" + initialCountdownSec + "s)");
            mainHandler.post(countdownTick);
        } else {
            waitingPhaseActive = false;
            Log.d(LauncherRunner.TAG, "Countdown=0s -> startSequence(true)");
            startSequence(true);
        }
    }

    // 略過緩衝／取消後維持同尺寸卡片停留 1.2s，再平滑淡出至設定頁
    private void enterFeedbackMode(
            String badgeText,
            String badgeBgHex,
            String title,
            String sub,
            String slotHint,
            String barColorHex,
            String summaryAfter
    ) {
        waitingPhaseActive = false;
        sequenceRunning = false;
        feedbackActive = true;
        mainHandler.removeCallbacksAndMessages(null);
        runner.cancel();

        layoutStatusOverlay.animate().cancel();
        layoutStatusOverlay.setAlpha(1f);
        layoutStatusOverlay.setVisibility(View.VISIBLE);
        layoutStatusOverlay.setClickable(true);
        layoutStatusOverlay.setOnClickListener(null);
        layoutSettings.setVisibility(View.GONE);

        pbBufferSpinner.setVisibility(View.GONE);
        tvStatusBadge.setVisibility(View.VISIBLE);
        tvStatusBadge.setBackground(roundedRect(badgeBgHex, 16f, null, 0f));
        tvStatusBadge.setText(badgeText);
        tvStatusTitle.setText(title);
        tvStatusSub.setText(sub);

        btnCancelCountdown.setVisibility(View.GONE);
        layoutSlotHint.setVisibility(View.VISIBLE);
        tvSlotHint.setText(slotHint);
        startSlotProgress(FEEDBACK_HOLD_MS, barColorHex);

        mainHandler.postDelayed(() -> {
            feedbackActive = false;
            showSettingsMode(summaryAfter, true);
        }, FEEDBACK_HOLD_MS);
    }

    private void showSettingsMode(String overrideSummary, boolean animateFadeOut) {
        stopSlotProgress();
        layoutStatusOverlay.setOnClickListener(null);
        // 首次需要顯示設定頁時才繪製步驟清單，避免開機自動執行期間多餘建立 View
        if (!stepsRendered) {
            renderSteps();
        }
        layoutSettings.setVisibility(View.VISIBLE);
        refreshSettingsLabels();
        if (overrideSummary != null) {
            tvSummary.setText(overrideSummary);
        } else {
            updateSummary();
        }

        layoutStatusOverlay.animate().cancel();
        if (animateFadeOut && layoutStatusOverlay.getVisibility() == View.VISIBLE) {
            layoutStatusOverlay.animate()
                    .alpha(0f)
                    .setDuration(OVERLAY_FADE_MS)
                    .withEndAction(() -> {
                        layoutStatusOverlay.setVisibility(View.GONE);
                        layoutStatusOverlay.setAlpha(1f);
                    })
                    .start();
        } else {
            layoutStatusOverlay.setVisibility(View.GONE);
            layoutStatusOverlay.setAlpha(1f);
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
            sequenceRunning = true;
            stopSlotProgress();
            layoutStatusOverlay.animate().cancel();
            layoutStatusOverlay.setAlpha(1f);
            layoutStatusOverlay.setVisibility(View.VISIBLE);
            layoutStatusOverlay.setClickable(true);
            layoutStatusOverlay.setOnClickListener(null);
            layoutSettings.setVisibility(View.GONE);

            pbBufferSpinner.setVisibility(View.GONE);
            tvStatusBadge.setVisibility(View.VISIBLE);
            tvStatusBadge.setBackground(roundedRect("#4F46E5", 16f, null, 0f));
            tvStatusBadge.setText("▶");
            tvStatusTitle.setText("準備啟動序列…");
            tvStatusSub.setText(stepsSummaryText);

            layoutSlotHint.setVisibility(View.GONE);
            btnCancelCountdown.setText("中止啟動序列");
            btnCancelCountdown.setVisibility(View.VISIBLE);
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
                            tvStatusTitle.setText(text);
                        } else {
                            tvSummary.setText(text);
                        }
                    }

                    @Override
                    public void onFinished(boolean wasCancelled) {
                        sequenceRunning = false;
                        if (isBootRun) {
                            if (wasCancelled) {
                                // 若已由按鈕進入回饋畫面則不重複切換
                                if (!feedbackActive) {
                                    enterFeedbackMode(
                                            "✕",
                                            "#7F1D1D",
                                            "已取消本次自動啟動",
                                            "即將進入設定頁面…",
                                            "返回設定頁面…",
                                            "#F87171",
                                            "已取消自動啟動\n目前為設定模式"
                                    );
                                }
                                return;
                            }
                            if (store.isAutoFinishOnBoot()) {
                                BackupManager.getInstance(MainActivity.this).retryAutoBackupIfDirty(null);
                                finish();
                                return;
                            }
                            showSettingsMode("啟動序列完成", true);
                            return;
                        }
                        showSettingsMode(wasCancelled ? "已取消試跑" : "啟動序列完成", false);
                    }
                }
        );
    }

    private void startSlotProgress(long durationMs, String fillHex) {
        stopSlotProgress();
        applyHorizontalProgressDrawable(pbSlotProgress, "#334155", fillHex, 2f);
        pbSlotProgress.setProgress(0);
        if (durationMs <= 0L) {
            pbSlotProgress.setProgress(1000);
            return;
        }
        slotAnimator = ValueAnimator.ofInt(0, 1000);
        slotAnimator.setDuration(durationMs);
        slotAnimator.setInterpolator(new LinearInterpolator());
        slotAnimator.addUpdateListener(anim ->
                pbSlotProgress.setProgress((Integer) anim.getAnimatedValue()));
        slotAnimator.start();
    }

    private void stopSlotProgress() {
        if (slotAnimator != null) {
            slotAnimator.cancel();
            slotAnimator = null;
        }
    }

    private void applyHorizontalProgressDrawable(ProgressBar pb, String trackHex, String fillHex, float radiusDp) {
        GradientDrawable track = roundedRect(trackHex, radiusDp, null, 0f);
        GradientDrawable fill = roundedRect(fillHex, radiusDp, null, 0f);
        ClipDrawable clip = new ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL);
        LayerDrawable ld = new LayerDrawable(new Drawable[]{track, clip});
        ld.setId(0, android.R.id.background);
        ld.setId(1, android.R.id.progress);
        pb.setProgressDrawable(ld);
    }

    private GradientDrawable roundedRect(String fillHex, float radiusDp, String strokeHex, float strokeWidthDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(Color.parseColor(fillHex));
        d.setCornerRadius(dpF(radiusDp));
        if (strokeHex != null && strokeWidthDp > 0f) {
            d.setStroke(Math.max(1, Math.round(dpF(strokeWidthDp))), Color.parseColor(strokeHex));
        }
        return d;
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
        stepsRendered = true;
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

    private float dpF(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onDestroy() {
        waitingPhaseActive = false;
        sequenceRunning = false;
        feedbackActive = false;
        mainHandler.removeCallbacksAndMessages(null);
        stopSlotProgress();
        if (layoutStatusOverlay != null) {
            layoutStatusOverlay.animate().cancel();
        }
        if (runner != null) runner.cancel();
        super.onDestroy();
    }
}
