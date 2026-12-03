# ADR-0055：五个「非引擎」簇下沉出 `player` 包（批次 1b）

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T11-1b
- **前置**：ADR-0054（`mpvconf`）

## Context

ADR-0054 把 `MpvConfigStore` 簇搬到 `mpvconf` 后，`ui_to_player_files` 47 → 43。
剩下的 A 组 13 个文件里，能靠**纯搬类**解决的类型有 5 个簇。

上一轮的失败（`T11-summary` §四路径 1）是「把 29 个『零 `com.fongmi` import』的类
批量搬进 `:core`」，撞上一串同包依赖。本轮改为**按簇搬**，并且**先模拟再动手**。

### 模拟器（本轮新增的测量手段）

`simulate.py` 把整个 `app/src/main/java` 的 import 图读进内存，对每个候选搬迁：

1. 被搬文件的包变成目标包；
2. 现在落在同包的 import 行消失；
3. 其余文件指向被搬类型的 import 改指新包；
4. 从新边集重算 `ui_to_player_files` 与 `bidirectional_pairs`。

**只有当 `ui_to_player` 下降且不新增任何 bidir 对时才放行。** 这一步拦住了
`recovery → recovery`（会让 `App.java ↔ recovery` 成为新对）和
`lut.LutPreset` 单独搬（不减少任何文件）。

## Decision

搬五个簇到五个新顶层包：

| 原位置 | 新包 | 类型 | 效果 |
|---|---|---|---|
| `player/cache` | `diskbuf` | `PlaybackDiskBufferStore` | −1 文件 |
| `player` | `trace` | `PlaybackTrace`, `PlaybackDiagnosticSession` | −1 文件 |
| `player` | `introskip` | `IntroSkipKinds`, `IntroSkipPlayback` | −2 文件，−1 对 |
| `player/karaoke` | `karaokescore` | `KaraokeResult`, `KaraokeScoreSnapshot`, `KaraokeTrack`, `KaraokeGrade`, `KaraokeNote`, `KaraokeNoteType`, `KaraokePitch`, `KaraokePitchSample`, `KaraokeStatus` | −1 文件 |
| `player/lut` | `medialut` | `LutPreset`, `LutSetting`, `LutStore`, `LutEffectFactory`, `DynamicLutEffect`, `SplitColorLutEffect`, `LutCubeParser`, `MpvLutShader`, `MpvLutShaderFactory` | −2 文件 |

### 为什么 karaoke 与 lut 要「整簇」搬

第一次只搬了 `KaraokeResult/KaraokeScoreSnapshot/KaraokeTrack/KaraokeGrade`，
`bidir` 从 17 涨到 18——因为：

```
karaokescore -> player   2 条（KaraokeTrack/KaraokeScoreSnapshot -> player.karaoke.KaraokeNote）
player -> karaokescore   8 条（KaraokeController 等 -> 搬走的四个类型）
```

同理 `medialut -> player` 剩 1 条（`LutStore -> player.lut.LutEffectFactory`）。
**把被反向引用的叶子一起搬走**，这两对才归零。最终 `bidir` 17 → 16
（顺带 `player ↔ service` 那对也因为 `player` 侧边数变化而消失）。

### `LutEligibility` 留下

它 import `player.engine.PlaySpec` / `PlayerEngine` 与 `setting.PlayerSetting`——
是播放决策逻辑，不是 LUT 数据。留在 `player/lut` 里是对的。

## Consequences

| 指标 | 前 | 后 |
|---|---:|---:|
| `ui_to_player_files` | 47 | **35** |
| `bidirectional_pairs` | 17 | **16** |
| `bean_history_files` | 57 | 57 |
| `setting_static_callsites` | 801 | 801 |

- 五个新顶层包：`diskbuf` / `trace` / `introskip` / `karaokescore` / `medialut`。
- `PlaybackTrace.stageElapsedMs` / `hasStage` 由包私有提升为 `public`——
  搬家后 `PlayerManager` 在别的包，这是**唯一**的可见性变化，无行为改动。
- `java_lines` 578,071 → 578,112（+41，全部是跨包新增的 `import` 行）。
- 基线 `bidirectional_pairs_max` 17 → 16、`ui_to_player_files_max` 47 → 35，
  并从 `bidirectional_pairs` 列表里剪掉 `["player","service"]`。

## Alternatives

- **A（采纳）：按簇搬到新顶层包。** 模拟器先验证，零新增对。
- **B：搬进 `:core`。** 上一轮已试并回退；这些类大量依赖 `R` / `App` / `utils`，
  `:core` 没有 `res/` 也拿不到 `App`。
- **C：只搬「零 `com.fongmi` import」的类。** 上一轮路径 1 的失败方式——
  那批类靠**同包**互相引用，逐个搬必然编译失败。
- **D：批次 2 的窄接口。** 与搬类正交；`ui` 对 `PlayerManager` 的依赖是
  **能力依赖**，需要接口；对值对象的依赖是**类型依赖**，只能搬类。

## Rollback

`git revert` 本提交：九个类型回到 `player/lut`、`player/karaoke`、`player`、
`player/cache`，五个新包消失，基线两处上限改回 47 / 17 并恢复
`["player","service"]` 条目。

## 验证

```
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac              # BUILD SUCCESSFUL
bash gradlew :app:compileArm64_v8aDebugUnitTestJavaWithJavac      # BUILD SUCCESSFUL
bash gradlew :app:testArm64_v8aDebugUnitTest \
  --tests 'com.fongmi.android.tv.{trace,introskip,diskbuf,karaokescore,medialut}.*'  # OK
bash scripts/arch/dep-graph.sh   # ui_to_player 47→35, bidir 17→16
bash scripts/arch/guard.sh       # GUARD OK
```
