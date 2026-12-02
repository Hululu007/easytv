# T11-0：`ui → player` 逐文件分类 + `PlayerHandle` 处置 + `bean_history` 取证（批次 0）

> 本批只做纠偏与测量，不改任何耦合指标。
> 上一轮的核心问题：建了 43 方法的 `PlayerHandle`，唯一引用者是实现类，
> `ui` 里 0 个使用者——那不是交付。本轮按「**先搬类，再谈接口**」重排。

## 一、`PlayerHandle` 的处置（批次 0.1）—— 已删除

### 实测（删除前）

```
$ git grep -l "PlayerHandle" -- app/src/main/java app/src/test
app/src/main/java/com/fongmi/android/tv/player/PlayerManager.java
```

**唯一引用者是实现类本身，`ui` 里 0 个使用者。接口 43 个方法。**

### 处置：删除（ADR-0053）

按本轮规则 1（「新接口必须当场被用，≥3 个真实调用点，做不到就回退」），
直接删除，连同它为签名引入的 `:core` 对 `libs.media3.common` 的依赖。

替代方案是「搬类」——`ui` 对播放器的依赖本质上是**类型依赖**（用到
`ConfigProfile`、`KotlinKaraokeTrack` 这类值对象），不是**能力依赖**，
所以搬类是对的解法，宽接口是错的工具。

### 删除后的指标（未上升）

```
java_lines       578,100 → 577,946  (−154)
main_java_lines  404,264 → 404,262  (−2)
java_files         2,699 → 2,698    (−1)
guard.sh          GUARD OK
```

## 二、47 个文件逐文件分类（批次 0.2）

实测口径：`^import com.fongmi.android.tv.player.` + 是否 import `PlayerManager`。

```
总文件                47
引用 PlayerManager    30
不引用 PlayerManager  17   ← 与指令 §3.2 的 17/30 完全一致
```

### A 组：不引用 `PlayerManager`（17 个，可纯搬类）

| 文件 | 引用的 player 类型 |
|---|---|
| `ui/activity/HomeActivityPhone.java` | `Source` |
| `ui/activity/HomeActivityTv.java` | `Source` |
| `ui/activity/PlaybackRecoveryActivity.java` | `mpv.PlaybackRecoveryMonitor`, `mpv.PlaybackRecoveryPolicy` |
| `ui/activity/SettingAdActivity.java` | `IntroSkipKinds` |
| `ui/activity/SettingPlayerActivity.java` | `lut.LutSetting`, `mpv.MpvConfigStore` |
| `ui/adapter/MpvConfigProfileAdapter.java` | `mpv.MpvConfigStore` |
| `ui/custom/CustomKeyDownVod.java` | `PlaybackTrace` |
| `ui/custom/CustomSeekView.java` | `cache.PlaybackDiskBufferStore` |
| `ui/custom/KaraokeResultView.java` | `karaoke.KaraokeResult` |
| `ui/custom/KaraokeStatusView.java` | `karaoke.KaraokeNote`, `KaraokePitch`, `KaraokePitchSample`, `KaraokeScoreSnapshot`, `KaraokeStatus`, `KaraokeTrack` |
| `ui/dialog/CacheManagementDialog.java` | `exo.MediaSourceFactory` |
| `ui/dialog/MpvConfigCreateDialog.java` | `mpv.MpvConfigStore` |
| `ui/dialog/MpvConfigDialog.java` | `mpv.MpvConfigStore` |
| `ui/dialog/MpvCustomButtonDialog.java` | `mpv.MpvConfigStore` |
| `ui/dialog/TmdbVideoPlayerDialog.java` | `engine.PlaySpec`, `engine.PlayerEngine`, `exo.ExoUtil` |
| `ui/fragment/SettingAdFragment.java` | `IntroSkipKinds` |
| `ui/fragment/SettingPlayerFragment.java` | `lut.LutSetting`, `mpv.MpvConfigStore` |

**A 组引用类型频次：**

| 类型 | A 组内文件数 |
|---|---:|
| `mpv.MpvConfigStore` | **6** |
| `Source` | 2 |
| `IntroSkipKinds` | 2 |
| `lut.LutSetting` | 2 |
| 其余 13 个 | 各 1 |

### B 组：引用 `PlayerManager`（30 个）

**其中 13 个只 import `PlayerManager` 一个 player 类型**（其余有别的）：

`AudioActivity` / `VodPlayerControlController` / `DanmakuDialog` /
`DanmakuSearchDialog` / `DanmakuSearchInputDialog` / `DanmakuSettingDialog` /
`DanmakuSettingPanel` / `OffsetDialog` / `OffsetPanel` / `SubtitleDialog` /
`TitleDialog` / `VodPlayerUiController` / `VodPlayerUiHost`

带其它类型的 17 个里，最重的是：
`VideoActivityPhone`（22 个类型）、`VideoActivityTv`（21 个）、
`PlaybackActivity`（10 个）、`PlayerOsdController`（12 个）、
`TmdbDetailActivity`（7 个）。

## 三、`bean_history` 卡点取证（批次 0.3）

上一轮只写「两次尝试均编译失败」，没有证据。本次复现并抓到 javac 首行。

### 复现方法

把 `HistoryResumeCoordinator` 的参数类型从 `History` 改为 `HistoryView`
（它是「自身每次成员访问都在接口内」的候选之一），编译。

### javac 输出（首 4 条，逐字）

```
E:\gitwork\easytv\app\src\main\java\com\fongmi\android\tv\ui\activity\HistoryResumeCoordinator.java:52: 错误: 不兼容的类型: HistoryView无法转换为History
            TmdbDetailActivity.startFromOriginHistory(activity, history);
                                                                ^
E:\gitwork\easytv\app\src\main\java\com\fongmi\android\tv\ui\activity\HistoryResumeCoordinator.java:55: 错误: 不兼容的类型: HistoryView无法转换为History
        VideoActivity.startFromOriginHistory(activity, history);
                                                       ^
E:\gitwork\easytv\app\src\main\java\com\fongmi\android\tv\ui\activity\HistoryResumeCoordinator.java:61: 错误: 不兼容的类型: HistoryView无法转换为History
            if (NovelRouter.openHistory(activity, history, VodConfig.getCid(),
                                                  ^
E:\gitwork\easytv\app\src\main\java\com\fongmi\android\tv\ui\activity\HistoryResumeCoordinator.java:62: 错误: 不兼容的类型: HistoryView无法转换为History
                    () -> VideoActivity.startFromHistory(activity, history)));
                                                                   ^
```

### 证据说明什么

**错误不是「`HistoryView` 缺方法」，而是「`HistoryView` 传不进要求 `History` 的下游」。**

`HistoryResumeCoordinator` 自身对 `History` 的每一次访问都能在 `HistoryView` 里找到，
但它把这同一个对象继续传给四个要求 `History` 的方法。**收窄一个参数类型 =
必须同时收窄整条调用链的每一环**，这四环横跨 `ui/activity` 与 `ui/novel`。

### 批次 4 的重试方向（据此调整）

不再逐文件收窄参数类型（会沿调用链传染），改为二选一：
1. 先补 `HistoryView` 的缺口成员（实测缺失项：`getKey` / `isCurrentSourceAvailable` /
   `isCrossSourcePlayback` / `getSubtitleSourceObject` / `isNearEnding` / `getMode` 等），
   让「只读消费」的面真正够用；
2. 或对**叶子文件**（调用链末端、不再向下传 `History` 的文件）单独收窄。

## 四、批次 1 的搬类可行性（本次已实测的失败与修正）

尝试把零依赖 player 类型批量搬到 `:core/player` 时，遇到一串**类型成组**的阻断：

| 类型 | 阻断 |
|---|---|
| `diagnostic.PanEndpoint` → `PanProvider` | 同包依赖，需成组搬 |
| `PanEndpointParser` → `PanNetworkSafety` | 后者用 okhttp `Request` + guava `InetAddresses`，`:core` 需加两个依赖 |
| `karaoke.KaraokeNote` → `KaraokeNoteType` | 同包依赖，需成组搬 |
| `KaraokeScoreSnapshot` → `KaraokeGrade` | 后者被 `KaraokeTrackRepository`（依赖 `App`/`setting`/`utils`）使用 |
| `PlaybackTelemetry` → `PlaybackTrace` + `PlaybackAutoContext` | `PlaybackAutoContext` 依赖 `PlaybackRoute`（依赖 `setting`） |
| `PlaybackTrace` → `PlaybackDiagnosticSession` | 同包深度依赖 |

**结论：这批类不是「零依赖」，只是「零 `com.fongmi` import」——它们依赖同包的
其它 player 类，构成一个彼此纠缠的簇。** 上一轮的测量脚本只检查了
`^import com.fongmi`，漏掉了同包耦合。

那次搬迁已完整回退（`git reset --hard`），代码回到 `c81ee94` 状态。
**批次 1 需要改为「按簇搬」而不是「按类搬」**，且每次搬完必须编译验证。

## 五、批次 0 交付清单

| 项 | 状态 |
|---|---|
| `PlayerHandle` 删除 + `:core` 去掉 media3 依赖 | ✅ 编译通过 |
| 47 个文件逐文件分类（17 / 30） | ✅ 本文 §二 |
| `bean_history` javac 取证 | ✅ 本文 §三（4 条首行 + 行号） |
| 批次 1 的搬类阻断清单 | ✅ 本文 §四 |
| 指标未上升 | ✅ `java_lines` −154、`main` −2、`files` −1 |
