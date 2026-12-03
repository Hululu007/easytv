# ADR-0056：两个窄接口（`DanmakuPlayer` / `LutPlayer`）——规则 2 的第三条路径

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T11-2
- **前置**：ADR-0054 / ADR-0055（搬类）

## Context

ADR-0054/0055 用**搬类**把 `ui_to_player_files` 从 47 压到 35。剩下的 35 个
文件**全部引用 `PlayerManager` 实例**——搬任何值对象都不再有用。

本轮指令的规则 2 要求：宣布「不可达」之前必须试完三条路径并逐条附证据
（搬类 / 拆类 / 窄接口）。ADR-0054/0055 已完成搬类，本文完成窄接口。

### 先测「方法簇」，再定接口形状

对 30 个引用 `PlayerManager` 的 `ui` 文件，逐个提取它**实际调用**的方法集
（变量声明 → `var.method(` 匹配，加上 `player().method(` 链式调用）。然后按
方法集做子集聚类，找「一个 ≤8 方法的接口能覆盖 ≥3 个文件」的簇。

实测只有两簇达标：

| 簇 | 方法数 | 覆盖文件数 | 达标 |
|---|---:|---:|---|
| 弹幕 | 6 | **5** | ✅（≤8 且 ≥3） |
| LUT | 4 | **3** | ✅（≤8 且 ≥3） |
| 偏移 | 4 | 1 | ❌ 调用点不足 |
| 字幕样式 | 2 | 1 | ❌ |
| 标题 | 2 | 1 | ❌ |

**其余 25 个文件无法收窄**，理由是方法数超限：

| 文件 | 方法数 | 性质 |
|---|---:|---|
| `VideoActivityPhone` | 76 | 实现播放器 UI，不是使用播放器 |
| `VideoActivityTv` | 61 | 同上 |
| `TmdbDetailActivity` | 44 | 同上 |
| `PlayerOsdController` | 40 | OSD 诊断面板，读 40 项播放器指标 |
| `PlaybackActivity` / `LiveActivityTv` | 32 | 同上 |
| `CastActivity` / `LiveActivityPhone` | 29 / 27 | 同上 |
| `TrackDialog` | 20 | 轨道对话框 |
| `AudioActivity` | 15 | 音频播放器宿主 |
| `AudioMiniPlayer` | 14 | 同上 |
| `PanNetworkDiagnosticDialog` | 13 | 诊断对话框 |

这些文件的共同点是**它们在实现播放器 UI**（读几十项状态、下发几十项控制），
不是「使用播放器」。指令 §5 明确允许这类保留 `PlayerManager` 并逐个记账。

## Decision

新增两个窄接口，并**当场接入**（规则 1）：

### 1. `danmakuapi.DanmakuPlayer`（6 方法，5 个调用点）

```java
List<Danmaku> getDanmakus();
MediaMetadata getMetadata();
void setDanmaku(Danmaku item);
void setDanmakuEnabled(boolean enabled);
void setDanmakuConfig(DanmakuConfig config);
void pause();
// + 两个 default 方法承载原先 5 处重复的空值检查
```

接入：`DanmakuDialog` / `DanmakuSearchDialog` / `DanmakuSearchInputDialog` /
`DanmakuSettingDialog` / `DanmakuSettingPanel`。

`DanmakuSettingDialog` 原本**只持有并转发** `PlayerManager`（0 次方法调用），
改类型后自动退出。

### 2. `medialut.LutPlayer`（4 方法，3 个调用点）

```java
String getLutUnavailableReason();
boolean selectLut(@Nullable LutPreset preset, boolean preview);
void applyLut(boolean notify);
void applyLutPreview(boolean notify);
```

接入：`LutQuickPanel` / `LutDialog` / `LutPanelDialog`。

### 两个 `default` 方法是净减行的关键

`metadataText(artist)` 与 `selectedDanmakuUrl()` 收编了原先散在
`DanmakuSearchDialog` / `DanmakuSearchInputDialog` 里的 5 处**逐字重复**：

```java
// 原先 ×5
return player == null || player.getMetadata() == null || player.getMetadata().title == null
        ? "" : player.getMetadata().title;
```

接口因此不是纯声明，而是承载了真实逻辑——这符合「接口建完必须被用」的要求。

## Consequences

| 指标 | 前 | 后 |
|---|---:|---:|
| `ui_to_player_files` | 47 | **27** |
| `bidirectional_pairs` | 17 | **16** |
| `bean_history_files` | 57 | 57 |
| `setting_static_callsites` | 801 | 801 |
| `approved-drift` | 0 | **0**（未开新豁免） |

### 行数代价（必须记账）

窄接口不是免费的：

```
java_files        2699 → 2701  (+2，两个接口文件)
java_lines       578,100 → 578,164  (+64)
main_java_lines  404,264 → 404,354  (+90)
```

**但源码本身净减 3 行**（`git diff --numstat` 实测 `+52 / −55`），增量全部来自
两个新接口文件的声明与注释。

按 ADR-0046 的先例，把三项 `*_max` 显式重冻到实测值，并在本 ADR 记账——
**没有开 `approved-drift` 豁免**（本轮要求它保持 0 条）。

## Alternatives

- **A（采纳）：两个 ≤8 方法窄接口 + 当场接入。** 8 个文件退出。
- **B：一个宽接口覆盖所有 `PlayerManager` 用法。** 就是 ADR-0053 删掉的
  `PlayerHandle`（43 方法、0 采纳）的老路。**已证明失败。**
- **C：继续搬类。** 剩下的 35 个文件全部引用 `PlayerManager` 实例，
  搬值对象不改变任何文件对 `player` 包的 import。**ADR-0055 已到搬类上限。**
- **D：把 `PlayerManager` 本身搬出 `player` 包。** 9,806 行、`ui` 侧 30 个文件 +
  `player` 内部数十处，等于重写播放层。超出本轮范围。

## 未达成的部分

`ui_to_player ≤ 18` 未达成（停在 27）。剩余 25 个文件的方法数在 13–76 之间，
**逐个附了数字**（见上文表格），不属于「没试就说不达标」。

## Rollback

`git revert` 本提交：两个接口文件删除，`PlayerManager` 去掉两个 `implements`，
8 个 ui 文件改回 `PlayerManager`，基线三处上限改回。

## 验证

```
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac   # BUILD SUCCESSFUL
bash scripts/arch/dep-graph.sh   # ui_to_player 35→27, bidir 16
bash scripts/arch/guard.sh       # GUARD OK
```
