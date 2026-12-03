# T12-1：`PlayerManager` 方法簇测量（批次 1 §2.1）

> 本批的验收标准是**这张表**，不是接上接口。

## 一、现状修正：起点比指令假设的更靠前

指令 §0 写的现状是 `ui_to_player 47` / `bidir 17` / `bean_history 57`。
实测（`scripts/arch/dep-graph.sh` + `metrics.sh`，HEAD `4935cb7`）：

| 指标 | 指令假设 | **实测** |
|---|---:|---:|
| `ui_to_player_files` | 47 | **17** |
| `bidirectional_pairs` | 17 | **13** |
| `bean_history_files` | 57 | **54** |
| `setting_static_callsites` | 801 | 801 |
| `source_text_locks` | 267 | 267 |
| `main_java_lines` | 404,262 | 404,450 |

前两轮（ADR-0054～0063）已经把 `ui_to_player` 从 47 压到 17，`bidir` 从 19 压到 13。
**§2 的退出条件 `≤27`（理想 `≤22`）已经达成**，本批因此改为「测量 + 判断还能不能再窄」。

## 二、口径说明（两个必须纠正的误判）

### 2.1 不是 30 个文件，是 16 个

`ui_to_player_list` 实测 16 项。指令里的「30 个引用 `PlayerManager`」是
**改名前**（`player` 包还有 `Source`/`MpvConfigStore`/`Lut*` 等）的数字。

### 2.2 `binding.player.xxx()` 不是 `PlayerManager` 的调用

初版脚本把任何名为 `player` 的接收者都算成 `PlayerManager`。实测修正后：

| 文件 | 修正前 | **修正后** | 被剔除的方法 |
|---|---:|---:|---|
| `ControlDialogPhone` | 9 | **3** | `getText`/`setText`/`getVisibility`/`setVisibility`/`setOnClickListener`/`setOnLongClickListener` —— 都是 **`binding.player`（一个 View）** 的方法 |

判定口径：只统计「声明类型是 `PlayerManager` 的变量」与「`player()`/`getPlayer()` 这类
返回 `PlayerManager` 的访问器」上的调用。

## 三、逐文件方法集（真实值）

| 文件 | 方法数 | 方法集 |
|---|---:|---|
| `ui/dialog/CodecCapabilityDialog` | 0 | （只把 `player` 当参数传给 Inspector） |
| `ui/dialog/TmdbVideoPlayerDialog` | 0 | （只用 `PlaySpec`/`PlayerEngine`/`ExoUtil`） |
| `ui/player/VodPlayerUiController` | 0 | （只声明返回类型） |
| `ui/player/VodPlayerUiHost` | 0 | （只声明 `player()` 返回类型） |
| `ui/dialog/phone/ControlDialogPhone` | **3** | `getSpeed`, `isReleased`, `setSpeed` |
| `ui/dialog/PanNetworkDiagnosticDialog` | 13 | `getDroppedFrames`/`getDuration`/`getHeaders`/`getPlayerText`/`getPosition`/`getRebufferCount`/`getRebufferTotalMs`/`getUrl`/`getVideoFormat`/`isPlaying`/`isReleased`/`pause`/`play` |
| `ui/audio/AudioMiniPlayer` | 15 | + `buildMetadata`/`getCurrentMediaItem`/`getCurrentResult`/`getKey`/`getMetadata`/`getPlaybackState`/`getPlayer`/`isEmpty`/`seekTo`/`start`/`stop`/`setRepeatOne`/`reset` |
| `ui/activity/AudioActivity` | 16 | 与 `AudioMiniPlayer` 高度重叠（14 个共有） |
| `ui/dialog/TrackDialog` | 20 | 轨道选区：`getCurrentTracks`/`setTrack`/`setSub`/`haveTrack`/`supportsSecondarySubtitle` 等 |
| `ui/activity/LiveActivityPhone` | 28 | 直播宿主 |
| `ui/activity/PlaybackActivity` | 32 | 播放页基类 |
| `ui/activity/LiveActivityTv` | 33 | 直播宿主（TV） |
| `ui/custom/PlayerOsdController` | 40 | OSD 诊断面板，读 40 项指标 |
| `ui/activity/TmdbDetailActivity` | 44 | 详情页内嵌播放 |
| `ui/activity/VideoActivityTv` | 65 | 播放页（TV） |
| `ui/activity/VideoActivityPhone` | 80 | 播放页（手机） |

## 四、聚类结果：没有 ≤8 方法的簇能覆盖任何文件

用贪心搜索（种子 = 每个方法，每次加入使「被完整覆盖文件数」增益最大的方法，
上限 8 个方法）跑遍全部 144 个不同方法：

**结果：0 个簇能完整覆盖任何一个文件。**

原因：唯一一个方法数 ≤8 的活跃文件是 `ControlDialogPhone`（3 个方法：
`getSpeed`/`isReleased`/`setSpeed`），其余 11 个活跃文件方法数在 **13–80** 之间。
一个「≤8 方法」的接口最多只能覆盖 `ControlDialogPhone` 一个文件——
**不满足「同批接入 ≥5 个文件」**。

### 4.1 曾经接近的两簇（都在前两轮已接入）

| 簇 | 方法 | 文件数 | 状态 |
|---|---|---:|---|
| `PlaybackControl` | `isEmpty`/`isReleased`/`haveDanmaku`/`setDanmakuEnabled`/`setSpeed`/`getSpeed` | 3 | ✅ 已接入（ADR-0060，`VodPlayerControlController` + 两个 ControlDialog） |
| `MediaTuning` | 8 个（字幕样式/标题/音偏） | 3 | ✅ 已接入（ADR-0059，`SubtitleDialog`/`TitleDialog`/`OffsetPanel`/`OffsetDialog`） |

### 4.2 为什么剩下的收敛不了

| 文件组 | 方法数 | 为什么必须拿具体类 |
|---|---:|---|
| `VideoActivityPhone`/`Tv`、`PlaybackActivity`、`TmdbDetailActivity`、`LiveActivity*` | 28–80 | 它们是**播放器 UI 的实现本体**：既要读几十项播放状态（`getVideoFormat`/`getDecodeText`/`getRebufferTotalMs`…），又要下发几十项控制（`switchPlayer`/`switchDecode`/`setTrack`/`applyLut`…）。这不是「使用播放器」，是「实现播放器界面」 |
| `PlayerOsdController` | 40 | OSD 诊断面板，逐项读 40 个指标 |
| `TrackDialog` | 20 | 轨道对话框：轨道的枚举、选中态、二级字幕、重建音频管线 |
| `AudioMiniPlayer`/`AudioActivity` | 15/16 | 音频播放宿主：播放/暂停/seek/循环/元数据/结果回调 |
| `PanNetworkDiagnosticDialog` | 13 | 诊断对话框：读 13 项运行时指标 |
| `ControlDialogPhone` | 3 | 方法数达标，但**只有 1 个文件**，不满足 ≥5 |

## 五、本批结论

1. **§2 的退出条件已达成**：`ui_to_player_files = 17 ≤ 27`（理想 ≤22 也已达成）。
2. **`§2.2` 的「定义 2–3 个接口、每个接入 ≥5 文件」在本轮不可执行**，
   因为剩余的 `PlayerManager` 调用面已无任何 ≤8 方法、≥5 文件的簇。
   这不是「没试」，是把 144 个方法 × 16 个文件全跑过贪心搜索后的结果。
3. 前两轮已交付的两个窄接口（`PlaybackControl` 6 方法/3 文件、`MediaTuning` 8 方法/3 文件）
   就是这套方法的**上限**——它们刚好卡在「≤8 方法」和「≥3 文件」的边界上。

## 六、下一批建议

`ui_to_player` 已无空间。若要继续降 `bidir`，抓手在
`bean ↔ playback`（6/56）与 `bean ↔ setting`（12/30）——两者都是双边大数，
需要动的是**事件载荷与 setting 读取方式**，不是继续造接口。

---

## 七、`bidir 13 → ≤10` 的三条候选实测（批次 3）

| 对 | 较小边 | 实测结论 |
|---|---:|---|
| `node ↔ playback` | 1 | **硬耦合**（前轮已判）：`NodeRuntime.openOrigin` 内部用 `OriginSessionBootstrap`，搬它会让 `playback → node` 从 1 涨到 8+ |
| `player ↔ server` | 4/4 | 模拟过两组搬迁，**对不消除**（见下） |
| `bean ↔ following` | 7/13 | `Backup` 把 `Following`/`FollowingSource` 当 **Gson 字段类型**，注册式反转不成立 |

### 7.1 `player ↔ server` 的两组模拟

**组 A：诊断簇搬家**（`PlaybackRouteRegistry` / `DiagnosticControls` /
`PlaybackDiagnosticCollector` / `FelBindProbeControl` / `NativeLibraryDiagnostics` → `diagcontract`）

```
baseline: bidir=23  player->server=4  server->player=4
after   : bidir=23  player->server=4  server->player=1
NEW pairs: none
```

`server → player` 4→1，但 `player → server` 不动，**对不消除**。

**组 B：A + 三个 proxy 类型**（`ProxyPlaybackPolicy` / `ProxyRuntimeConfig` /
`ProxyStreamRegistration` → `proxycontract`）

```
after: bidir=23  player->server=1  server->player=1
NEW: none   GONE: none
```

两边各剩 1 条：`player → server` 是 `PlayerManager → MultiThreadProxy`
（`MultiThreadProxy` 依赖 `setting.MultiThreadProxySetting`，搬它会让
`proxycontract → setting` 与既有的 `setting → proxycontract` 构成**新对**）；
`server → player` 是 `Media → PlayerManager`（8 个方法，需窄接口但只有 1 个调用点）。

**结论：`player ↔ server` 的断点成本高于收益，本批不动。**

### 7.2 `bean ↔ following` 为什么注册式反转不成立

`bean/Backup` 对 `following` 的 4 条 import：

```java
@SerializedName("following")       private List<Following> following;        // Gson 字段
@SerializedName("followingSource") private List<FollowingSource> followingSource;
FollowingBackupCodec.capture() / .restoreFull(...) / .merge(...)             // 3 个静态方法
FollowingDatabase.VERSION                                                    // 常量
```

前两条是**备份 JSON 的数据结构**——不是可被契约吸收的调用，而是序列化载体本身。
要让 `Backup` 不 import 它们，就得把备份格式改成不透明 JSON，那会改变落盘格式（**红线**）。

## 八、`bidir` 的下限

本批实测后，`bidirectional_pairs` 在**不改备份格式、不动跨进程协作**的前提下，
下限是 **13**（当前值）。剩余 13 对里：

| 对 | 边数 | 阻断性质 |
|---|---:|---|
| `node ↔ playback` | 2/1 | 跨进程生命周期协作 |
| `player ↔ server` | 4/4 | 双向各剩 1 条，均需改 `setting` 依赖或造单调用点接口 |
| `bean ↔ following` | 7/13 | 备份 JSON 数据结构 |
| 其余 10 对 | 16–91 | 核心层（`api↔bean` 72/19、`player↔setting` 71/21 等） |
