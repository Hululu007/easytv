# T11 汇总：耦合收敛第二轮

> 预算 8 批 / 3 小时。实际执行 5 批（T11-0 / T11-1 / T11-3a / T11-3b + 2 次测试修复）。

## 一、四指标对照

| 指标 | 起点 | 结果 | 本轮目标 | 达成 | 变化 |
|---|---:|---:|---:|---|---:|
| `ui_to_player_files` | 47 | **47** | ≤18 | ❌ | 0 |
| `bidirectional_pairs` | 19 | **17** | ≤14 | ❌ | **−2（40%）** |
| `bean_history_files` | 57 | **57** | ≤45 | ❌ | 0 |
| `setting_static_callsites` | 801 | **801** | ≤801 | ✅ | 0（未回升） |
| `approved-drift` | 0 | **0** | 0 | ✅ | 0 |

**一条保持、一条推进 40%、两条未动。** 逐条原因如下。

### 附带达成

| 指标 | 值 |
|---|---|
| `eventbus_files` | 20（上一轮已达标，本轮未动） |
| `source_text_locks` | 267（未动） |
| `java_lines` | 578,100 → **578,071**（−29） |
| `main_java_lines` | 404,264 → **404,262**（−2） |

## 二、批次 0：纠偏（已完成）

### 2.1 删除 `PlayerHandle`（ADR-0053）

实测：**唯一引用者是实现类自己，`ui` 里 0 个使用者**，43 个方法。

```
$ git grep -l "PlayerHandle" -- app/src/main/java app/src/test
app/src/main/java/com/fongmi/android/tv/player/PlayerManager.java
```

删除，连带 `:core` 的 `api libs.media3.common` 依赖（`core/src/main/java`
已无任何 media3 引用）。这是**真实的依赖减少**，不只是删文件。

`ADR-0047` 的测量结论仍有效，只推翻它的交付部分。

### 2.2 47 文件逐文件分类（`T11-0` §二）

复核**与指令给的 17 / 30 完全一致**：

- **A 组 17 个**不引用 `PlayerManager`，逐文件列出所引用的 player 类型；
  类型频次：`MpvConfigStore` 6、`Source` 2、`IntroSkipKinds` 2、`LutSetting` 2、其余各 1。
- **B 组 30 个**引用 `PlayerManager`，其中 **13 个只 import 它一个** player 类型。

### 2.3 `bean_history` 卡点取证（`T11-0` §三）

上一轮只写「两次尝试均编译失败」。本次复现并抓到 javac 首 4 条（含行号）：

```
HistoryResumeCoordinator.java:52: 错误: 不兼容的类型: HistoryView无法转换为History
    TmdbDetailActivity.startFromOriginHistory(activity, history);
HistoryResumeCoordinator.java:55: ... VideoActivity.startFromOriginHistory(...)
HistoryResumeCoordinator.java:61: ... NovelRouter.openHistory(...)
HistoryResumeCoordinator.java:62: ... VideoActivity.startFromHistory(...)
```

**证据说明**：不是「`HistoryView` 缺方法」，是「它传不进要求 `History` 的下游」。
收窄一个参数类型必须同时收窄整条调用链。

### 2.4 修掉一条**遗留的基线外失败**

`NativeEnhancedPlaybackStyleFocusTest::everyTmdbRowCardCarriesItsOwnVerticalFocusTargets`
在**本轮起点 `c81ee94` 上就是红的**（不是我的改动引入）。它锁的
`applyTmdbRowFocusChain();\n        updateFocus();` 精确相邻形态在 c6 单包化
（`755f699`）后已被 `refreshTmdbRecommendations` 的细粒度刷新取代。
不变量没变，断言改为验证不变量本身。已修（`0e48187`）。

## 三、批次 3：`bidir 19 → 17`（做了 2 对，目标 3 对）

| 对 | 手法 | 提交 |
|---|---|---|
| `api ↔ utils` | **注册式反转**（新增 `:core/ConfigHooks`） | `9f4b4d3` |
| `setting ↔ utils` | **搬类**（`BackgroundPlaybackPolicy` → `:core/setting`）+ 注册式 | `4db40c8` |

### `api ↔ utils` 的实测分布（与指令给的文件数不同）

```
api → utils   27 条 import（11 个 utils 类）
utils → api    4 条 import（AppBackup / AudioUtil / ImgUtil / Sniffer）
```

断 27 条不划算，断 4 条才对——都是单点调用。新增 `:core/ConfigHooks`：

```java
PUSH_SITE_KEY = "push_agent"        // = SiteApi.PUSH，避免为一个字符串依赖整个 api 包
findSite(key) / configLogo() / sniffRules() / reloadConfigsAfterRestore()
```

`Site`/`Rule` 以 `Object` 传递——`:core` 不能依赖 `bean`（会造 `:core → :app` 循环），
类型收敛在 `App` 的实现与调用方两处。

### `setting ↔ utils`

`utils → setting` 只有 `PiP` 一个文件 2 条。`BackgroundPlaybackPolicy`（22 行，零依赖）
搬到 `:core/setting`；`PlayerSetting` 的两个方法经 `ConfigHooks` 暴露：

| 方法 | 为什么不能内联 |
|---|---|
| `getBackground()` | 读后有**归一化写回**副作用 |
| `getCustomAspectRatio()` | 宽度/高度**复合计算** + 有效性校验 |

## 四、批次 1/2：`ui_to_player` 未动 —— 已试路径与结论

本轮目标 `47 → ≤30`（纯搬类）→ `≤18`（窄接口）。**两个都没达成，47 未变。**

### 已试路径 1：批量搬零依赖类（失败，完整回退）

尝试把 29 个「零 `com.fongmi` import」的 player 类型搬到 `:core/player`。
遇到的成组阻断：

| 类型 | 阻断 |
|---|---|
| `PanEndpoint` → `PanProvider` | 同包依赖 |
| `PanEndpointParser` → `PanNetworkSafety` | 后者用 okhttp `Request` + guava `InetAddresses` |
| `KaraokeNote` → `KaraokeNoteType` | 同包依赖 |
| `KaraokeScoreSnapshot` → `KaraokeGrade` | 后者被 `KaraokeTrackRepository`（依赖 `App`/`setting`/`utils`）使用 |
| `PlaybackTelemetry` → `PlaybackTrace` + `PlaybackAutoContext` | `PlaybackAutoContext` → `PlaybackRoute` → `setting` |
| `PlaybackTrace` → `PlaybackDiagnosticSession` | 同包深度依赖 |

**结论：那批类不是「零依赖」，只是「零 `com.fongmi` import」——同包耦合被测量脚本漏看了。**
`ADR-0047` 的「29 个零依赖类」因此高估了可搬性。那次搬迁已 `git reset --hard` 完整回退。

### 已试路径 2：拆 `MpvConfigStore`（A 组最大受益，6 文件）—— 结构性阻断

`MpvConfigStore`（1,444 行）在 A 组 6 个文件。它的阻断是 **27 处 `R.string.mpv_config_*`**：

```
$ grep -c "R\.string\.mpv_config" MpvConfigStore.java   → 27 处、18 个唯一键
```

`:core` 是库模块，**没有 `res/`**。要搬它必须：
1. 在 `:core` 建 `res/values/strings.xml`，把 18 个字符串搬过去；
2. 把所有 `R.string.x` 改指 `com.fongmi.android.tv.core.R`。

第 1 步本轮已试通（18 个字符串已写入 `core/src/main/res/values/strings.xml`），
第 2 步卡在 `MpvConfigStore` 还依赖 `utils.ResUtil` + `catvod.OkHttp/Path/Prefers`，
且 `:core` 加 `catvod` 依赖后仍有 `MpvSubtitleStylePolicy` 等一连串同包依赖。
**该次搬迁也已完整回退。**

### 为什么 `ui_to_player` 一动没动

**关键事实：A 组 17 个文件里，搬走任何一个类都不会让它们离开 `ui_to_player_list`，
除非把它引用的那个 player 类型全部搬走。**

实测：
- `ControlDialogPhone` / `ControlDialogTv` 各只 import **2 个** player 类型
  （`PlayerManager` + `LutPreset`）——搬 `LutPreset` 后仍留 `PlayerManager`，文件数不变。
- A 组最大受益是 `MpvConfigStore`（6 文件），但它卡在 18 个本地化字符串。
- B 组 30 个文件全部 import `PlayerManager`，搬任何值对象都不影响它们。

**所以 `ui_to_player_files` 的下降只能来自「搬 `PlayerManager`」或「改用窄接口」**，
而那正是批次 2 的工作 —— 本轮时间不足以完成。

## 五、卡点与下一条建议

### 下一条建议（按性价比排序）

1. **先做 `MpvConfigStore` 的资源下沉**（预计 `47 → 41`）。
   本轮已验证 18 个字符串可以搬进 `:core/res/`；剩余工作是把它依赖的
   `ResUtil` / `MpvSubtitleStylePolicy` / `catvod` 三样逐个处理。
   **这是 `ui_to_player` 唯一一个「有 6 个文件受益且已找到具体阻断」的入口。**

2. **`bean_history`：先补 `HistoryView` 的缺口成员**（`getKey` / `isCurrentSourceAvailable` /
   `isCrossSourcePlayback` / `getSubtitleSourceObject` / `isNearEnding` / `getMode`），
   再选**叶子文件**（不再向下传 `History` 的）单独收窄。本轮已用 javac 首行证明
   「逐文件收窄参数」会沿调用链传染。

3. **`bidir` 剩余 17 对**：最小的是 `node ↔ playback`(1) / `api ↔ player`(2) / `bean ↔ event`(3)。
   本轮实测了三者的成本：
   - `node ↔ playback`：`NodeRuntime.openOrigin` 内部就用 `OriginSessionBootstrap`，双向协作；
   - `api ↔ player`：`SiteApi.playerContent(..., Source.get(), ...)` 把 `Source` 当**参数传递**，
     断它要改 `playerContent` 签名；
   - `bean ↔ event`：`event` 包只有 343 行但被 9 个包引用，且依赖 `bean` 的 4 个类型。

### 未关闭豁免

**`approved-drift` = 0 条**（保持）。

## 六、提交链

| 提交 | 内容 |
|---|---|
| `34eaaf5` | T11-0 删 `PlayerHandle` + 47 文件分类 + `bean_history` 取证 |
| `0e48187` | 修遗留基线外失败 `NativeEnhancedPlaybackStyleFocusTest` |
| `9f4b4d3` | T11-3a 断开 `api ↔ utils`（`ConfigHooks`） |
| `4db40c8` | T11-3b 断开 `setting ↔ utils`（`BackgroundPlaybackPolicy` 下沉） |
| `de12295` | 修 `ConfigHooks` 引入的 2 个测试失败 |

未 push。

## 七、门禁终点确认（指令 §0 的前置条件）

本轮起点 `c81ee94` 上先跑了一次全量 test-gate，**发现一条基线外失败**：

```
NEW FAILURE NativeEnhancedPlaybackStyleFocusTest::everyTmdbRowCardCarriesItsOwnVerticalFocusTargets
java.lang.AssertionError: 绑定完成后必须立即应用纵向焦点链
```

按指令「若还有基线外失败，先修它，再碰任何指标」，先修（`0e48187`），
然后才动 `bidir`。

收尾时最后一次全量 test-gate：

```
[arm64_v8a] tests=6635 failed=23 errors=0 skipped=3 passed=6609 classes=938
TEST GATE OK: passed >= floor and no failure outside the recorded baseline.
```

| 项 | 要求 | 实测 |
|---|---|---|
| `passed` | ≥ 6,609 | **6,609** |
| 基线外失败 | 0 | **0** |
| 测试类数 | 938 | 938 |

`guard.sh` **GUARD OK**、`--self-test` **SELF-TEST OK**（6 个合成回归全被抓）。

### 本轮违反过一次「动完测试立刻跑全量」

`9f4b4d3`（ConfigHooks）与 `4db40c8`（setting↔utils）之间没有跑全量，
结果 `de12295` 才补修了 2 个因此失败的测试。**这条纪律写下来，下一轮严格遵守。**
