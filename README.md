# 開機啟動助手（BootLauncher）

專為 Android 13 車機 TBox 打造的橫向（`1280×720`）開機自動啟動管理工具。搭配 TBox 原廠開機自啟設定，可依序啟動多個指定 App、各自設定停留秒數與是否退回桌面，並透過系統層 Shell 廣播繞開 Android 13 背景啟動限制。

## 基本資訊

| 項目 | 規格 |
|---|---|
| 應用程式名稱 | 開機啟動助手 |
| Package Name | `com.jackywangtc.bootlauncher` |
| 目前版本 | `1.22.0`（自動換算 `versionCode = 12200`） |
| 目標環境 | Android 13 車機 TBox（如 SC138 / DSB-0230，SuDing / Carsyso 平台） |
| SDK 範圍 | `minSdk 26` / `targetSdk 33` / `compileSdk 34` |
| 版面最佳化 | 橫向 `1280×720`、`213 dpi` 深色風格 |
| 開發分支 | `feat/boot-launcher` / `main` |

## 核心功能

* **自訂開機啟動序列：** 列出車機上所有可啟動 App 供加入清單，支援勾選啟用／停用、`↑` / `↓` 調整順序、`✕` 刪除項目。
* **單步獨立時序：** 每個步驟可單獨調整停留時間（`0～30s`，步進 `0.5s`）與「完成後退回桌面」開關。
* **軟開關總控：** 主頁的「開機自動執行序列」開關可暫停開機自動跑腳本（例如保養或測試期間），不用刪清單或解除 TBox 系統綁定。
* **原地試跑：** 按下「立即試跑全部序列」時直接留在設定頁更新狀態列，不會跳出全螢幕倒數造成取消鈕閃現。
* **獨立系統參數設定頁（`SettingsActivity`）：** 直接在車機螢幕上微調緩衝等待、取消倒數、開機判定視窗與切換間隔，修改後立即自動儲存；「恢復預設值」僅重設系統參數，會保留已排好的 App 清單。
* **繞開 Android 13 背景啟動限制：** 統一透過 `com.carsyso.main` 代執行指令（`com.suding.main.ACTION_EXECUTE_SH`），避免啟動第 1 個 App 退入背景後第 2 個 App 被系統擋下。

## 運作機制與執行流程

本專案**不註冊 `BOOT_COMPLETED` Receiver**，而是交由 TBox 原廠開機自啟項目（`setting_key_bootup_app`）在開機時拉起 `MainActivity`，再依序執行以下流程：

```text
TBox 冷開機 → 系統拉起 BootLauncher (MainActivity)
  ├─ 判斷：總開關開啟 && 開機經過時間 < 判定視窗 && 有啟用步驟 && 未超過「同次開機只跑一次」
  │   ├─ 階段 1（緩衝等待，若 > 0s）：深色遮罩＋固定卡片顯示 #FB6060 轉圈與細進度條（輕觸畫面可略過）
  │   ├─ 階段 2（取消倒數，預設 3s）：同尺寸卡片顯示藍紫底大字倒數＋紅色取消鈕（空白處吸收點擊防誤觸）
  │   ├─ 階段 3（序列執行）：依序送出 am start -n（缺乏 Activity 名稱時改用 monkey 保底），勾選回桌面則送出 input keyevent 3
  │   └─ 結束：若開啟「完成後自動關閉」，呼叫 finish() 關閉畫面（Process 交由 Android 快取機制自動回收）
  ├─ 若在階段 1 略過或階段 2／3 取消：同尺寸卡片停留 1.2s 回饋提示 → 200ms 淡出進入設定頁
  └─ 不符合自動啟動條件：直接進入雙欄設定頁
```

## 介面與視覺規格（`213 dpi` 調校）

### 統一狀態卡片

所有過場狀態（緩衝、倒數、執行中、已略過、已取消）共用同一層 `#090E1A` 遮罩與固定主卡片，避免階段切換時版面跳動：

| 區塊 | 參數 |
|---|---|
| 主卡片容器 | `460dp × minHeight 300dp`、內距左右 `28dp` / 上下 `24dp`、圓角 `22dp`、`#1E293B` 底＋`1dp #334155` 邊框 |
| 固定圖示槽 | `76×76dp`（轉圈 `44dp #FB6060`／徽章 `76×76dp`、圓角 `16dp`、`36sp`） |
| 標題／副標／間距 | 標題 `22sp #F8FAFC`、副標 `14sp #94A3B8`、間距 `16dp / 8dp / 20dp` |
| 底部按鈕槽 | 固定高 `50dp`（紅鈕 `280×50dp`、圓角 `12dp`、`17sp #DC2626`；緩衝與回饋改顯示提示字＋`220×4dp` 細進度條） |
| 回饋停留與淡出 | `1200 ms` 停留（`FEEDBACK_HOLD_MS`），接著 `200 ms` 淡出至設定頁 |
| 右下角常駐標記 | Logo `30dp`（左）＋間距 `10dp`＋「開機啟動助手」`16sp #64748B` 粗體（右），`marginEnd 22dp`、`marginBottom 24dp`、`alpha 0.85` |

### 主頁與設定頁元件樣式（純 XML 資源）

| 元件 | 採用資源 | 規格與設計目的 |
|---|---|---|
| 設定頁 `−` / `＋` 按鈕 | `ic_minus.xml`、`ic_plus.xml`、`bg_step_btn.xml` | 改用 `50×44dp` `ImageButton`（`scaleType="center"`、`padding="0dp"`）搭 `20dp` 幾何向量圖（`#F8FAFC`、線寬 `2.6`）與 `10dp` 圓角 `#334155` 底（Ripple `#475569`），避開字型基線偏移與預設內距 |
| 膠囊開關（`swAutoRun`、`swOnlyOnce`、`swAutoFinish`） | `switch_thumb.xml`、`switch_track.xml` | `60×30dp` 圓角軌道（開啟 `#4F46E5`、關閉 `#334155` 加 `1dp #475569` 邊框），內嵌四邊留白 `4dp` 的 `22dp` 白點；關閉 `splitTrack` 與 `showText` 讓開關視覺左右對稱 |
| 主頁左欄開關區塊 | `activity_main.xml`（`tvAutoRunDesc`） | 改為垂直雙排：第一排為「開機自動執行序列」與 `swAutoRun`，第二排讓參數說明獨佔整寬並鎖定 `maxLines="1"`，避免 `10s` / `600s` 等較長數值折行 |

## 系統參數預設值（`StepStore` / `boot_launcher_prefs`）

| 設定項目 | 預設值 | 可調範圍（步進） | 說明 |
|---|---|---|---|
| 開機後等待再載入（緩衝） | `0 s` | `0～60 s`（`1 s`） | 開機進 App 後先靜置等系統就緒，不顯示大字倒數與紅鈕 |
| 開機等待取消（倒數秒數） | `3 s` | `0～30 s`（`1 s`） | 顯示大字倒數與紅色取消鈕；設 `0` 代表緩衝完直接執行 |
| 開機判定視窗 | `150 s` | `15～600 s`（`15 s`） | 開機後此時間內開啟 App 才走自動啟動，超過直接進設定頁 |
| 同次開機僅自動執行一次 | 關閉 | 開 / 關 | 透過 `Settings.Global.BOOT_COUNT` 判斷，避免剛開機手動點開又重跑 |
| 開機序列完成後自動關閉 | 開啟 | 開 / 關 | 執行完所有步驟後呼叫 `finish()` 退出前景 |
| 退回桌面後緩衝 | `700 ms` | `100～5000 ms`（`100 ms`） | 送出 Home 鍵（`keyevent 3`）後的等待時間 |
| 步驟間切換緩衝 | `300 ms` | `0～5000 ms`（`100 ms`） | 未勾選退回桌面時，兩個 App 啟動指令之間的間隔 |

* 首次安裝且尚無設定資料時，預設建立 `OneStepBTMusic（解鎖上下首）`（`com.suding.onstepbtmusic/.MainActivity`，停留 `2.0s`、完成後退回桌面）。
* 實機常用參考值：緩衝 `6s～10s`、取消倒數 `3s`；步驟 1 `OneStepBTMusic` 停留 `2.0s`＋回桌面、步驟 2 神盾（`tw.com.ainvest.outpack`）停留 `3.0s`。

## 專案目錄結構

```text
BootLauncher/
├── .github/workflows/build-apk.yml          # GitHub Actions 自動編譯與版本化 Artifact 打包
├── build.gradle                             # 根目錄 Gradle 設定（僅宣告 AGP 版本與 apply false）
└── app/
    ├── build.gradle                         # App 模組設定、versionCode 自動換算、APK 輸出命名
    └── src/main/
        ├── AndroidManifest.xml              # 宣告 QUERY_ALL_PACKAGES、<queries>、圖示與兩個 Activity
        ├── java/com/jackywangtc/bootlauncher/
        │   ├── MainActivity.java            # 雙欄設定主頁、統一狀態遮罩與兩段式計時邏輯
        │   ├── SettingsActivity.java        # 獨立系統參數設定頁（含 uptime 與 BOOT_COUNT 顯示）
        │   ├── LauncherRunner.java          # 透過 com.carsyso.main 代執行 am start / monkey / keyevent
        │   ├── LaunchStep.java              # 步驟資料模型與 JSON 序列化
        │   └── StepStore.java               # SharedPreferences 讀寫與預設值管理
        └── res/
            ├── drawable/
            │   ├── ic_launcher.xml          # B 款極簡幾何啟動圖示
            │   ├── ic_minus.xml             # 設定頁向量減號圖示（居中）
            │   ├── ic_plus.xml              # 設定頁向量加號圖示（居中）
            │   ├── bg_step_btn.xml          # 步進按鈕圓角 Ripple 底色
            │   ├── switch_thumb.xml         # 膠囊開關內嵌圓點
            │   └── switch_track.xml         # 膠囊開關軌道（開啟藍紫 / 關閉深灰細框）
            ├── layout/
            │   ├── activity_main.xml        # 主設定頁（雙排開關卡片）＋統一狀態遮罩版面
            │   └── activity_settings.xml    # 系統參數設定頁（ImageButton ＋自訂開關）
            └── values/strings.xml           # 應用程式名稱字串（@string/app_name）
```

## 權限與跨 App 宣告

* `android.permission.QUERY_ALL_PACKAGES`：列出車機上所有具有桌面圖示的 App 供使用者新增。
* `<queries>`：宣告 `com.carsyso.main`（Shell 指令代執行目標）與 `com.suding.onstepbtmusic`。
* 透過廣播發送指令至 `com.carsyso.main`：
  * 啟動 App：`am start -n <package>/<activity>`（無明確 Activity 時以 `monkey -p <package> -c android.intent.category.LAUNCHER 1` 保底）。
  * 退回桌面：`input keyevent 3`。

## CI/CD 建置與版號命名

推送至 `feat/boot-launcher`、`main` 或手動觸發 `workflow_dispatch` 時，`.github/workflows/build-apk.yml` 會以 **JDK 17（Temurin）＋ Gradle 8.7** 編譯 Debug APK，並具備快取與 Maven Central `429` 重試機制（最多 3 次）。

### 升版方式

只需要修改 `.github/workflows/build-apk.yml` 中的 `APP_VERSION`：

```yaml
env:
  APP_VERSION: "1.22.0"
```

* `app/build.gradle` 會自動讀取 `-PappVersion` 並依 `X.Y.Z` 換算整數 `versionCode = (major * 10000) + (minor * 100) + patch`（例：`1.22.0` → `12200`；`Y` 與 `Z` 需小於 `100`）。
* 輸出命名規則（會自動將分支名中的 `/` 轉成 `-`）：
  * ZIP Artifact：`bootlauncher-v1.22.0-feat-boot-launcher.zip`（保留 30 天）
  * 內含 APK：`bootlauncher-v1.22.0.apk`

### 建置注意事項

* 根目錄 `build.gradle` 與 `app/build.gradle` 不可混貼：前者僅宣告 AGP 版本並加上 `apply false`，後者才放 `android { ... }`、`resolvedVersionCode` 與 `outputFileName`。
* 若 CI 出現 `Node.js 20 is deprecated` 警告，代表 `actions/checkout@v4`、`actions/upload-artifact@v4` 與 `gradle/actions/setup-gradle@v4` 被強制切至 Node.js 24 執行，目前不影響 APK 產出；需要清掉警告時可升級至支援 Node.js 24 的大版號。

## 安裝與實機排查指令（Windows CMD）

### 1. 覆蓋安裝與確認版本

```cmd
adb install -r bootlauncher-v1.22.0.apk
adb shell "dumpsys package com.jackywangtc.bootlauncher | grep -E 'versionCode|versionName'"
```

* 若需從較高版號降版安裝（僅限 Debug APK），請改用 `adb install -r -d <apk>` 或先解除安裝舊版。
* 安裝後若桌面仍快取舊圖示，重啟 TBox 一次即可。

### 2. 確認 TBox 開機啟動設定

```cmd
adb shell "settings list system | grep -iE 'bootup|boot'"
```

確認有出現：`setting_key_bootup_app=com.jackywangtc.bootlauncher`。

### 3. 讀取 `BootLauncher` 執行紀錄（避開中文亂碼與 `寫入錯誤`）

```cmd
chcp 65001
adb logcat -d -s BootLauncher:D
```

### 4. 確認開機各 App 啟動時序與背景定位權限警告

```cmd
adb logcat -d -b system | findstr /i "START"
adb logcat -d -b system | findstr /i "Srv_Main3"
```

* 若搭配神盾測速照相（`tw.com.ainvest.outpack`）且 log 出現 `Foreground service started from background can not have location/camera/microphone access`，表示它太快被退回背景。建議調高該步驟停留時間（例如 `3.0s`）或取消勾選「完成後退回桌面」，並確認神盾定位權限設為「一律允許」。

### 5. 檢查記憶體與背景狀態

```cmd
adb shell dumpsys meminfo com.jackywangtc.bootlauncher
adb shell "dumpsys activity services | grep jackywangtc"
```

本 App 無常駐背景 Service；跑完序列並關閉畫面後若在背景仍看到空殼 Process（快取狀態），屬 Android 正常回收機制，無需強制殺掉程序。
