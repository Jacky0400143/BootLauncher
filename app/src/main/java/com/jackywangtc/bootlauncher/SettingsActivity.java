package com.jackywangtc.bootlauncher;

import android.app.AlertDialog;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.widget.Switch;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;

public class SettingsActivity extends AppCompatActivity {
    private StepStore store;

    private TextView tvBootCountInfo;
    private TextView tvPreDelayVal;
    private TextView tvCountdownVal;
    private TextView tvBootWindowVal;
    private TextView tvHomeGapVal;
    private TextView tvStepGapVal;
    private Switch swOnlyOnce;
    private Switch swAutoFinish;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        store = new StepStore(this);

        tvBootCountInfo = findViewById(R.id.tvBootCountInfo);
        tvPreDelayVal = findViewById(R.id.tvPreDelayVal);
        tvCountdownVal = findViewById(R.id.tvCountdownVal);
        tvBootWindowVal = findViewById(R.id.tvBootWindowVal);
        tvHomeGapVal = findViewById(R.id.tvHomeGapVal);
        tvStepGapVal = findViewById(R.id.tvStepGapVal);
        swOnlyOnce = findViewById(R.id.swOnlyOnce);
        swAutoFinish = findViewById(R.id.swAutoFinish);

        // 先載入數值再掛上 Switch 監聽，避免初始化觸發多餘寫入
        refreshValues();

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());

        findViewById(R.id.btnResetDefaults).setOnClickListener(v ->
                new AlertDialog.Builder(this)
                        .setTitle("恢復系統預設值？")
                        .setMessage("將重設所有倒數、緩衝與開機判定參數，不會刪除已設定的 App 啟動清單。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("恢復預設", (d, w) -> {
                            store.resetSystemSettings();
                            refreshValues();
                        })
                        .show()
        );

        findViewById(R.id.btnPreDelayMinus).setOnClickListener(v -> {
            store.setPreDelaySec(store.getPreDelaySec() - 1);
            refreshValues();
        });
        findViewById(R.id.btnPreDelayPlus).setOnClickListener(v -> {
            store.setPreDelaySec(store.getPreDelaySec() + 1);
            refreshValues();
        });

        findViewById(R.id.btnCountdownMinus).setOnClickListener(v -> {
            store.setCountdownSec(store.getCountdownSec() - 1);
            refreshValues();
        });
        findViewById(R.id.btnCountdownPlus).setOnClickListener(v -> {
            store.setCountdownSec(store.getCountdownSec() + 1);
            refreshValues();
        });

        findViewById(R.id.btnBootWindowMinus).setOnClickListener(v -> {
            store.setBootWindowSec(store.getBootWindowSec() - 15);
            refreshValues();
        });
        findViewById(R.id.btnBootWindowPlus).setOnClickListener(v -> {
            store.setBootWindowSec(store.getBootWindowSec() + 15);
            refreshValues();
        });

        findViewById(R.id.btnHomeGapMinus).setOnClickListener(v -> {
            store.setHomeGapMs(store.getHomeGapMs() - 100);
            refreshValues();
        });
        findViewById(R.id.btnHomeGapPlus).setOnClickListener(v -> {
            store.setHomeGapMs(store.getHomeGapMs() + 100);
            refreshValues();
        });

        findViewById(R.id.btnStepGapMinus).setOnClickListener(v -> {
            store.setStepGapMs(store.getStepGapMs() - 100);
            refreshValues();
        });
        findViewById(R.id.btnStepGapPlus).setOnClickListener(v -> {
            store.setStepGapMs(store.getStepGapMs() + 100);
            refreshValues();
        });

        swOnlyOnce.setOnCheckedChangeListener((b, checked) -> store.setOnlyOncePerBoot(checked));
        swAutoFinish.setOnCheckedChangeListener((b, checked) -> store.setAutoFinishOnBoot(checked));
    }

    private void refreshValues() {
        tvPreDelayVal.setText(store.getPreDelaySec() + " s");
        tvCountdownVal.setText(store.getCountdownSec() + " s");
        tvBootWindowVal.setText(store.getBootWindowSec() + " s");
        tvHomeGapVal.setText(store.getHomeGapMs() + " ms");
        tvStepGapVal.setText(store.getStepGapMs() + " ms");
        swOnlyOnce.setChecked(store.isOnlyOncePerBoot());
        swAutoFinish.setChecked(store.isAutoFinishOnBoot());

        // 顯示目前開機經過秒數與 BOOT_COUNT，方便實機判斷視窗是否夠寬
        long uptimeSec = SystemClock.elapsedRealtime() / 1000L;
        int bootCount = readBootCount();
        String bootStr = (bootCount >= 0) ? ("・開機次數 #" + bootCount) : "";
        tvBootCountInfo.setText("修改後立即自動儲存・本次開機已過 " + uptimeSec + " 秒" + bootStr);
    }

    private int readBootCount() {
        try {
            return Settings.Global.getInt(getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (Throwable t) {
            return -1;
        }
    }
}
