package com.jackywangtc.bootlauncher;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.widget.Button;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class SettingsActivity extends AppCompatActivity {
    private StepStore store;
    private BackupManager backupManager;
    private boolean isRefreshingUi = false;

    private TextView tvBootCountInfo;
    private TextView tvPreDelayVal;
    private TextView tvCountdownVal;
    private TextView tvBootWindowVal;
    private TextView tvHomeGapVal;
    private TextView tvStepGapVal;
    private Switch swOnlyOnce;
    private Switch swAutoFinish;

    private TextView tvBackupLocationDesc;
    private Switch swAutoBackup;
    private TextView tvBackupHistoryVal;
    private TextView tvBackupStatus;
    private Button btnBackupNow;
    private Button btnRestoreBackup;

    private final ActivityResultLauncher<Intent> folderPickerLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) {
                    return;
                }
                if (backupManager.saveSafTreeUri(result.getData())) {
                    refreshBackupUi();
                    // 切換到新資料夾且自動備份已開時，提示或立即補一份初始備份
                    if (store.isAutoBackupEnabled()) {
                        runManualBackupUi();
                    } else {
                        Toast.makeText(this, "已設定備份位置，可按「立即備份」寫入", Toast.LENGTH_SHORT).show();
                    }
                } else {
                    Toast.makeText(this, "無法取得該資料夾的永久讀寫權限，請改選其他資料夾", Toast.LENGTH_LONG).show();
                }
            });

    private final ActivityResultLauncher<Intent> restoreFileLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) {
                    return;
                }
                Uri uri = result.getData().getData();
                if (uri != null) {
                    previewAndConfirmRestore(uri, "選擇的檔案");
                }
            });

    private final ActivityResultLauncher<String[]> legacyPermLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), res -> {
                boolean granted = Boolean.TRUE.equals(res.get(Manifest.permission.WRITE_EXTERNAL_STORAGE));
                if (granted) {
                    store.setBackupTarget(StepStore.TARGET_INTERNAL);
                    refreshBackupUi();
                } else {
                    Toast.makeText(this, "未取得儲存空間權限，無法寫入內建 Download 目錄", Toast.LENGTH_LONG).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        store = new StepStore(this);
        backupManager = BackupManager.getInstance(this);

        tvBootCountInfo = findViewById(R.id.tvBootCountInfo);
        tvPreDelayVal = findViewById(R.id.tvPreDelayVal);
        tvCountdownVal = findViewById(R.id.tvCountdownVal);
        tvBootWindowVal = findViewById(R.id.tvBootWindowVal);
        tvHomeGapVal = findViewById(R.id.tvHomeGapVal);
        tvStepGapVal = findViewById(R.id.tvStepGapVal);
        swOnlyOnce = findViewById(R.id.swOnlyOnce);
        swAutoFinish = findViewById(R.id.swAutoFinish);

        tvBackupLocationDesc = findViewById(R.id.tvBackupLocationDesc);
        swAutoBackup = findViewById(R.id.swAutoBackup);
        tvBackupHistoryVal = findViewById(R.id.tvBackupHistoryVal);
        tvBackupStatus = findViewById(R.id.tvBackupStatus);
        btnBackupNow = findViewById(R.id.btnBackupNow);
        btnRestoreBackup = findViewById(R.id.btnRestoreBackup);

        refreshValues();

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());

        findViewById(R.id.btnResetDefaults).setOnClickListener(v ->
                new AlertDialog.Builder(this)
                        .setTitle("恢復系統預設值？")
                        .setMessage("將重設所有倒數、緩衝與開機判定參數，不會刪除已設定的 App 啟動清單與備份路徑。")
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

        swOnlyOnce.setOnCheckedChangeListener((b, checked) -> {
            if (isRefreshingUi) return;
            store.setOnlyOncePerBoot(checked);
            refreshBackupStatusOnly();
        });
        swAutoFinish.setOnCheckedChangeListener((b, checked) -> {
            if (isRefreshingUi) return;
            store.setAutoFinishOnBoot(checked);
            refreshBackupStatusOnly();
        });

        // ---------- 備份與還原事件 ----------

        findViewById(R.id.btnPickBackupLocation).setOnClickListener(v -> showPickLocationDialog());

        swAutoBackup.setOnCheckedChangeListener((b, checked) -> {
            if (isRefreshingUi) return;
            store.setAutoBackupEnabled(checked);
            if (checked) {
                // 開啟自動備份時若尚未授權 SAF 路徑，先提醒使用者選擇位置
                if (StepStore.TARGET_SAF_TREE.equals(store.getBackupTarget())
                        && store.getBackupTreeUri().isEmpty()) {
                    Toast.makeText(this, "請先選擇記憶卡或備份資料夾", Toast.LENGTH_SHORT).show();
                    showPickLocationDialog();
                } else {
                    backupManager.scheduleAutoBackup();
                    Toast.makeText(this, "已開啟自動備份，設定變更將自動寫入", Toast.LENGTH_SHORT).show();
                }
            }
            refreshBackupStatusOnly();
        });

        findViewById(R.id.btnBackupHistoryMinus).setOnClickListener(v -> {
            store.setBackupMaxHistory(store.getBackupMaxHistory() - 1);
            refreshBackupUi();
        });
        findViewById(R.id.btnBackupHistoryPlus).setOnClickListener(v -> {
            store.setBackupMaxHistory(store.getBackupMaxHistory() + 1);
            refreshBackupUi();
        });

        btnBackupNow.setOnClickListener(v -> runManualBackupUi());
        btnRestoreBackup.setOnClickListener(v -> showRestoreSourceDialog());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshBackupUi();
        // 若先前因記憶卡未掛載導致自動備份失敗，返回設定頁時自動重試一次
        backupManager.retryAutoBackupIfDirty(result -> refreshBackupStatusOnly());
    }

    @Override
    protected void onStop() {
        backupManager.flushPendingAutoBackup();
        super.onStop();
    }

    private void showPickLocationDialog() {
        boolean hasSd = backupManager.hasMountedRemovableSd();
        String sdLine = hasSd
                ? ("記憶卡 / 外接儲存（" + backupManager.getRemovableSdDescription() + "・推薦跨重裝）")
                : "記憶卡 / 外接儲存（目前未偵測到，仍可手動瀏覽）";

        String[] options = new String[]{
                "內建儲存空間：Download/BootLauncher（免授權）",
                sdLine,
                "自訂資料夾（系統檔案選擇器，支援內建與記憶卡）"
        };

        new AlertDialog.Builder(this)
                .setTitle("選擇備份儲存位置")
                .setItems(options, (d, which) -> {
                    if (which == 0) {
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                != PackageManager.PERMISSION_GRANTED) {
                            legacyPermLauncher.launch(new String[]{
                                    Manifest.permission.WRITE_EXTERNAL_STORAGE,
                                    Manifest.permission.READ_EXTERNAL_STORAGE
                            });
                            return;
                        }
                        store.setBackupTarget(StepStore.TARGET_INTERNAL);
                        refreshBackupUi();
                        if (store.isAutoBackupEnabled()) {
                            backupManager.scheduleAutoBackup();
                        }
                    } else if (which == 1) {
                        launchFolderPicker(backupManager.buildSdCardPickerIntent());
                    } else {
                        launchFolderPicker(backupManager.buildCustomFolderPickerIntent());
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void launchFolderPicker(Intent intent) {
        try {
            folderPickerLauncher.launch(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "此車機系統未內建資料夾選擇器，請改用「內建儲存空間」", Toast.LENGTH_LONG).show();
        }
    }

    private void runManualBackupUi() {
        btnBackupNow.setEnabled(false);
        btnBackupNow.setText("備份中…");
        tvBackupStatus.setTextColor(Color.parseColor("#94A3B8"));
        tvBackupStatus.setText("正在寫入備份檔…");

        backupManager.performManualBackup(result -> {
            btnBackupNow.setEnabled(true);
            btnBackupNow.setText("立即備份");
            refreshBackupStatusOnly();
            Toast.makeText(this,
                    result.ok ? (result.message + "：" + result.savedFileName) : result.message,
                    result.ok ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG
            ).show();
        });
    }

    private void showRestoreSourceDialog() {
        btnRestoreBackup.setEnabled(false);
        backupManager.listAvailableBackupsAsync((items, err) -> {
            btnRestoreBackup.setEnabled(true);
            int total = items.size() + 1;
            String[] labels = new String[total];
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());

            for (int i = 0; i < items.size(); i++) {
                BackupManager.BackupFileItem f = items.get(i);
                String tag = BackupManager.LATEST_FILE_NAME.equals(f.displayName) ? "［最新］" : "";
                String timeStr = f.lastModifiedMs > 0 ? sdf.format(new Date(f.lastModifiedMs)) : "時間未知";
                labels[i] = tag + f.displayName + "\n" + timeStr + " · " + f.sourceLabel;
            }
            labels[items.size()] = "從系統檔案選擇器瀏覽…\n（跨重裝還原內建空間舊檔或記憶卡其他位置適用）";

            new AlertDialog.Builder(this)
                    .setTitle(items.isEmpty() ? "選擇備份檔來源" : "選擇要還原的備份檔")
                    .setItems(labels, (d, which) -> {
                        if (which < items.size()) {
                            BackupManager.BackupFileItem chosen = items.get(which);
                            previewAndConfirmRestore(chosen.uri, chosen.displayName);
                        } else {
                            try {
                                restoreFileLauncher.launch(backupManager.buildRestoreFilePickerIntent());
                            } catch (ActivityNotFoundException e) {
                                Toast.makeText(this, "此車機系統未內建檔案選擇器", Toast.LENGTH_LONG).show();
                            }
                        }
                    })
                    .setNegativeButton("取消", null)
                    .show();
        });
    }

    private void previewAndConfirmRestore(Uri uri, String label) {
        tvBackupStatus.setTextColor(Color.parseColor("#94A3B8"));
        tvBackupStatus.setText("正在驗證備份檔：" + label);

        backupManager.loadBackupPreviewAsync(uri, preview -> {
            refreshBackupStatusOnly();
            if (!preview.valid) {
                new AlertDialog.Builder(this)
                        .setTitle("無法讀取備份檔")
                        .setMessage("原因：" + preview.error)
                        .setPositiveButton("確定", null)
                        .show();
                return;
            }

            StringBuilder msg = new StringBuilder();
            msg.append("檔案：").append(label).append("\n")
                    .append("匯出時間：").append(preview.exportedAt).append("\n")
                    .append("App 版本：").append(preview.appVersion).append("\n")
                    .append("開機自動執行：").append(preview.autoRunEnabled ? "開啟" : "關閉").append("\n")
                    .append("緩衝 / 倒數 / 視窗：")
                    .append(preview.preDelaySec).append("s / ")
                    .append(preview.countdownSec).append("s / ")
                    .append(preview.bootWindowSec).append("s\n")
                    .append("啟動步驟數：").append(preview.stepCount)
                    .append("（啟用 ").append(preview.enabledStepCount).append(" 個）");

            if (!preview.missingPackages.isEmpty()) {
                msg.append("\n\n提醒：此車機尚未安裝以下 App（仍會保留步驟，裝回後即可運作）：\n");
                for (String pkg : preview.missingPackages) {
                    msg.append("• ").append(pkg).append("\n");
                }
            }

            new AlertDialog.Builder(this)
                    .setTitle("確認還原此設定備份？")
                    .setMessage(msg.toString().trim())
                    .setNegativeButton("取消", null)
                    .setPositiveButton("確認還原", (d, w) -> applyRestore(preview.rawJson))
                    .show();
        });
    }

    private void applyRestore(String rawJson) {
        try {
            store.importConfigJson(rawJson);
            refreshValues();
            Toast.makeText(this, "設定與啟動清單已還原完成", Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            new AlertDialog.Builder(this)
                    .setTitle("還原失敗")
                    .setMessage("原因：" + t.getMessage())
                    .setPositiveButton("確定", null)
                    .show();
        }
    }

    private void refreshValues() {
        isRefreshingUi = true;
        try {
            tvPreDelayVal.setText(store.getPreDelaySec() + " s");
            tvCountdownVal.setText(store.getCountdownSec() + " s");
            tvBootWindowVal.setText(store.getBootWindowSec() + " s");
            tvHomeGapVal.setText(store.getHomeGapMs() + " ms");
            tvStepGapVal.setText(store.getStepGapMs() + " ms");
            swOnlyOnce.setChecked(store.isOnlyOncePerBoot());
            swAutoFinish.setChecked(store.isAutoFinishOnBoot());
        } finally {
            isRefreshingUi = false;
        }

        long uptimeSec = SystemClock.elapsedRealtime() / 1000L;
        int bootCount = readBootCount();
        String bootStr = (bootCount >= 0) ? ("・開機次數 #" + bootCount) : "";
        tvBootCountInfo.setText("修改後立即自動儲存・本次開機已過 " + uptimeSec + " 秒" + bootStr);

        refreshBackupUi();
    }

    private void refreshBackupUi() {
        isRefreshingUi = true;
        try {
            swAutoBackup.setChecked(store.isAutoBackupEnabled());
        } finally {
            isRefreshingUi = false;
        }
        tvBackupLocationDesc.setText(backupManager.describeCurrentLocation());
        tvBackupHistoryVal.setText(store.getBackupMaxHistory() + " 份");
        refreshBackupStatusOnly();
    }

    private void refreshBackupStatusOnly() {
        long lastTime = store.getBackupLastTime();
        String lastStatus = store.getBackupLastStatus();
        String lastPath = store.getBackupLastPath();
        boolean ok = store.isBackupLastOk();
        boolean dirty = store.isBackupDirty();

        String timePart = lastTime > 0
                ? new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date(lastTime))
                : "尚無紀錄";

        if (lastTime == 0 && !dirty && !ok && "尚未建立備份".equals(lastStatus)) {
            tvBackupStatus.setTextColor(Color.parseColor("#94A3B8"));
            tvBackupStatus.setText("尚未建立備份（按「立即備份」建立第一份設定檔）");
            return;
        }

        if (!ok && lastStatus != null && !lastStatus.isEmpty() && !"尚未建立備份".equals(lastStatus)) {
            tvBackupStatus.setTextColor(Color.parseColor("#F87171"));
            tvBackupStatus.setText("異常：" + lastStatus + "\n上次成功時間：" + timePart);
            return;
        }

        String dirtyHint = dirty ? "（有新變更尚未備份）" : "（已同步）";
        tvBackupStatus.setTextColor(Color.parseColor(dirty ? "#FBBF24" : "#4ADE80"));
        String pathLine = (lastPath == null || lastPath.isEmpty()) ? "" : ("\n位置：" + lastPath);
        tvBackupStatus.setText("上次備份：" + timePart + " " + dirtyHint + pathLine);
    }

    private int readBootCount() {
        try {
            return Settings.Global.getInt(getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (Throwable t) {
            return -1;
        }
    }
}
