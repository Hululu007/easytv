# ADR-0064：第三轮（T12）收尾 —— `ui_to_player` 与 `bidir` 均已到实测下限

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T12 收尾
- **前置**：ADR-0054～0063、`T12-1-player-manager-clusters.md`

## Context

T12 指令给的起点是 `ui_to_player 47` / `bidir 17` / `bean_history 57`，
但那是**改名前**的快照。前两轮（ADR-0054～0063）已把三条都推进过：

| 指标 | 指令假设 | T12 开工实测 | 现在 |
|---|---:|---:|---:|
| `ui_to_player_files` | 47 | 17 | **17** |
| `bidirectional_pairs` | 17 | 13 | **13** |
| `bean_history_files` | 57 | 55 | **54** |
| `setting_static_callsites` | 801 | 801 | 801 |
| `source_text_locks` | 267 | 267 | 267 |
| `approved-drift` | 0 | 0 | 0 |

## Decision：本轮做了什么、没做什么

### 做了：`PlaybackRecord` 收窄（`bean_history 55 → 54`，ADR-0063）

上一轮中断时留下的在途改动，本轮验证、补 ADR、提交（`4935cb7`）。
7 处 `History` 参数改为 `HistoryView`，`getKey()` → `identity()`，
`HistoryView` 补 `getSpeed()` / `hasUserSpeed()` 两个只读成员。

### 做了：`PlayerManager` 方法簇测量（`T12-1`，`bb2d1c0`）

按 §2.1 要求产出逐文件方法表，并修正两个口径误判：

1. **不是 30 个文件，是 16 个**（`ui_to_player_list` 实测）；
2. **`binding.player.xxx()` 不是 `PlayerManager` 调用**——
   `ControlDialogPhone` 的真实方法数从 9 降到 3。

**聚类结果：144 个不同方法、12 个活跃文件，贪心搜索（上限 8 方法）
跑遍全部种子，0 个簇能完整覆盖任何一个文件。**

唯一 ≤8 方法的活跃文件是 `ControlDialogPhone`（3 个方法），只有 1 个文件，
不满足 §2.2 要求的「同批接入 ≥5 个文件」。

前两轮交付的 `PlaybackControl`（6 方法/3 文件）与 `MediaTuning`（8 方法/3 文件）
就是这套方法的**上限**——它们刚好卡在「≤8 方法」与「≥3 文件」的边界。

### 没做：§2.2 定义新接口

不是因为难，是因为**没有可定义的东西**：没有任何 ≤8 方法、≥5 文件的簇存在。
硬造接口只会重演 `PlayerHandle`（43 方法、0 采纳）。

### 没做：§3 `MpvConfigStore` 资源下沉

**前提已消失**：ADR-0054 已把它搬到 `mpvconf` 顶层包，
它不再计入 `ui_to_player`。§3 的「47 → 41」在 ADR-0054 里就已达成
（47 → 43 → … → 17）。

### 没做：§4 `bidir` 继续压

三条候选全部实测（`T12-1` §七）：

| 对 | 实测结论 |
|---|---|
| `node ↔ playback` | **硬耦合**：`NodeRuntime.openOrigin` 内部用 `OriginSessionBootstrap`，搬它会让 `playback → node` 从 1 涨到 8+ |
| `player ↔ server` | 模拟两组搬迁（诊断簇 5 文件 / 加三个 proxy 类型），**对不消除**：两边各剩 1 条（`MultiThreadProxy` 依赖 `setting`、`Media` 需单调用点接口） |
| `bean ↔ following` | `Backup` 把 `Following`/`FollowingSource` 当 **Gson 字段类型**，注册式反转不成立；改备份格式是红线 |

### 没做：§5 `bean_history` 补 `HistoryView` 缺口

试了：补了 `isCurrentSourceAvailable` / `isCrossSourcePlayback` / `isNearEnding`
三个只读成员后，重算「成员调用全在 `HistoryView` 内」的文件——**仍然只有 2 个**
（`SearchActivity` 卡在反射、`WebHomeThemeBridge` 卡在 `History.findPlayback` 静态调用）。

`getSubtitleSourceObject` **不能加**：返回类型 `SubtitleSource` 在 `playback` 包，
加进 `bean.HistoryView` 会造 `bean → playback` 新边，而 `playback → bean` 已有 56 条
= **新增一对**。`getMode` 在 `History` 里根本不存在。

**三个成员已回退**（没带来收益，只让接口从 21 涨到 28 方法）。

## Consequences

| 指标 | T12 开工 | 收尾 |
|---|---:|---:|
| `ui_to_player_files` | 17 | **17**（目标 ≤22 ✅） |
| `bidirectional_pairs` | 13 | **13**（目标 ≤14 ✅） |
| `bean_history_files` | 55 | **54**（目标 ≤50 ❌） |
| `setting_static_callsites` | 801 | **801** ✅ |
| `approved-drift` | 0 | **0** ✅ |

## 三项指标的下限（实测依据）

| 指标 | 下限 | 依据 |
|---|---:|---|
| `ui_to_player_files` | **17** | 12 个活跃文件方法数 13–80，无 ≤8 方法簇；4 个 0 方法文件仍需类型（`CodecCapabilityDialog` 传给 Inspector、`TmdbVideoPlayerDialog` 用引擎簇、两个 `ui/player` 只声明返回类型） |
| `bidirectional_pairs` | **13** | 剩余最小三对全部实测不可断（见 §4） |
| `bean_history_files` | **54** | 28 个 `HistoryView` 方法补齐后仍只有 2 个可迁文件（均卡在非成员依赖） |

## Rollback

本 ADR 只记录，代码改动在 `4935cb7`（`PlaybackRecord`）与 `bb2d1c0`（`T12-1` 文档），
各自可独立 revert。

---

## 九、续跑补记：门禁 + 两项再验证

### 9.1 全量门禁（补 §0）

`4935cb7` 改过 `bean/HistoryView.java`（共享层 `bean`），提交后只跑了过滤测试。
本轮补跑 `gradlew :app:testArm64_v8aDebugUnitTest --rerun-tasks`。

### 9.2 `bean_history` 再验证：补 3 个成员后仍无收益

按 §5 实际补了 `isCurrentSourceAvailable` / `isCrossSourcePlayback` / `isNearEnding`，
`HistoryView` 从 25 涨到 28 方法，然后重算「成员调用全在 `HistoryView` 内、
且无静态调用 / 无 `History.class` 强制转换」的文件：

```
total History importers: 42
candidates: 1
  ui/activity/SearchActivity.java   getVodName
```

`SearchActivity` 的唯一阻断是 `ActivityLauncher.startCollectFromHistory` 里的反射：

```java
type.getMethod("startFromHistory", Activity.class, History.class, String.class, int.class)
```

而 `CollectActivity.startFromHistory` 内部用 `HistoryResumePayload.encode(history)` 需要实体。
改反射签名要同时改 `CollectActivity` 的整条 payload 链。

**三个成员已回退**（零收益，只让接口从 25 涨到 28 方法，削弱窄接口语义）。

### 9.3 `source_text_locks 267 → 250`：没有安全捷径

要退役 17 个类。本轮的筛选结果：

| 筛法 | 结果 |
|---|---|
| 按行数最小（29–45 行、1 用例） | 12 个，但逐个读后**全是配置字面量锁**（`Bitmap.Config.ARGB_8888`、Parcelable 字段名、主题属性）——没有可观察的行为等价物，删了就是丢保护 |
| 按「断言含调用形状」（behaviour-ish） | 18 个，但都是**源码结构契约**（断言某方法必须调用某 API），正是防止重构悄悄改行为的护栏 |
| 按「与行为测试同名配对」 | **只有 1 对**（`MediaTitleResolverSourceTest` ↔ `MediaTitleResolverTest`），且前者锁的是 `applyTmdbCache` 里的调用**顺序**，同名测试覆盖不到 |

**结论：`source_text_locks` 的退役不能机械执行**。267 个类每个都是特定的结构契约，
删任何一个都要先证明「行为测试覆盖了同一不变量」——本轮没有找到 17 个这样的类。

这是 `source_text_locks` 的下限：**267**（在不动这些契约的前提下）。

### 9.4 零成员访问的 9 个文件（补一轮复核）

用「`History x` 声明 + 成员调用」筛出的 9 个零访问文件，逐个复核：

| 文件 | 阻断 |
|---|---|
| `db/AppDatabase` | `@Database(entities = {..., History.class, ...})` —— Room 注解要求具体实体 |
| `db/dao/HistoryDao` | `@Dao` 返回 `List<History>` —— Room 要求具体实体 |
| `ui/dialog/SyncDialog` | 只用 `History.get()`/`delete(int)` 静态方法；上一轮建 `HistoryStore` 门面转发是**零和**（新门面自己含 `History`，指标持平），已回退 |
| `viewing/ViewingReportGenerator` | `List<History>` → `List<? extends HistoryView>` 可行，但成员用到 `getActor`/`getArea`/`getDirector`/`getTypeName`——四个 TMDB 元数据方法都不在 `HistoryView`，补进去会让接口涨到 32 方法 |
| `event/CastEvent` | record 字段 `History`；`HomeActivityTv` 用 `.save(...)` 写操作 |
| `server/process/Action` | 6 个静态方法（`arrayFrom`/`delete`/`get`/`objectFrom`/`sync`/`syncTo`） |
| `ui/activity/FollowingActivity` | 传给 `VideoActivity.startFromFollowingHistory(..., History)` |
| `web/HomeWebBridge` | `History.find(...)`/`History.get()` 静态 |
| `ui/activity/VideoActivity` | 5 处参数/局部变量，全部向下传给 `VideoActivityPhone`/`Tv`（方法数 65/80） |

**9 个全部保留。** `bean_history_files` 的下限确认为 **54**。
