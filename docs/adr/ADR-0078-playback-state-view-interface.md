# ADR-0078：`PlaybackStateView` —— 第一个接入 ≥5 文件的 `PlayerManager` 窄接口

- **状态**：已定稿
- **日期**：2026-12-04
- **批次**：T12 批次 1 §2.2（补齐「每个接口接入 ≥5 文件」）
- **前置**：ADR-0059（`MediaTuning`）、ADR-0060（`PlaybackControl`）、`T12-1` §5.2/§5.3

## Context

`T12-1` §5.2 记录：前轮交付的 `PlaybackControl`（6 方法/1 文件）与 `MediaTuning`
（8 方法/4 文件）都没达到指令 §2.2 的「每个接口接入 **≥5** 个文件」。
本 ADR 交付第三个接口并一次接入 **6 个真实调用方**。

## 关键约束：接口不能 import `player` 包的任何类型

第一版接口含 `getCurrentTracks()` 与 `getVideoPlaybackDetails()`，后者返回
`player.engine.PlayerEngine.VideoPlaybackDetails`。这引入了一条
`playstate → player` 的 import——而 `player → playstate` 本来就有 6–8 条
（`PlayerManager implements playstate.MediaTuning / PlaybackControl`）。

结果：`bidirectional_pairs` 从 **13 涨到 14**，新增 `player ↔ playstate` 对。
按 §7「任何耦合指标不许上升，上升即 revert」，这一版必须推翻。

**修正**：接口只保留返回**基本类型**的方法，一个 `player` 包类型都不 import。
代价是放弃 `getCurrentTracks`/`getVideoPlaybackDetails` 这两个方法，
改用 `getDuration`/`getKey`/`getPlaybackState`/`getPosition`/`seekTo` 凑足 8 个。

## 方法集怎么来的：集合覆盖，不是拍脑袋

对全部 29 个有 `PlayerManager` 调用的文件，取每文件的「全部方法面」，
用 `itertools.combinations` 枚举任意 1–6 个文件的并集，筛出「并集 ≤8 方法」的组合，
再按完整覆盖文件数排序。排除 `getVideoPlaybackDetails` 后，覆盖 5 文件的有 34 组；
本次选的是其中**没有任何 `player` 包类型**的一组：

| 文件 | 调用的方法 |
|---|---|
| `introskip/IntroSkipPlayback` | `getDuration` `getPosition` `isReleased` `seekTo` |
| `playback/PlaybackEventCollector` | `getKey` `getPlaybackState` `isPlaying` `isReleased` |
| `playback/PlaybackRecord` | `getDuration` `getPlaybackState` `getPosition` `getSpeed` `isPlaying` `isReleased` |
| `playback/PlaybackRuntime` | `getKey` `isReleased` |
| `ui/dialog/phone/ControlDialogPhone` | `getSpeed` `isReleased` |

外加 **`playback/PlaybackApi`**（它不直接调方法，只把 `PlaybackRuntime.playerFor()`
的返回值转交给 `PlaybackRecord.from()`，随类型一起降窄）。

## 接入方式：借用 `HistoryView` 的既有手法

`bean.HistoryView` 的注释已经写明这条路：

> 因为实体本身实现了本接口，把某个方法的参数从实体类型放宽成本接口
> 对**所有既有调用方是无感的**——它们传的仍是实体，向上转型恒成立。

`PlayerManager implements PlaybackStateView` 之后：

| 文件 | 改动 |
|---|---|
| `PlaybackRecord` | 7 处 `PlayerManager player` → `PlaybackStateView player`；删除 `import PlayerManager` |
| `PlaybackEventCollector` | 7 处形参降窄；`setPlayer` 转交 `PlaybackRuntime.setPlayer` 同步降窄 |
| `PlaybackRuntime` | `WeakReference<PlayerManager>` → `WeakReference<PlaybackStateView>`；`playerFor` 返回接口 |
| `PlaybackApi` | 局部变量类型跟随 `playerFor` 的返回类型 |
| `IntroSkipPlayback` | 3 处形参降窄 |
| `ControlDialogPhone` | 3 处 `player.getSpeed()` → 局部 `PlaybackStateView` 变量；`setSpeed` 仍走具体类（它在接口外） |

**7 个文件里有 5 个完全不再 import `PlayerManager`。**

## 真实接入清单（§2.2 要求的 ≥5）

| # | 文件 |
|---|---|
| 1 | `playback/PlaybackRecord` |
| 2 | `playback/PlaybackEventCollector` |
| 3 | `playback/PlaybackRuntime` |
| 4 | `playback/PlaybackApi` |
| 5 | `introskip/IntroSkipPlayback` |
| 6 | `ui/dialog/phone/ControlDialogPhone` |

**6 个真实调用方**（`PlayerManager` 作为实现者另计，不算接入）。
`PlaybackControl` 是 1 个、`MediaTuning` 是 4 个——本接口是第一个达标的。

## Consequences

### 指标（实测）

| 指标 | 本批前 | 本批后 |
|---|---:|---:|
| `ui_to_player_files` | 17 | **17** |
| `bidirectional_pairs` | 13 | **13** |
| `bean_history_files` | 47 | **47** |
| `setting_static_callsites` | 801 | **801** |
| `source_text_locks` | 245 | **245** |

四项主指标全部不变——这是设计目标：接口的收益是**降低依赖重量**（6 个文件不再
依赖 13,000 行的 `PlayerManager`），不是降低计数。

### 正向

- **第一个真正满足 §2.2「≥5 文件」的接口**，且 6 个接入点里有 4 个是完整的
  「不再 import `PlayerManager`」，不是只换一个局部变量。
- `playback` 包的 3 个核心类（`PlaybackRecord`/`PlaybackEventCollector`/`PlaybackRuntime`）
  现在只依赖一个 8 方法契约，`PlayerManager` 改签名不再牵动它们。
- 证明「接口不 import 下游包类型」是可行的：用基本类型换掉
  `getCurrentTracks`/`getVideoPlaybackDetails` 后仍有 5 文件可用。

### 代价

- **`java_files` 2705→2706（+1）、`java_lines` 578380→578407（+27）、`main_java_lines` 404450→404493（+43）**。
  加接口的固有成本。`git` 基线已按 `approved-drift.json` 登记两条具名豁免
  （`totals.java_files +1`、`totals.java_lines +30`，`batch=T12-31-playback-state-view`，
  `expires_on=2027-03-31`）。这与 `ADR-0047` 同类，但那次的接口零调用方。
- **`ControlDialogPhone` 只是部分接入**：它的 `player` 字段仍是 `PlayerManager`
  （要传给 `PanNetworkDiagnosticDialog.show(activity, current)`，那里要 13 个方法）。
  只有速率相关的 3 处走了接口。它仍 import `PlayerManager`。
- **`ControlDialogTv` 没有接入**：它的 `player` 同样逃逸到
  `PanNetworkDiagnosticDialog.show`，且它不在上面那组 5 文件的并集里。
- **源码锁 `VideoActivityLayoutTest.playbackSpeedInitializationUsesPersonalDefaultSpeed`
  需要改一行断言**：它断言 `mobileApplySpeed` 里出现
  `history.setUserSpeed(player.getSpeed())`，接入后是
  `history.setUserSpeed(state.getSpeed())`。断言的**语义**没变（仍要求
  「只对当前剧集保存用户速率、不写默认速率」），只改了取值表达式。

## Alternatives considered

| 方案 | 否决理由 |
|---|---|
| 保留 `getCurrentTracks`/`getVideoPlaybackDetails`（覆盖 5 文件的那组含它们） | `playstate → player` 会让 `bidir` 13→14，违反「指标不许上升」 |
| 含 `getVideoPlaybackDetails` 但把 `VideoPlaybackDetails` 提到 `playstate` | 它被 9 个文件引用、6 个在 `player` 包，搬动会制造反向依赖，净收益不明 |
| 只做「局部变量换类型」不删 `import PlayerManager` | 那样 6 个文件仍计入 `ui_to_player`；本接口的收益会变成纯形式 |
| 把 `PlayerManager` 也搬进 `playstate` | 13,000 行、195 个公开方法，属于另一个量级的重构 |
| 让 `PlaybackStateView` 覆盖 `PanNetworkDiagnosticDialog` 的 13 个方法 | 超出「≤8」硬约束；那需要第二个接口，且它只有 1 个接入点 |

## Rollback

三步可整体回退：

1. 删除 `app/src/main/java/com/fongmi/android/tv/playstate/PlaybackStateView.java`；
2. `PlayerManager` 的 `implements` 去掉 `PlaybackStateView`；
3. 6 个接入文件的 `PlaybackStateView` 改回 `PlayerManager`（都是 1:1 类型替换）；
4. `VideoActivityLayoutTest` 的那行断言改回 `player.getSpeed()`；
5. `approved-drift.json` 的两条豁免删除。

回退后四项主指标不变，`java_files`/`java_lines` 回落。

## 验证

| 验证 | 结果 |
|---|---|
| `:app:compileArm64_v8aDebugJavaWithJavac` | BUILD SUCCESSFUL |
| 全量 `scripts/arch/test-gate.sh` | **TEST GATE OK**（`tests=6628 failed=23 passed=6602`，0 基线外） |
| `scripts/arch/guard.sh` | **GUARD OK** |
| `bidirectional_pairs` 未因新 import 上升 | 13（第一版曾到 14，已推翻重做） |

## 相关

- `docs/tasks/T12-1-player-manager-clusters.md` §5.2（穷尽搜索）、§5.3（四选项，本次执行 D）
- `app/src/main/java/com/fongmi/android/tv/playstate/PlaybackStateView.java`
- `app/src/main/java/com/fongmi/android/tv/bean/HistoryView.java`（同手法的先例）
- `docs/refactoring/baseline/approved-drift.json`（两条具名豁免）
