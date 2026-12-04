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

### 2.1 不是 30 个文件，是 17 个

`ui_to_player_list` 实测 17 项（全部是真实文件，已用 `os.path.exists` 逐条核过）。
指令里的「30 个引用 `PlayerManager`」是**改名前**（`player` 包还有
`Source`/`MpvConfigStore`/`Lut*` 等）的数字。
17 项里有 13 个真正调用了方法，4 个只在**类型位置**出现（`CodecCapabilityDialog`/
`TmdbVideoPlayerDialog`/`VodPlayerUiController`/`VodPlayerUiHost`）。

### 2.2 `binding.player.xxx()` 不是 `PlayerManager` 的调用

初版脚本把任何名为 `player` 的接收者都算成 `PlayerManager`。实测修正后：

| 文件 | 修正前 | **修正后** | 被剔除的方法 |
|---|---:|---:|---|
| `ControlDialogPhone` | 9 | **3** | `getText`/`setText`/`getVisibility`/`setVisibility`/`setOnClickListener`/`setOnLongClickListener` —— 都是 **`binding.player`（一个 View）** 的方法 |

判定口径：只统计「声明类型是 `PlayerManager` 的变量」与「`player()`/`getPlayer()` 这类
返回 `PlayerManager` 的访问器」上的调用。

## 三、逐文件方法集（真实值）

测量脚本口径：先取**声明类型为 `PlayerManager` 的变量**（`PlayerManager x`、`public PlayerManager x()`）
与**静态调用**（`PlayerManager.foo()`），再对每个变量收集 `var.foo(`、`var().foo(` 两种形态，
最后与方法表求交剔除 `equals`/`getTitle`/`findViewById` 这类同名噪声。
`buildMetadata`/`getDuration`/`clear` 是 `static`，单独列在“静态调用”列。

| 文件 | 实例变量 | 静态调用 | 方法数 |
|---|---|---|---:|
| `ui/activity/VideoActivityPhone.java` | `current`, `danmakuManager`, `getControlPlayer`, `getSubtitlePlayer`, `manager`, `player` | `buildMetadata`, `getDuration` | 67 |
| `ui/activity/VideoActivityTv.java` | `danmakuManager`, `getSubtitlePlayer`, `manager`, `player` | `buildMetadata`, `getDuration` | 62 |
| `ui/activity/TmdbDetailActivity.java` | `getSubtitlePlayer`, `inlineControlDialogPlayer`, `player` | `getDuration` | 45 |
| `ui/custom/PlayerOsdController.java` | `diagnosticsSamplingPlayer`, `player` | — | 40 |
| `ui/dialog/TrackDialog.java` | `player` | — | 20 |
| `ui/activity/AudioActivity.java` | `manager` | `buildMetadata` | 16 |
| `ui/dialog/PanNetworkDiagnosticDialog.java` | `player` | — | 13 |
| `ui/activity/PlaybackActivity.java` | `manager` | `clear` | 10 |
| `ui/audio/AudioMiniPlayer.java` | `manager` | `buildMetadata` | 8 |
| `ui/dialog/phone/ControlDialogPhone.java` | `current`, `getControlPlayer`, `player` | — | 3 |
| `ui/dialog/tv/ControlDialogTv.java` | `player` | — | 2 |
| `ui/activity/LiveActivityPhone.java` | `getPlayer` | `buildMetadata` | 1 |
| `ui/activity/LiveActivityTv.java` | `getPlayer` | `buildMetadata` | 1 |
| `ui/dialog/CodecCapabilityDialog.java` | `player` | — | 0 |
| `ui/dialog/TmdbVideoPlayerDialog.java` | — | — | 0 |
| `ui/player/VodPlayerUiController.java` | `getPlayer`, `player` | — | 0 |
| `ui/player/VodPlayerUiHost.java` | — | — | 0 |

> `PlaybackActivity` 只有 10 是因为 `player` 字段的 28 个用法**分散在子类**里；
> 父类自身只直接调 9 个（`manager`）+ `clear` 静态。这张表按“文件内可见的用法”计，
> 与按“继承后的可用面”计是两回事，后者才解释为什么子类能飙到 60+。

## 四、聚类结果：没有 ≤8 方法的簇能覆盖任何文件

用贪心搜索（种子 = 每个方法，每次加入使「被完整覆盖文件数」增益最大的方法，
上限 8 个方法）跑遍全部 125 个不同方法：

**结果：0 个簇能完整覆盖任何一个文件。**

原因：唯一一个方法数 ≤8 的活跃文件是 `ControlDialogPhone`（3 个方法：
`getSpeed`/`isReleased`/`setSpeed`），其余 12 个活跃文件方法数在 **13–67** 之间。

### 4.1 变量粒度复核（决定性证据）

文件粒度会被“一个大文件里有很多互不相干的小用法”污染，因此又按**变量粒度**复核了一遍：
把每个 `(文件, 变量)` 对单独取出，看它的**全部**用法是否落在某个候选接口内。
只有当某个变量的所有调用都在接口里，才能把该变量的声明类型换成接口——否则编译不过。

| `(文件, 变量)` | 方法数 | 方法集 |
|---|---:|---|
| `PlaybackActivity.player` | 28 | `getAssSession`/`getSubtitleSession`/`publishPlaybackDecision`/`setLutAllowed`/`start`… |
| `VideoActivityPhone.player` | 63 | 播放页全量 |
| `VideoActivityTv.player` | 60 | 播放页全量 |
| `TmdbDetailActivity.player` | 45 | 详情页内嵌播放全量 |
| `PlayerOsdController.player` | 40 | 40 项诊断指标 |
| `TrackDialog.player` | 20 | 轨道 + 二级字幕 + `rebuildAudioPipeline` |
| `AudioActivity.manager` | 15 | 播放结果/seek/循环/元数据 |
| `PanNetworkDiagnosticDialog.player` | 13 | 13 项诊断指标 |
| `PlaybackActivity.manager` | 9 | 受限子集 |
| `AudioMiniPlayer.manager` | 7 | 结果/元数据/播放态 |
| `VideoActivityPhone.manager` | 6 | 弹幕 + 轨位 |
| `ControlDialogPhone.player` | **2** | `getSpeed`/`setSpeed` |
| `ControlDialogPhone.current` | **1** | `isReleased` |
| `ControlDialogTv.player` | **2** | `getSpeed`/`setSpeed` |
| `VideoActivity{Phone,Tv}.manager` / `danmakuManager` | 1–3 | 弹幕三件套 |

贪心搜索（8 方法上限）在**变量粒度**上的最好结果：**完整覆盖 2 个变量、2 个文件**
（`ControlDialogPhone.player` + `ControlDialogTv.player`，都是 `getSpeed`/`setSpeed`）。
`getSpeed`/`setSpeed` 之外任何一个高频方法（`getDuration`/`isReleased`/`getKey`/`getPosition`）
加进来都不能再完整覆盖第三个变量——因为第三小的 `VideoActivityTv.manager` 要
`addDanmaku`+`getPlaybackTraceId`+`setDanmaku`，而 `AudioMiniPlayer.manager` 要
`getCurrentResult`/`getMetadata`/`getPlaybackState`/`getCurrentMediaItem`，
两者的并集已经超过 8。

**所以阻断不在「文件方法数多」，而在「每个变量都被当作全功能播放入口使用」。**

### 4.1b 逃逸复核：真正可接入的只剩 2 个变量

上面 4.1 只看了**方法调用面**，漏了一种情况：变量虽然自己只调 2 个方法，
但它被**作为实参传给别处**（`PanNetworkDiagnosticDialog.show(activity, current)`），
接收方要 `PlayerManager` 具体类型——这时把声明类型换成接口就编译不过。

于是重扫一遍，对每个 `(文件, 变量)` 追加两条逃逸判定：
①变量出现在实参位置（`(v,` / `, v)`）；②`return v;` 且所在方法声明返回 `PlayerManager`。

| 文件 | 变量 | 方法数 | 逃逸 | 结论 |
|---|---|---:|---|---|
| `ui/dialog/tv/ControlDialogTv` | `player` | 2 | 否 | **可接入** |
| `service/PlaybackService` | `manager` | 2 | 否 | **可接入**，但见 4.3 |
| `ui/dialog/phone/ControlDialogPhone` | `player` | 2 | **是** | 传给 `PanNetworkDiagnosticDialog.show`，不可 |
| `ui/dialog/phone/ControlDialogPhone` | `current` | 1 | **是** | 同上，不可 |
| `ui/activity/VideoActivityTv` | `manager` | 3 | **是** | 传给 `searchAutoDanmaku(...)`，不可 |
| `ui/activity/VideoActivityTv` | `danmakuManager` | 1 | **是** | 传给 `AutoDanmakuToken` 构造器，不可 |
| `ui/activity/VideoActivityPhone` | `manager` / `current` / `danmakuManager` | 6/3/1 | **是** | 同上，不可 |
| `ui/audio/AudioMiniPlayer` | `manager` | 7 | 否 | 方法数是 7，但见 4.2 的集合约束 |
| `ui/custom/PlayerOsdController` | `diagnosticsSamplingPlayer` | 1 | 否 | 只有一个 setter，构不成簇 |

**结论收紧：`PlaybackControl` 只有 2 个真正可接入的变量（`ControlDialogTv.player`、
`PlaybackService.manager`），`MediaTuning` 是 0。**

### 4.2 已交付接口的真实接入清单

| 接口 | 方法数 | 真实接入文件（不含接口自身与 `PlayerManager`） | 计数 |
|---|---:|---|---:|
| `playstate.PlaybackControl` | **6** | `ui/controller/VodPlayerControlController` | **1** |
| `playstate.MediaTuning` | **8** | `ui/dialog/SubtitleDialog`、`ui/dialog/TitleDialog`、`ui/dialog/OffsetPanel`、`ui/dialog/OffsetDialog` | **4** |

两者的方法数都满足 §2.2 的「≤8」，但接入文件数分别是 1 和 4，**都没到 5**。

### 4.3 为什么补不到 5

| 想补的文件 | 卡在哪 |
|---|---|
| `ControlDialogTv` | 唯一真正可接入的（2 方法、无逃逸）。接进去之后 `PlaybackControl` 到 **2 个文件**——仍差 3 |
| `ControlDialogPhone` | `player`/`current` 都逃逸到 `PanNetworkDiagnosticDialog.show(activity, current)`（13 方法），**不可接入** |
| `PlaybackService` | `manager` 只有 2 个用法（`isReleased`/`isEmpty`），但它是 `PlayerManager` 的**持有者**（`player = new PlayerManager(this)`）。把 `manager` 这个局部变量降窄**技术上可行**，可它只是 `PlaybackExitPolicy` 一行的入参，属于「为零收益加抽象」 |
| `SubtitlePlaybackSession`（`subtitle` 包） | 除 `isReleased` 还要 `setSub`/`setSubtitleApplyListener`/`getLastKnownDurationMs`/`getCurrentResult`，超出 `MediaTuning`；且它不在 `ui` 包，降了也**不改变** `ui_to_player` |
| `VodPlayerUiHost` / `VodPlayerUiController` | 只在**类型位置**出现（`PlayerManager player()` 的返回类型、匿名实现），没有调用点可换 |
| 其余 12 个活跃文件 | 每个变量的用量都在 13–63 个方法，或有逃逸，任何 ≤8 方法接口都装不下 |

## 五、本批结论

1. **§2 的退出条件已达成**：`ui_to_player_files = 17 ≤ 27`（理想 ≤22 也已达成）。
2. **`§2.2` 的「定义 2–3 个接口、每个接入 ≥5 文件」在本轮不可执行**。
   证据分三层，都已实测：
   - **文件粒度**：125 个方法 × 17 个文件，贪心搜索 0 个簇能完整覆盖任何文件；
   - **变量粒度**：8 方法接口最多完整覆盖 2 个变量、2 个文件；
   - **逃逸复核**：把「变量被当实参传出」也算进来后，`PlaybackControl` 只剩
     **2 个真正可接入的变量**（`ControlDialogTv.player`、`PlaybackService.manager`），
     `MediaTuning` 剩 **0** 个。
3. 前两轮交付的两个窄接口就是这套方法的**上限**：它们卡在「≤8 方法」边界上，
   而接入面只到 1 和 4。
4. 唯一能让接入数增加的写法是**把接口做成 Activity 的正式契约**——
   即 `PlaybackActivity.player()` 的返回类型改成接口、7 个子类实现。
   但那要求接口覆盖 `PlaybackActivity` 自己的 28 个用法
   （`getAssSession`/`publishPlaybackDecision`/`setLutAllowed`…），**必然突破 8 方法**；
   若只覆盖其中 8 个，则 `PlaybackActivity` 里剩下的 20 个调用点仍需具体类，
   返回类型只能保持 `PlayerManager`——接口接不进去。

**「≤8 方法」与「≥5 文件」在 `PlayerManager` 这 17 个调用方上是互斥的。**
不是没试，是两个约束要求的粒度不同：接口要求「每个使用者的用法都窄」，
而这个代码库里每个使用者都要几十项播放状态与控制。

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
| `node ↔ playback` | 2/1 | 跨进程生命周期协作 —— **已具名为硬耦合，见 ADR-0076** |
| `player ↔ server` | 4/4 | 双向各剩 1 条，均需改 `setting` 依赖或造单调用点接口 |
| `bean ↔ following` | 7/13 | 备份 JSON 数据结构 |
| 其余 10 对 | 16–91 | 核心层（`api↔bean` 89/19、`player↔setting` 67/21 等） |

§4 要求「允许放弃 `node ↔ playback`，但要在 ADR 里写清放弃了什么、下限是多少」——
已交付：`docs/adr/ADR-0076-node-playback-hard-coupling.md`。
该 ADR 记录了三件事：放弃的具体动作（不建中立模块、不造 `NodeRuntime` 窄接口）、
为什么搬不动（搬 `OriginSessionBootstrap` 只是把这一对换成与新模块的双向引用；
`NodeRuntime` 有 50+ 处引用，造接口对「包对是否存在」零收益）、以及下限 13 的完整构成表。

`api ↔ player` 与 `bean ↔ event`——**实测已不存在**（只剩单向边：
`player → api` 7 条、`event → bean` 4 条，反向为 0，不构成双向对）。
指令 §4 表格里的那两行是过时数据。本批能动的只有 `node ↔ playback`，已由 ADR-0076 判死。
