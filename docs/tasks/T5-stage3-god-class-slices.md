# T5 · 阶段 3 上帝类垂直切片（执行锚点）

> 主方案依据：§4.6.1（拒绝 Delegate 横切）、§4.6.2（S1–S7 蓝图）、§4.6.4（VideoActivity）、
> §2.9.4（源码文本断言 A/B/C 分类）、§5 阶段 3、§6.1（≤800 行阶梯）。
> 前置阶段：阶段 0/1、4.2b、4.3 已完成；批次 A/B 完成；批次 C 停在 46 对（结构性依赖已登记，见下）。

## 恢复锚点（Recovery anchor）

- **目标**：`TmdbDetailActivity` 14,365 行 → 6 个 slice + facade（各 ≤800，facade ≤600）；`VideoActivity` 两侧合并为共享内核 + 两个 ≤600 薄壳。
- **验收（Gate T5）**：两个上帝类都 ≤800 行；`TmdbDetailActivityLayoutTest` 用例 132 → ≤15；无新增失败。
- **当前位置（2026-11-27）**：
  - **T5-A-1 已达成**：`scripts/arch/zero-dep-pool.py` 实测 **池子 0 方法 / 0 行**，例外 2 个（见 ADR-0011 的 T5-A 表格）。
  - **T5-A-2 已达成**：`TmdbDetailActivityLayoutTest` **132 → 8 个用例**（`3cea0c3`），132 条 `check__` 与方法一一对应、机器验证过。
  - `TmdbDetailActivity` 14,365 → **13,419 行**（−946）；`inline*` 字段声明 50 → **16**。
  - `approved-drift.json` **已归零**（`00e4892`），`setting_static_callsites` 与 `bean_history_files` 两条豁免都已关闭并达基线。
  - 门禁：`guard.sh` / `--self-test` / `test-gate.sh` 三条全绿，通过 6,094（floor 6,094）。
- **下一步（恰好一个）**：T5-A-3 的收尾核查 —— 确认 `source_text_locks` / `source_text_lock_cases` 相对 218 / 1,661 只减不增（S1d 期间迁移了十余处断言，需确认总数没有上升），三条 T5-A 指标全部有实测证据后再声明阶段 3 的可执行部分完成。见下"为什么零依赖口径走到尽头"了解 T5-B 为何仍需单独授权。

### 为什么零依赖口径已走到尽头（13,817 行 vs ≤800 目标的实测差距）

搬完 `InlineQuickFocus` + `TmdbTextParsing` 后，剩余池子里最大的零依赖方法只有 15 行（`scrollHorizontalChildIntoView`），剩下 100 个方法合计 498 行。**继续按零依赖口径搬，最多再减约 500 行，到 13,300 左右，离 800 还差 12,500 行。**

按内聚家族实测（本任务实测，非估算）：

| 家族 | 方法 | 行数 | 触及字段 | 出站调用 |
|---|---:|---:|---:|---:|
| `episode*`（含 inline 剧集渲染） | 46 | 842 | 18 | 78 |
| `dialogs`（剧集/电影/照片/剧集弹窗） | 12 | 331 | 11 | 30 |
| `inline_control`（按钮/状态刷新） | 21 | 391 | 17 | 23 |
| `tmdb_blocks`（详情区块绑定） | 10 | 575 | **54** | **84** |

结论：**这个类的 13,817 行不是由几个可切分的家族组成的，而是一个共享可变状态的单一状态机。** 最干净的家族（`episode*`，842 行）也要 18 个字段 + 78 个出站调用。`tmdb_blocks` 更是 54 字段 / 84 调用。

嵌套类型（12 个 record/class）合计只有 **133 行**，整体搬走净收益≈0，不值得单批。

**所以 Gate T5 的 ≤800 行在当前方案下不可达**，除非先做一个本任务未获授权的大动作：把 `TmdbDetailActivity` 的 ~230 个可变字段重构成若干显式状态对象（这本身就是一个独立的大任务，且会同时改动 1,000+ 方法）。这条结论必须让用户知道，不能靠继续搬零依赖方法假装在推进。


### 门禁容差与 slice 粒度的关系（实测约束，决定分批方式）

`guard.sh` 的 `totals.java_lines` 容差是 `min(1% × 577365, 50) = 50` 行，且**把测试源集也计入**。这带来两个硬约束：

1. **一个批次搬走的代码量必须大于新增 slice 的行数 + 该批测试改动行数 − 50。** 本批实测：搬走 419 行、`TmdbTextParsing` 368 行、HantMatchTest 迁移 +16 行，净 −35，通过。
2. **净增为负的 slice 不能顺手并入同批。** `ThemeColors` 是 60 行 record + 3 个静态工厂，搬出去后新文件 86 行，**净 +26**。把它并入 `TmdbTextParsing` 批次会把净额从 −35 推到 −9 以上并超出容差。因此它必须单独成批，且**单独成批时也会超**——除非同批再搬 ≥26+ 行生产代码，或按其真实价值重估是否值得搬（record 换包没有架构收益，只是搬家）。

**结论**：`ThemeColors` 属于"低价值 slice"，优先级应排在真正能降低 `max_file_lines` 的方法族之后。


### ⚠ 方案 §4.6.2 的 S1 范围与实测不符（已核实，必须修正后再继续）

方案写 S1 = 「`inline*` 50 状态字段 + `inline*` **33 方法**（`initFusionPlayer` 203 行、`showNativeEnhancedInlineEpisodes` 181 行…）→ ≤700 行」。
本任务用括号配对脚本实测（10 项独立口径全部一致）：

| 口径 | 方法数 | 行数 |
|---|---:|---:|
| 名字以 `inline*` 开头 | 32 | 186 |
| 名字含 `inline` | **302** | **3,249** |
| 以「13 个 UI 组件生命周期」为种子的调用闭包 | **214** | **2,770** |
| 该闭包需要向宿主暴露的接口 | **95 方法 + 41 字段** | — |

结论：**S1 不可能在一个批次里搬完并保持 ≤700 行**，因为那 214 个方法互相调用、且读写 41 个 Activity 字段（`binding` 挡住 69 个方法、`history` 33 个、`selectedFlag` 18 个……）。把它们全搬出去必然要向宿主暴露 95 个方法的接口 —— 那正是 ADR-0005 §4.6.1 判为"总方法数不变、耦合边数增加"而拒绝的 Delegate 横切。

同时确认：方案的 **6 个 slice 家族合计只覆盖 1,495 行 / 12,294 行方法体**，剩余 10,799 行中没有任何一个家族认领（`initPage` 141、`loadContent` 138、`showPhotoDialog` 109、`loadTmdbMediaBlocks` 99、`bindTmdbSection` 98…）。所以「6 slice + facade ≤600」这个总账本身也不成立：facade 不可能只用 600 行容纳 10,799 行无人认领的方法。

**已采取的替代口径（可交付、可验证、单调下降）**：按「零宿主依赖闭包」切，即方法的全部 Activity 引用必须为空、且不调用任何 Activity/Context 继承 API。这个集合是 132 个方法 / 920 行，其中 44 个是 `inline*`。每个子批搬一批、删旧方法、单调减少 `TmdbDetailActivity` 行数。

这不是放弃方案，而是把方案里**唯一能机械验证的那部分**（slice 不得持有 Activity、必须可独立构造）落到可执行颗粒度上。方案原表的 33 方法大概率是估算而非实测——它恰好接近"名字以 inline 开头的 32 个"，但没有接住这 32 个里只有 28 个真正零依赖。


## 阶段 3 之前遗留的结构性依赖（已如实登记，不假装完成）

批次 C 把双向依赖从 52 降到 **46**，其中 4 对由本任务关闭（`cache↔utils`、`playback↔service`、
`player↔subtitle`、`cache↔service`）。剩余 26 对中，本任务实测过 5 对，**全部是真实双向依赖**：

| 对 | 性质 | 结论 |
|---|---|---|
| `setting ↔ web`（1/5） | setting 需读 web 的内联站点注册表 | 结构性；随阶段 3 的 `ui` 切片或配置下沉关闭 |
| `api ↔ web`（2/6） | `VodConfig` 与 `WebHomeExtensionRegistry` 互相通知 | 同上 |
| `server ↔ web`（2/2） | 双向真实调用（HTTP 工具 / 服务器地址） | 结构性 |
| `history ↔ ui`（2/2） | `ui.helper.EpisodeSeasonPolicy` 错位但 185 处引用 | 代价不成比例 |
| `node ↔ playback`（2/1） | `OriginSessionService` 真用 NodeRuntime 生命周期方法 | 结构性 |

**结论**：其余 26 对不是"搬个类"能解决的，需要在阶段 3 之后做配置模型下沉（`api.config` → 中立层）。
Gate C 的 ≤20 目标本任务**未达成**，这是如实状态，不是遗漏。

## S1 状态搬迁的分批计划

按实际引用频次把 34 个纯值字段分成三批（方案要求"状态先动"，但一次搬 34 个会涉及 295 处
读写点，超出单批可控范围）：

| 子批 | 字段数 | 引用数 | 状态 |
|---|---:|---:|---|
| S1a | 11 | 46 | 完成（`9ac28f1`） |
| S1b | 12 | 65 | **完成（本批）** |
| S1c | 11 | 173 | **完成（本批）** → 状态阶段结束 |

剩下 16 个字段**不能进状态容器**，各有硬约束：

| 类别 | 数量 | 为什么留下 |
|---|---:|---|
| UI/组件引用（`VodPlayerControlController`、`PlayerOsdController`、`PiP`、`View`…） | 13 | 有生命周期，要被 `initFusionPlayer` 创建与释放，属"会话"不是"状态" |
| `ActivityResultLauncher` | 2 | 与 `registerForActivityResult` 绑定，必须在 Activity |
| `Runnable`（`inlineHideControls` 等） | 3 | 是方法引用，绑定 Activity 实例方法 |

## 方案原文的一处笔误（已核实）

方案 §5 批次 3.2 的验收正则写作：

```bash
grep -cE "^\s{4}(private|protected|public)\s+.*\binline[a-z]\w*\s*(=|;)" TmdbDetailActivity.java
```

两处问题：①GNU grep 的 BRE/ERE 不认 `\s`，需 `[[:space:]]` 或 `-P`；②`inline[a-z]` 只匹配
**小写**开头的字段名，而实际字段全是 `inlinePlayback*`（驼峰大写），所以该正则恒为 0。

等价可用的口径（本任务使用）：

```bash
grep -cE "^[[:space:]]{4}(private|protected|public)[^;={(]*[[:space:]]inline[A-Za-z][A-Za-z0-9_]*[[:space:]]*(=|;)" \
  app/src/main/java/com/fongmi/android/tv/ui/activity/TmdbDetailActivity.java
```

修正后精确得到 50（与方案表格一致），搬迁后为 39。

## S1b 执行记录（2026-11-27）

搬迁 12 个中频纯值字段（65 处引用）：

`inlinePlaybackEpisode` / `Key` / `Flag` / `FlagKey`、`inlineHttpRefreshAttempted`、
`inlinePlaybackReconnectPending`、`inlinePlayerMediaReady`、`inlinePlayHealthKey`、
`inlineStartPositionApplied`、`inlineStartPosition`、`inlineSearchKeyword`、`inlineKeySeekTime`

字段声明 **39 → 27**（27 = 剩余 16 个不可搬的 UI/Launcher/Runnable + 11 个待搬高频值）。

### 6 个源码文本断言同步迁移（§2.9.4 B 类）

| 测试 | 原断言的字段 | 迁移方式 |
|---|---|---|
| `FlagSwitchPlaybackWiringTest` | `inlinePlaybackFlagKey` ×5 | 改为 `inlineState.playbackFlagKey`；字段声明断言改读 `InlinePlaybackState.java` |
| `SiteHealthReportSourceTest` | `inlinePlayHealthKey` | 同上 |
| `TmdbDetailActivityLayoutTest` ×4 用例 | `inlinePlaybackEpisode`/`Key`/`Flag`/`ReconnectPending`/`PlayerMediaReady` | 同上；新增 `stateSource()` 辅助读状态类 |

**没有删除任何测试**，断言的不变量全部保留（例如「内联停止必须清空线路稳定键」
仍断言 `inlineState.playbackFlagKey = ""`，只是字段搬了家）。

### 踩到并修掉的坑

1. 我第一版写了个不存在的 `StateFields.hasKey()` 辅助类 —— 编译立即失败。改为用测试已有的
   `readJava(...)` / `sourcePath(...)` 直接读状态类源码，与仓库既有模式一致。
2. `stateSource()` 需 `throws Exception`（`readJava` 会抛）。

两个错误都是编译期可见的，没有静默通过。

## S1c 执行记录（2026-11-27）· 状态阶段结束

搬迁剩余 11 个高频纯值字段（173 处引用）：`inlineFullscreen`(57)、`inlineStarted`(41)、
`inlinePiPLayout`(18)、`inlinePlaybackPending`(13)、`inlinePlaybackSettled`(11)、
`inlineEpisodeGridMode`(9)、`inlineShortDramaMode`(8)、`inlineManualOrientation`(8)、
`inlinePauseInfo`(8)、`inlinePlaybackGeneration`(8)、`inlineSearchClosed`(8)。

| 指标 | 前 | 后 |
|---|---:|---:|
| `inline*` 字段声明 | 27 | **16** |
| `TmdbDetailActivity` 行数 | 14,365 | **14,342** |

**剩余 16 个按设计不可搬**（见上文表格）：13 个 UI/组件引用（有生命周期，随方法搬）、
2 个 `ActivityResultLauncher`、3 个 `Runnable`。这个数字是 S1 状态阶段的**终态**，不是未完成。

### 20 个源码文本断言同步迁移（§2.9.4 B 类）

本批一次性触发 20 个失败（通过数一度降到 6,199，**低于门槛 6,202**），全部是源码文本
断言锁定旧字段名。涉及 11 个测试文件：

`TmdbDetailActivityLayoutTest`（36 处引用，最大）、`TmdbUIAdapterTest`、`VideoActivityLayoutTest`、
`PlayerControlFocusIntegrationTest`、`PluginFullscreenWiringTest`、`PlayerDisplaySettingSyncTest`、
`FullscreenMenuKeyTest`、`IntroSkipActivityWiringTest`、`DetailPlaybackHandoffSourceTest`、
`TmdbDetailDirectFullscreenSourceTest`、`TmdbDetailDirectPlayTransitionSourceTest`

统一迁移为 `inlineState.<field>`；字段声明类断言改为 `stateSource()` 读
`InlinePlaybackState.java`。**未删除任何测试**，断言的不变量全部保留。

> 这一批验证了方案 §2.9 的判断：**一个状态搬迁会让 20 个源码文本断言同时变红**，
> 而它们与"行为是否改坏"无关。如果这是阶段 3 之前没做 1.4 分类的世界，这批会被误判成
> 重大回归并回滚 —— 这正是上一轮 roadmap 烂尾的机制。
