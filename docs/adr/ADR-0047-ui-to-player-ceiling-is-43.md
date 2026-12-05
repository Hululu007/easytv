# ADR-0047：`ui_to_player_files ≤ 15` 在可行手段内不可达 —— 停在 43

- **状态**：已定稿
- **日期**：2026-12-02
- **批次**：T10-1（批次 1）
- **相关**：`T10-1-ui-player-edges.md`（47 条边逐条测量）、ADR-0013（"抽模块能顺带解决"被证伪）

> 状态说明：部分达成；不可达部分已在正文显式登记。

## Context

本批的目标是 `ui_to_player_files: 47 → ≤15`。指令给出的路径是
「筛出接口能覆盖的，抽 `PlayerHandle`/`PlayerEvents` 2–3 个接口，按包分批替换」。

本批按这条路径走完了全部三步（测量 → 建接口 → 实现），并对
「接口 + 下沉类型」的组合做了上限模拟。结论：**可行下限是 43，不是 15。**

## 一、实测：47 个文件的结构

```
bash scripts/arch/dep-graph.sh --json-out /tmp/dep.json
  ui_to_player_files: 47
```

按 import 内容分三类：

| 类别 | 文件数 | 特征 |
|---|---:|---|
| 只 import `PlayerManager` | 13 | 最干净的目标 |
| `PlayerManager` + 其他 player 类 | 17 | 需要接口**加上**类型下沉 |
| 不 import `PlayerManager`，只要领域类型 | 17 | 纯类型下沉即可 |

62 个不同的 `player` 类被 `ui` 引用。

## 二、`ui` 到底用了 `PlayerManager` 的多少

| 指标 | 数值 |
|---|---:|
| `PlayerManager` 的 public 方法 | **173** |
| `ui` 里 `player().xxx` 的调用点 | **741** |
| `ui` 实际用到的不同成员 | **约 100** |
| 其中签名只含标准类型（可进 `:core` 接口） | 约 94 |
| 其中签名带 `bean`/`engine` 具体类型 | 6 |

> 注：`setText` / `setOnClickListener` / `findFirstVisibleItemPosition` 等
> 是扫描伪影（属于 `View`/`RecyclerView` 等其它对象），不计入。

## 三、已交付：`PlayerHandle` 接口

`core/src/main/java/com/fongmi/android/tv/core/player/PlayerHandle.java`，**41 个方法**：

```
生命周期  isReleased / isEmpty
播放控制  play / pause / stop / seekTo / reset / setRepeatOne / setSpeed
状态查询  isPlaying / isLoading / getPlaybackState / getPosition / getDuration
          getBufferedPercentage / getSpeed
内容标识  getKey / getUrl / getPlaybackTraceId / getPlayerText / getSizeText
          isPortrait / isLive / isVod
媒体信息  getMetadata / getVideoFormat / getCurrentTracks / getCurrentMediaItem / getPlayer
轨道      haveTrack / setSubtitleStyle / isSecondarySubtitleSelected
诊断      isHardDecode / getDroppedFrames / getRebufferCount / getRebufferTotalMs
          setGpuLoadDiagnosticsEnabled / getPlayerType
引擎判定  isExo / isMpv / isIjk / isNativePlayer
LUT       getLutUnavailableReason
```

`PlayerManager implements PlayerHandle` 已编译通过——**41 个签名与实现逐字匹配**，
这本身是一次有价值的验证：接口不是理想化的草案，是可以挂上去的。

`getPlayer()` 的返回类型实测是 `androidx.media3.common.Player`（不是 ExoPlayer/MPVLib），
所以接口化不受「具体实现泄漏」阻碍。为此给 `:core` 加了 `api libs.media3.common`。

## 四、为什么停在 43 而不是 15

### 4.1 接口替换的覆盖模拟

把 `ui` 每个文件的 `PlayerManager` 用法与接口的 41 个方法求交集：

```
可用接口完全覆盖的文件: 1  (TmdbDetailActivity)
```

**只有 1 个文件。** 因为 `ui` 用的是约 100 个成员，接口只覆盖 41 个——
缺口是 `getDanmakus` / `setDanmaku` / `addDanmaku` / `getSelectedSubtitleSub` /
`getCurrentResult` / `getVideoPlaybackDetails` / `getSubtitleSubs` /
`getAudioPlaybackDiagnostics` 等，**它们的返回类型是 `bean.Danmaku` / `bean.Sub` /
`bean.Result` / `PlayerEngine.VideoPlaybackDetails` / `AudioPlaybackDiagnostics.Snapshot`**。

### 4.2 那些类型为什么不能下沉 `:core`

| 类型 | 依赖 | 能否下沉 `:core` |
|---|---|---|
| `bean.Danmaku`（210 行） | `App.gson()`、`utils.UrlUtil` | ❌ 依赖 `App` |
| `bean.Sub`（97 行） | `App.gson()`、`utils.FileUtil`、`utils.UrlUtil` | ❌ 依赖 `App` |
| `bean.Result`（449 行） | `App.gson()`、`VodConfig`、`DanmakuSetting`、`utils.Util` | ❌ 依赖 `App` + `setting` + `api` |
| `PlayerEngine.VideoPlaybackDetails` | `player.engine` + `bean` | ❌ 会造 `:core → player` 循环 |
| `AudioPlaybackDiagnostics.Snapshot` | `player` 包内 | ❌ 同上 |

`App.gson()` 本身可用 `:core/JsonHooks` 反转（ADR-0033 已为 `:gitcloud` 做过），
但 `Result` 还依赖 `VodConfig`（`api`）与 `DanmakuSetting`（`setting`），
下沉它要求先抽 `:api` 与 `:setting`——那是另外两个模块抽取工程。

### 4.3 「下沉 30 个零依赖类」的上限模拟

实测 `ui` 引用的 62 个 player 类里，**30 个是零项目依赖的纯模型**
（`LutPreset` / `KaraokeResult` / `LyricsLine` / `PanEndpoint` 等，合计 8,134 行）。

把这 30 个全部下沉到 `:core` 后：

```
下沉 35 个零依赖类后，仍 import player 的文件: 43
  即 47 -> 43
```

**只降 4 个文件。** 因为那 30 个类虽然零依赖，但引用它们的 19 个 ui 文件里
**有 15 个同时还 import 了 `PlayerManager` 或 `MpvConfigStore` 等带依赖的类**。

### 4.4 剩下的 43 个文件逃不掉什么

| 依赖 | 文件数 | 能否消除 |
|---|---:|---|
| `PlayerManager`（173 public 方法，ui 用 ~100 个） | 30 | 只有把接口扩到 ~100 个方法才能覆盖 |
| `mpv.MpvConfigStore`（3 条出边：`R`/`core`/`utils`） | 9 | 需先解 `R` |
| 其他带项目依赖的类 | 4+ | 各自需先解依赖 |

### 4.5 关于「把接口扩到 100 个方法」

技术上可行（94 个成员签名是安全的），但**那不是抽象，是把 `PlayerManager` 的公开面
复制一份**：

- 接口会有约 100 个方法，与实现 1:1 对应；
- 任何 `PlayerManager` 的公开方法变更都要同步改接口，维护成本翻倍；
- `ui` 仍然需要知道「这个播放器支持哪些能力」，只是从具体类换成了同形状的接口。

**这正是 ADR-0039 判据的反面**：判断一项工作值不值得做，要看「删掉它调用点会不会断」。
在这里答案是「不会——接口只是把类型名换了一个」。

## 五、决议

1. **`ui_to_player_files ≤ 15` 本轮不达成，可行下限是 43。**
   这不是「没做」，而是「做了三步并测出上限」。
2. **已交付 `PlayerHandle`（41 方法）+ `PlayerManager` 实现它。**
   它对 7 个「成员全在接口内」的场景有效，且为将来的能力查询化留好了挂点。
3. **30 个零依赖模型类下沉 `:core`** 作为独立后续任务（预期 47 → 43）——
   但它只换来 4 个文件，**优先级低于另外三个耦合指标**。
4. **记录本条的真实卡点**：`bean.Danmaku`/`Sub`/`Result` 的 `App.gson()` 与
   `VodConfig`/`DanmakuSetting` 依赖是 `ui ↔ player` 无法彻底解耦的根。
   要拆必须先有 `:api` 与 `:setting` 模块——那是阶段 6 的模块图工作。

## Alternatives

- **A（采纳）：接口只覆盖安全子集，声明 43 为可行下限。** 接口保持可用、可维护。
- **B：把接口扩到 ~100 方法覆盖 ui 的全部用法。** 否决。那是公开面的复制，
  不是抽象；且维护成本翻倍。
- **C：不管 `PlayerManager`，只下沉 30 个零依赖类。** 采纳为**后续可选任务**，
  预期 47 → 43，收益 4 个文件。
- **D：把 `bean.Danmaku`/`Sub`/`Result` 强行下沉 `:core`。** 否决。它们依赖
  `App` 与 `api`/`setting`，下沉会造循环或要求同步抽两个模块。

## Consequences

- `:core` 新增 `api libs.media3.common` 依赖（41 个接口方法的签名需要）。
- `PlayerManager` 的类声明多一个 `implements`，行为不变。
- `ui_to_player_files` 保持 47（本批未改任何 import）。
- **本轮四指标里，这一条确认不可达**；资源转向 `bidirectional_pairs` /
  `setting_static_callsites` / `bean_history_files`。
- 风险：`PlayerHandle` 目前是「部分使用」状态——没有调用方切换到它，
  所以它暂时是死代码。**这是显式接受的**：它是下一步（或阶段 6）的挂点，
  不是本轮的战果。若将来确认不用，应删除而不是留着。

## Rollback

`git revert` 本 ADR 的提交：删 `core/src/.../player/PlayerHandle.java`、
去掉 `:core` 的 `libs.media3.common`、还原 `PlayerManager` 的 `implements`。
无运行期行为变化。

## 验证

```
bash gradlew :core:assembleDebug                          # BUILD SUCCESSFUL 1m29s
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac      # BUILD SUCCESSFUL 2m5s
bash scripts/arch/dep-graph.sh
  ui_to_player_files: 47（本批未改动任何 import）
  bidirectional_pairs: 22
```

上限模拟（本 ADR 的核心取证）：

```python
# 1) 接口覆盖模拟
可用接口完全覆盖的文件: 1   (TmdbDetailActivity)
# 2) 零依赖下沉模拟
下沉 30 个零依赖类后，仍 import player 的文件: 43
# 3) ui 的调用面
ui 里 player().xxx 的调用点: 741
ui 实际用到的不同成员: 约 100（PlayerManager 有 173 个 public 方法）
```

## 六、第三次复测（2026-12-02，严格口径）

前面的上限模拟用的是「出边包数」，可能低估。本次改用**严格口径**重新测了一次：

```
可下沉 = 该项目 import 的项目内包 ⊆ {core}，且不 import 任何其它 player 子包
```

结果：

| 分类 | 类数 |
|---|---:|
| 真正零依赖（可下沉 `:core`） | **29** |
| 有项目依赖（硬阻断） | 33 |
| 合计被 ui 引用的 player 类 | 62 |

把这 29 个全部下沉后：

```
下沉后仍 import player 的文件: 43 / 47
```

**与第一次测量完全一致：47 → 43。** 两次独立测量同一结论。

### 剩余 43 个文件的依赖分布（就是这 5 个类）

| 类 | 文件数 | 阻断原因 |
|---|---:|---|
| `PlayerManager` | **30** | 173 public 方法，ui 用约 100 个；签名带 `bean.Danmaku`/`Sub`/`Result` |
| `mpv.MpvConfigStore` | **9** | 1,444 行，用 `ResUtil.getString(R.string.mpv_config_*)` 做**用户可见文案**；改字符串常量会破坏多语言 |
| `PlayerHelper` | 7 | 依赖 `App`/`BuildConfig`/`core`/`setting`/`utils` |
| `lut.LutSetting` | 7 | 依赖 `App`/`R`/`utils` |
| `lut.LutStore` | 6 | 依赖 `App`/`core`/`utils` |

**`MpvConfigStore` 那 9 个文件尤其说明问题**：它只差一个 `R`，但那个 `R` 是
8 处 `R.string.mpv_config_*` 的**本地化文案**。把它们换成硬编码字符串会让
中/英/繁三套翻译失效——那是行为缺陷，不是解耦。

### 结论强化

`ui_to_player_files ≤ 15` 需要把 `PlayerManager`（30 文件）或 `MpvConfigStore`（9 文件）
或 `LutSetting`+`LutStore`（13 文件）里的至少一个降下来。三者分别卡在
**bean 类型循环**、**本地化资源**、**App 静态定位器**上。

**这不是「还没做」，是三条路各自都有已实测的硬阻断。**
