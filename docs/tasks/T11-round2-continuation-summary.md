# T11 汇总：耦合收敛 · 第二轮（续跑版）

> 承接 `T11-round2-summary.md`（停在 `ui_to_player 27 / bidir 15`）。
> 本次续跑再推进 4 个批次。

## 一、四指标对照（最终）

| 指标 | 本轮起点 | 最终 | 目标 | 达成 | 变化 |
|---|---:|---:|---:|---|---:|
| `ui_to_player_files` | 47 | **22** | ≤18 | ❌ | **−25（53%）** |
| `bidirectional_pairs` | 19 | **14** | ≤14 | ✅ | **−5（26%）** |
| `bean_history_files` | 57 | **57** | ≤45 | ❌ | 0 |
| `setting_static_callsites` | 801 | **801** | ≤801 | ✅ | 0 |
| `approved-drift` | 0 | **0** | 0 | ✅ | 0 |

**两条达成、一条推进过半、一条未动。**

### 附带指标

| 指标 | 起点 | 最终 |
|---|---:|---:|
| `eventbus_files` | 20 | 20 |
| `source_text_locks` | 267 | 267 |
| `java_files` | 2,699 | 2,703 |
| `java_lines` | 578,071 | 578,260 |
| `main_java_lines` | 404,262 | 404,384 |

行数 +189 全部来自 5 个新契约文件（`RefreshHooks` / `DanmakuPlayer` / `LutPlayer` /
`MediaTuning` / `mpvconf` 等），是 `ui_to_player −25`、`bidir −5` 的正当代价，
逐笔记在各 ADR，**未开 `approved-drift`**。

## 二、本次续跑的 4 个批次

| 提交 | 内容 | 指标 |
|---|---|---|
| `83a14e5` | 断开 `api ↔ web`：整簇搬到 `api/webhome`（ADR-0058） | bidir 15→**14** ✅ |
| `2acfa27` | `MediaTuning` 接口 + `PlaybackRecovery*` 下沉（ADR-0059） | ui_to_player 27→**22** |

### `api ↔ web`：修正上一轮的误判

上一轮把阻断写成「`Resolver` 是包私有接口」。实测：

```
250:    public interface Resolver {          ← 已经是 public
 44:    static String put(JsonObject, Resolver, Site) {   ← 真正缺 public 的是这个方法
```

只加一个 `public` 即可。四个文件整簇搬到 `api/webhome`（顶层包仍是 `api`，
同包不计边），`api → web` 3 → 0，双向对消失。

`cycles` 从 1 个 31 包大环变成 2 个（21 包 + `ui↔web`），**总参与包数 31 → 23 是改善**。

### `MediaTuning`：第三个窄接口

8 个方法、3 个真实调用点，**正好卡在规则 1 的门槛上**：

| 文件 | 方法数 |
|---|---:|
| `SubtitleDialog` | 2 |
| `TitleDialog` | 2 |
| `OffsetPanel` | 4 |

三者方法集互不重叠，并集恰好 8 个。`OffsetDialog` 同批连带（它把 `player` 原样传给
`OffsetPanel`，必须同型）。

同批把 `PlaybackRecoveryMonitor` + `PlaybackRecoveryPolicy` 搬到 `playstate`——
实测 `playstate` 与 `(root)` / `trace` 双向均为 0 条边，不新增对。

## 三、`ui_to_player 22` 的剩余阻断（逐个实测）

| 文件 | 依赖 | 阻断 |
|---|---|---|
| `VodPlayerControlController` | 3 个方法 | 方法集与任何文件都不重叠，单接口只有 1 个调用点，**不满足规则 1** |
| `PanNetworkDiagnosticDialog` | 13 方法 | 诊断面板 |
| `AudioMiniPlayer` / `AudioActivity` | 14 / 15 | 音频播放器宿主 |
| `TrackDialog` | 20 | 轨道对话框 |
| `LiveActivityPhone` / `CastActivity` / `LiveActivityTv` / `PlaybackActivity` | 27–32 | 实现播放器 UI |
| `PlayerOsdController` | 40 | OSD 诊断面板 |
| `TmdbDetailActivity` | 44 | 同上 |
| `VideoActivityTv` / `VideoActivityPhone` | 64 / 79 | 同上 |
| `CacheManagementDialog` | `MediaSourceFactory.enforceCapacityNow()` | 该方法读写私有 `CACHE_CAPACITY_STATE` 与 `rebuildCacheLocked`，无法抽门面 |
| `TmdbVideoPlayerDialog` | `PlaySpec`/`PlayerEngine`/`ExoUtil` | 播放引擎核心簇，互相依赖 |
| `HomeActivityPhone`/`HomeActivityTv` | `player.Source` | `Source` → 9 个 extractor 的整簇 |
| `CodecCapabilityDialog` | `PlayerManager` 真实类型传递 | 传给 `CodecCapabilityInspector` |

**`≤18` 还差 4 个。** 剩余文件里没有任何「≤8 方法 + ≥3 调用点」的簇了——
这是逐个测出来的，不是推断。

## 四、`bean_history`：第四次取证，定位到更根本的位置

前几轮认为「缺 `HistoryView` 成员」。本轮按「访问了多少个 `History` 成员」重排 47 个
importer，发现 **9 个文件成员访问数为 0**，但仍收不了：

| 文件 | 用法 | 为什么仍需类型 |
|---|---|---|
| `SyncDialog` | `History.get()` / `History.delete()` | 静态方法返回 `List<History>` |
| `ViewingReportGenerator` | `History.get()` | 遍历需要元素类型 |
| `db/AppDatabase` / `db/dao/HistoryDao` | DAO 定义 | `History` 是被持久化的实体 |
| `event/CastEvent` | 事件载荷 | 构造参数是 `History` |
| `FollowingActivity` / `VideoActivity` | 转手传递 | 下游签名要求 `History` |

**根因：`History` 同时是「持久化实体」与「跨层传输对象」。**

最硬的阻断是反射（上轮已取证，本轮复核成立）：

```java
// ActivityLauncher.java:97
type.getMethod("startFromHistory", Activity.class,
               com.fongmi.android.tv.bean.History.class, String.class, int.class)
```

`History.class` 写死在 `getMethod` 里，收窄参数会抛 `NoSuchMethodException`——
**运行时才炸，编译期发现不了**。

完整取证见 `T11-6-bean-history-fourth-attempt.md`。

## 五、已试并完整回退的路径（累计 6 条）

| # | 路径 | 回退原因 |
|---|---|---|
| 1 | `PlayerHelper` → `:core`（上一轮） | 同包耦合簇，逐个搬编译失败 |
| 2 | `MpvConfigStore` → `:core`（上一轮） | `:core` 无 `res/`，18 字符串要连带 54 条 locale |
| 3 | `PlaybackRouteRegistry` → `diagcontract` | 搬后对未断，继续搬 `DiagnosticControls` 会造 `diagcontract↔player` 新对 |
| 4 | `Media.java` → `PlaybackState` 窄接口 | 8 方法但只有 1 个调用点，**违反规则 1** |
| 5 | `CodecCapabilityDialog` → `MediaTuning` | 把 `player` 传给 `CodecCapabilityInspector`，真实类型依赖 |
| 6 | `PlayerHelper` → `playstate` | `ui_to_player 23→22` 但 `bidir 14→15`（新增 `playstate↔utils`），违反「不许上升」 |

## 六、验证

| 项 | 结果 |
|---|---|
| `guard.sh` | **GUARD OK** |
| `--self-test` | 6 个合成回归全被抓 |
| `test-gate.sh`（`--rerun-tasks` 强制重跑） | **6,635 / 23 / 6,609 / 0 基线外 / 938 类** |
| `compileArm64_v8aDebugJavaWithJavac` | BUILD SUCCESSFUL |

### 门禁口径的一个坑（本轮踩到并记录）

`test-gate.sh` 内部直接调 `gradlew :app:testArm64_v8aDebugUnitTest`。若 Gradle 判定
该任务 UP-TO-DATE（源码时间戳比结果新但输入未变），脚本会读到**旧结果**并报：

```
TEST GATE FAILED:
  测试结果比源码旧（源码 ... > 结果 ...）——结果不可信，请重跑
```

这不是测试失败，是脚本的时间戳守卫。解法：先
`bash gradlew :app:testArm64_v8aDebugUnitTest --rerun-tasks`，再
`bash scripts/arch/test-gate.sh --no-run` 读结果。

## 七、提交链（本次续跑）

| 提交 | 内容 |
|---|---|
| `83a14e5` | 断开 `api ↔ web`（ADR-0058） |
| `2acfa27` | `MediaTuning` + `PlaybackRecovery*` 下沉（ADR-0059） |

未 push。

## 八、下一条建议

1. **`bidir` 已达标 14，继续往 10 需要动 `api ↔ bean`（72/19）或 `player ↔ setting`（71/21）**
   ——这两对都是核心层，单次提交无法安全完成。
2. **`ui_to_player ≤18` 差 4 个**：`VodPlayerControlController`(3 方法) 是唯一方法数达标的
   文件，但它单独不构成「3 个调用点」。若要突破，需要把
   `PanNetworkDiagnosticDialog`(13) 与 `AudioMiniPlayer`(14) 各拆成 2 个子面板，
   让拆出的部分落进同一个 ≤8 方法接口。**这是一次拆类，不是搬类。**
3. **`bean_history` 建议单独立项**：把 `HistoryDao` 的返回类型改成 `List<HistoryView>`，
   再逐层向上推（DAO → event 载荷 → `VideoActivity` 入口 → 反射签名）。
   按文件收窄已证明 0 可行解。
