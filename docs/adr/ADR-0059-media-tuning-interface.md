# ADR-0059：第三个窄接口 `MediaTuning`（`ui_to_player 27 → 23`）

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T11-6
- **前置**：ADR-0056（`DanmakuPlayer` / `LutPlayer`）、ADR-0058（`bidir → 14`）

## Context

`bidir` 已达成本轮目标 14。`ui_to_player` 停在 27，需继续往 ≤18 压。

剩余 22 个文件里，方法数 ≤8 的有四个：

| 文件 | 方法数 | 方法集 |
|---|---:|---|
| `SubtitleDialog` | 2 | `setSubtitleStyle`, `supportsSubtitleStyle` |
| `TitleDialog` | 2 | `getCurrentMediaEditions`, `setTitle` |
| `OffsetPanel` | 4 | `getAudioOffsetMs`, `getTextOffsetMs`, `setAudioOffsetMs`, `setTextOffsetMs` |
| `VodPlayerControlController` | 3 | `haveDanmaku`, `isEmpty`, `setDanmakuEnabled` |

前三者方法集**互不重叠**，并集恰好 8 个方法、3 个真实调用点——
正好卡在规则 1 的门槛上（≤8 方法 且 ≥3 调用点）。

## Decision

新增 `playstate.MediaTuning`（8 方法），接入三个文件：

```java
boolean supportsSubtitleStyle();
void setSubtitleStyle(float textSize, float position);
List<MediaEdition> getCurrentMediaEditions();
void setTitle(MediaEdition edition);
long getAudioOffsetMs();
void setAudioOffsetMs(long offsetMs);
long getTextOffsetMs();
void setTextOffsetMs(long offsetMs);
```

**同一批里顺带接入 `OffsetDialog`**：它把 `player` 原样传给 `OffsetPanel`，
自身 0 次方法调用。`OffsetPanel` 改成 `MediaTuning` 后，`OffsetDialog` 的字段与
两个构造参数必须同型，否则编译不过——这是**必然的连带改动**，不是额外扩散。

## Consequences

| 指标 | 前 | 后 |
|---|---:|---:|
| `ui_to_player_files` | 27 | **22** |
| `bidirectional_pairs` | 14 | 14 |
| `bean_history_files` | 57 | 57 |
| `setting_static_callsites` | 801 | 801 |
| `approved-drift` | 0 | **0** |

**五个文件退出** `ui_to_player`：

| 文件 | 手法 |
|---|---|
| `SubtitleDialog` | `MediaTuning`（2 方法） |
| `TitleDialog` | `MediaTuning`（2 方法） |
| `OffsetPanel` | `MediaTuning`（4 方法） |
| `OffsetDialog` | 同批连带（它把 `player` 原样传给 `OffsetPanel`，必须同型） |
| `PlaybackRecoveryActivity` | 搬类：`PlaybackRecoveryMonitor` + `PlaybackRecoveryPolicy` → `playstate` |

`PlaybackRecoveryMonitor` / `PlaybackRecoveryPolicy` 一并搬走的理由：前者 import
`App`、`core.UiNavigationHooks`、`trace.PlaybackTrace`，后者零依赖；
实测 `playstate ↔ (root)`、`playstate ↔ trace` 在两个方向都是 0 条边，搬过去不新增对。
测试 `PlaybackRecoveryPolicyTest` 跟着搬到 `playstate` 包（它测包内可见的 `Target` record）。

`java_files` 2702 → 2703、`main_java_lines` 404,360 → 404,384（+24，接口声明），
按 ADR-0046 先例重冻。基线 `ui_to_player_files_max` 27 → 22。

## 已试并回退

**1. `CodecCapabilityDialog` → `MediaTuning`**：它看似只持有 `player` 不调用，
实际把 `player` 传给 `CodecCapabilityInspector.buildCurrentMediaReport(...)`——
真实类型依赖，不是纯持有。**已回退**（编译错误首行：

```
CodecCapabilityDialog.java:229: 错误: 不兼容的类型: MediaTuning无法转换为PlayerManager
```

）。

**2. `PlayerHelper` → `playstate`（并抽 `buildMetadata` 到新工厂）**：
这是本轮唯一还能让 `CastActivity` 退出的路径，实测确实做到了
（`ui_to_player 23 → 22`），但**代价是 `bidir` 14 → 15**：

```
NEW pairs: [('playstate', 'utils')]
   playstate.PlayerHelper -> utils.FileUtil        （getSubtitleMimeType / getShareUri）
   utils.HeaderPolicy     -> playstate.PlayerHelper（getUa）
```

两条消除尝试都失败：

- 把 `PlayerHelper.getSubtitleMimeType`（纯扩展名查表）的 5 个调用点改指
  `FileUtil` 后，`PlayerHelper` 仍需要 `FileUtil.getShareUri`（`FileProvider` 逻辑，
  依赖 `AppContext` 与 `Intent`，无法内联）；
- 把 `HeaderPolicy` 的 UA 取值内联成 `SettingSource.current().getString(SettingKeys.UA, "")`
  + `Util.getUserAgent(...)` 后，`utils → playstate` 确实消失，但
  `playstate → utils` 仍在。

按本轮记账规则「任何一个指标都不许上升」，**整次搬迁已 `git reset --hard` 完整回退**。
`ui_to_player 22` 的收益不足以抵偿 `bidir +1`。

## 为什么 `≤18` 仍未达成

剩余 22 个文件的真实方法数（用「只统计声明类型为 `PlayerManager` 的变量」口径重算）：

| 文件 | 方法数 |
|---|---:|
| `VodPlayerControlController` | 3 |
| `PanNetworkDiagnosticDialog` | 13 |
| `AudioMiniPlayer` | 14 |
| `AudioActivity` | 15 |
| `TrackDialog` | 20 |
| `LiveActivityPhone` | 27 |
| `CastActivity` | 29 |
| `LiveActivityTv` / `PlaybackActivity` | 32 |
| `PlayerOsdController` | 40 |
| `TmdbDetailActivity` | 44 |
| `VideoActivityTv` | 64 |
| `VideoActivityPhone` | 79 |

`VodPlayerControlController`（3 方法）方法集与任何其它文件都不重叠，
单接口只有 1 个调用点，**不满足规则 1**。

其余 12 个文件方法数在 13–79 之间，属于「实现播放器 UI」而非「使用播放器」，
指令 §5 允许保留并记账。

### 剩下 5 个非 `PlayerManager` 文件的阻断（逐个实测）

| 文件 | 依赖 | 阻断 |
|---|---|---|
| `CacheManagementDialog` | `exo.MediaSourceFactory.enforceCapacityNow()` | 该方法读写 `MediaSourceFactory` 的私有 `CACHE_CAPACITY_STATE` 与 `rebuildCacheLocked`，无法抽成独立门面 |
| `TmdbVideoPlayerDialog` | `engine.PlaySpec` / `engine.PlayerEngine` / `exo.ExoUtil` | 三者互相依赖（`PlaySpec` → `PlayerHelper`/`PlaybackRoute`，`PlayerEngine` → `PlaybackRoute`/`MpvLutShader`），是播放引擎核心簇 |
| `HomeActivityPhone` / `HomeActivityTv` | `player.Source` | `Source` → `player.extractor` 整个簇（9 个 extractor 类），搬 `Source` 必须搬整簇 |
| `CodecCapabilityDialog` | `PlayerManager`（真实类型传递） | 见上文「已试并回退」第 1 条 |

### 脚本误判的更正

初版扫描把任何名为 `player` 的变量都当成 `PlayerManager`，导致
`ControlDialogPhone` 被算成 9 个方法、`LiveDialog` 被算成 6 个。
实测这两个文件里的 `getText`/`setText`/`setVisibility`/`setOnClickListener`
是 **`binding.player`（一个 View）** 的方法。按声明类型重算后：

- `ControlDialogPhone` 真实调用 `PlayerManager` 只有 `getSpeed` / `setSpeed`（2 个）；
- `ui/dialog/LiveControlDialog` 根本不调用 `PlayerManager`（0 个）。

这两个文件因此无法组成「3 个调用点」的簇。

## Rollback

`git revert` 本提交：删除 `playstate/MediaTuning.java`，`PlayerManager` 去掉
`implements`，四个文件改回 `PlayerManager`，基线恢复。

## 验证

```
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac   # BUILD SUCCESSFUL
bash scripts/arch/dep-graph.sh   # ui_to_player 27→23, bidir 14
bash scripts/arch/guard.sh       # GUARD OK
bash scripts/arch/test-gate.sh   # 全量门禁
```
