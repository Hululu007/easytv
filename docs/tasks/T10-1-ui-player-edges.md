# T10-1：`ui → player` 的 47 条边逐条测量

> 本批**只测量，不改代码**。产出用于批次 1 第 2 步（抽接口）。

## 0. 起点

```
bash scripts/arch/dep-graph.sh --json-out /tmp/dep.json
  ui_to_player_files: 47
  edge_count:         308
  bidirectional_pairs: 22
```

`ui_to_player_files` 的口径：`app/src/main/java/com/fongmi/android/tv/ui/**` 下
**静态 import 了 `com.fongmi.android.tv.player.*`** 的文件数。

## 一、47 个文件按 import 内容分类

| 类别 | import 条数 | 说明 |
|---|---:|---|
| `PlayerManager` | **30** | 唯一的「门面」入口 |
| mpv / iso / lut / extractor | 32 | `mpv.MpvConfigStore`(9)、`lut.LutPreset`(8)、`lut.LutSetting`(7)、`lut.LutStore`(6) 等 |
| engine | 15 | `engine.PlaySpec`(5)、`engine.PlayerEngine`(3) 等 |
| other | 80 | `PlayerHelper`(7)、`IntroSkipKinds`(5)、`Source`(4)、`PlaybackAutoContext`(3) 等 |

**`PlayerManager` 是最大单一入口（30 条边），其次是 LUT 家族（30 条边）。**

## 二、47 个文件按「需要什么」细分

| 组 | 文件数 | 特征 | 接口能否覆盖 |
|---|---:|---|---|
| **A. 只 import `PlayerManager`** | **13** | 只用 `PlayerManager` 的类型与实例方法 | ✅ 完全可以 |
| B. `PlayerManager` + LUT/config 等 | 17 | 需要 `PlayerManager` 的播放能力 **加上** LUT 配置 | ⚠️ 部分 |
| C. 不 import `PlayerManager`，只要领域类型 | 17 | `IntroSkipKinds` / `Source` / `PlaySpec` / `KaraokeResult` 等纯数据/策略 | ✅ 下沉类型即可 |

### 2.1 A 组 13 个文件（最干净的目标）

```
AudioActivity.java              OffsetDialog.java
VodPlayerControlController.java OffsetPanel.java
DanmakuDialog.java              SubtitleDialog.java
DanmakuSearchDialog.java        TitleDialog.java
DanmakuSearchInputDialog.java   VodPlayerUiController.java
DanmakuSettingDialog.java       VodPlayerUiHost.java
DanmakuSettingPanel.java
```

它们的 `PlayerManager` 用法只有两种形态：

```java
PlayerManager manager = player();                    // 31 次：类型参数
private PlayerManager player;                        // 22 次：字段
private PlayerManager player() {...}                 // 1 次：工厂方法
```

**唯一一次静态调用**：`PlayerManager.buildMetadata(title, subtitle, pic)`（`AudioActivity`）。

### 2.2 A 组实际调用的 `PlayerManager` 实例成员

对这 13 个文件（及其余 8 个也 import `PlayerManager` 的文件）做 `变量名.方法(` 扫描，
共 **314 个调用点**，涉及的成员按频次：

| 频次 | 成员 | 语义 |
|---:|---|---|
| 24 | `isReleased` | 生命周期查询 |
| 15 | `getMetadata` | 元数据 |
| 15 | `getPlaybackTraceId` | 诊断标识 |
| 15 | `isExo` | **引擎判定**（具体实现泄漏） |
| 11 | `getKey` / `getSpeed` | 播放上下文 |
| 8 | `getPosition` / 7 `getDuration` | 播放进度 |
| 6 | `isEmpty` / `setText` / `setDanmaku` / `getVideoFormat` / `isHardDecode` / `getDanmakus` | 状态与弹幕 |
| 5 | `getPlaybackState` | 状态 |
| 4 | `play` / `pause` / `isPlaying` / `getPlayer` / `setOnClickListener` / `isMpv` / `getPlayerType` / `getDroppedFrames` | 控制与诊断 |
| 2–3 | `seekTo` / `setSpeed` / `haveTrack` / `getCurrentTracks` / `setSubtitleStyle` / `setGpuLoadDiagnosticsEnabled` / … | 控制与配置 |

**`PlayerManager` 自身有 173 个 public 方法**，`ui` 只用了其中约 40 个。

## 三、能否用 2–3 个接口覆盖

### 3.1 `isExo` / `isMpv` / `isNativePlayer` / `getPlayerType` 是真泄漏

这 4 个方法把**具体引擎类型**暴露给 `ui`。指令给的判断标准是「哪些真的需要具体类型
（如 Exo 专有配置）」。

实测它们在 `ui` 里的用途：

| 方法 | 调用点 | 用途 | 能否改成能力查询 |
|---|---:|---|---|
| `isExo` | 15 | 分支选择 Exo 专有的 UI 行为 | ⚠️ 需逐个看 |
| `isMpv` | 4 | 同上 | ⚠️ |
| `isNativePlayer` | 2 | 同上 | ⚠️ |
| `getPlayerType` | 4 | 显示引擎名 | ✅ 可改成字符串常量 |

### 3.2 建议的接口切分（草案，待批次实施时验证）

```
:core/player/PlayerHandle      播放控制 + 状态查询
  isReleased / isEmpty / isPlaying / play / pause / seekTo / setSpeed
  getPosition / getDuration / getPlaybackState / getPlayer

:core/player/PlayerInfo        元数据与诊断（只读）
  getMetadata / getPlaybackTraceId / getKey / getSpeed
  getVideoFormat / getDroppedFrames / getCurrentTracks / haveTrack

:core/player/PlayerCapability  能力查询（替代 isExo/isMpv/getPlayerType）
  boolean supportsXxx(...) / String engineName()
```

**`buildMetadata` 是静态方法**，可移到 `:core` 的纯工具类（它只接三个 String）。

### 3.3 不能进接口的部分

| 项 | 原因 |
|---|---|
| `getPlayer()` 返回的具体类型 | 若返回 `ExoPlayer`，接口无法表达。**需核实它的返回类型**（批次实施时第一件事） |
| `setOnClickListener` / `setOnLongClickListener` | 这两个是 `View` 的方法，被误计入了「PlayerManager 成员」——**扫描伪影**，实际不属于 `PlayerManager` |
| LUT 家族（30 条边） | `LutPreset` / `LutSetting` / `LutStore` 是纯配置模型，应**下沉类型**到 `:core`，不走接口 |
| `PlaySpec` / `PlayerEngine` | 引擎抽象层，需单独评估 |

## 四、批次 1 的可执行路径

按「接口能覆盖」的比例排序：

| 步骤 | 目标 | 预计 `ui_to_player_files` |
|---|---|---:|
| 起点 | —— | 47 |
| 1 | 下沉 LUT 家族类型（`LutPreset`/`LutSetting`/`LutStore`）到 `:core` | ~40 |
| 2 | 下沉纯领域类型（`IntroSkipKinds`/`Source`/`PlaySpec`） | ~33 |
| 3 | 抽 `PlayerHandle` + `PlayerInfo`，替换 A 组 13 个文件 | **~20** |
| 4 | 替换 B 组剩余的 `PlayerManager` 引用 | **~15** |

**目标 ≤15 需要走到第 4 步。** 第 1–2 步（下沉类型）是纯搬移、零语义变化，
风险最低；第 3–4 步需要接口设计。

## 五、风险与未决

1. **`getPlayer()` 的返回类型** —— **已核实（不再是风险）**：

   ```java
   // PlayerManager.java:534
   public Player getPlayer() { return player; }
   // import androidx.media3.common.Player;   (PlayerManager.java:23)
   ```

   返回的是 **Media3 的标准 `Player` 接口**，不是 `ExoPlayer`/`MPVLib` 等具体实现。
   因此 `PlayerHandle.getPlayer()` 可以直接把它作为返回类型，**接口化不受阻**。

   附带发现：`PlayerManager` 里有一个 `getAssSession()` 返回 `ExoAssSession`
   （Exo 专有）——但那 4 个调用点都不在 `ui` 里（`ui` 的调用统计中无此项），
   所以不影响 `ui_to_player_files`。

2. **`isExo` 的 15 个调用点**需要逐个看是「能力分支」还是「具体配置」。
   前者可接口化，后者不能。**这是批次实施时的第一个判断点。**
3. **`setOnClickListener` / `setOnLongClickListener` 是扫描伪影**：
   它们出现在 `ui` 里、被我的「变量名.方法(」扫描计入，但实际是 `View` 的方法。
   真实需要接口覆盖的成员数应从 314 里扣掉这 8 个。
4. **`ui_to_player_files` 的计数口径是「文件是否 import」**，不是「边数」。
   一个文件 import 多个 player 类只计 1。所以「下沉类型」能直接把文件数打下来，
   哪怕该文件仍有 `PlayerManager` 引用——这既是机会（容易降数）也是陷阱
   （可能降了数但耦合没真改善）。**判断标准应当是「该文件是否还需要 player 的具体类」，
   而不是「import 行是否消失」。**

## 六、复现

```bash
bash scripts/arch/dep-graph.sh --json-out /tmp/dep.json
python -I -c "
import json; d=json.load(open('/tmp/dep.json'))
print('ui_to_player_files:', d['ui_to_player_files'])
print('bidir:', d['bidirectional_pairs'])"
# -> ui_to_player_files: 47 / bidir: 22
```
