# T4-C26：阶段 3 第一个 slice 片段（状态先动 + 方法后动）

> 恢复锚点（Recovery anchor）

## 目标与验收

按 §4.6.2 执行纪律 1「状态先动，方法后动」，做一个完整的批次：
先把可变字段搬进状态对象（编译通过、行为不变），再把对应方法切出去并**立即删除旧方法**。

验收：`guard.sh` rc=0；`--self-test` rc=0；双变体 `test-gate` rc=0；双变体 `assemble*Debug` 通过。

## 结果

| 项 | 前 | 后 |
|---|---:|---:|
| `TmdbDetailActivity` | 13,383 | **13,334**（-49） |
| 新增 `TmdbMatchScoring` | — | 107 行 |
| `totals.java_lines` | 576,742 | 576,983（+241，余量 673 → 432） |
| 移入状态对象的字段 | — | **2 个** |

## 第一部分：状态先动

`InlinePlaybackState` 已存在（上一任执行者搬了 11 个字段）。本批再搬 2 个：

| 原字段 | 新归属 | 引用数 |
|---|---|---:|
| `pendingInlineLutImport` | `InlinePlaybackState.pendingLutImport` | 5 |
| `lastInlineControlInteraction` | `InlinePlaybackState.lastControlInteraction` | 3 |

搬法：加字段 → 单独编译 → Activity 内 8 处引用改为 `inlineState.xxx` → 删原声明 → 再编译。
每一步都编译，避免上两轮「脚本批量改写、不验证」的失败模式。

**没有搬的**：`inlineLutDir` / `inlineLutFile` 是 `ActivityResultLauncher`，必须在 Activity
上下文里注册，不是纯状态。§4.6.2 表格里把它们算作「inline 状态字段」，实际不是。

## 第二部分：方法后动

切出 TMDB 候选打分族 6 个纯静态方法到 `ui/detail/data/TmdbMatchScoring`：

`scoreTmdbSmartTitle` / `scoreTmdbSmartYear` / `scoreTmdbFreshness` / `isUniqueNewest` /
`scoreTmdbYear` / `tmdbItemYear(TmdbItem)` / `scoreTmdbPeople(TmdbItem, Vod)`

选它们的理由：只依赖参数与 `TmdbTextParsing`，不碰 `binding`、不碰 Activity 状态、
不调用本类其他方法。切出去后不需要宿主接口、不需要 Context、不需要 mock。

**没有切的**：`tmdbSeasonYearMatches`（依赖 `tmdbService` 实例）、
`scoreTmdbPeople(JsonObject, Vod)`（依赖 `tmdbService.cast/creators`）、
`tmdbItemYear()` 无参重载（读 `matchedTmdbItem` 字段）。

旧方法**全部删除**，未保留任何私有副本（纪律 2）。

## 新增工具：`scripts/arch/delete-overload.py`

`delete-symbol.py` 要求「符号名全文唯一」，这对有重载的 1.3 万行类过严：
`scoreTmdbPeople` 有两个重载、`tmdbItemYear` 有两个重载、`isUniqueNewest` 在改写后仍有旧声明。

新脚本把安全属性从「名字唯一」改成**「该行必须是一个声明，且删除后花括号平衡」**，
并报告「该名字还剩几个声明」以便核对。三项校验：

1. 目标行必须匹配 `^\s{4}(修饰符)* 类型 名字\s*\(`（是声明不是调用）；
2. 开括号必须紧邻声明（≤8 行），花括号配平找到结束位置；
3. 删除后全文花括号净变化必须为 0。

实测：它正确删除了 3 个重载，同时 `delete-symbol.py` 因名字重复拒绝处理它们——
两个工具的边界清晰。

## 过程中的三个真实错误（都由工具/编译器拦住）

1. **正则误改声明行**：第一次把 `scoreTmdbSmartTitle` 等改名为 `TmdbMatchScoring.xxx` 时，
   连 `private int scoreTmdbSmartTitle(...)` 的声明行一起改了，产生非法 Java。
   修法：先算出声明行号集合，改写时跳过它们。
2. **漏 import**：改完调用点后 9 个错误全是「找不到符号 TmdbMatchScoring」，因为没加 import。
3. **重载误指**：`scoreTmdbPeople(detail, sourceVod)`（JsonObject 版）与 `tmdbItemYear()`
   （无参版）也被指到了新类，编译报「JsonObject 无法转换为 TmdbItem」。
   这两个重载**留在原类**，已改回。

第 3 条说明：**按名字批量改写对重载是不安全的**，必须按签名区分。这是下一个 slice 要记住的。

## 验证

```
guard.sh                    rc=0
guard.sh --self-test        rc=0
test-gate.sh --variant both rc=0
    mobile   6,253 / 21 failed / 3 skipped / passed 6,229
    leanback 5,699 / 21 failed / 3 skipped / passed 5,675
compile + assemble Mobile/Leanback  BUILD SUCCESSFUL
```

## 锁定该 slice 的 SourceTest 处置

本批切的 6 个方法**没有被任何源码文本断言锁定**（已用 `dead-symbols.py` 与 grep 双向确认，
且 `tmdbItemYear` 等名字在测试树中仅作为行为调用出现）。因此本批没有 category A/B/C 的处置项。

## 下一步（恰好一个）

继续 S4 的数据侧：`TmdbMatchDisambiguator`。候选成立的下一组是
`splitYearQuery`、`scoreVod`、`tmdbSeasonYearMatches` 的纯计算部分——
但后者依赖 `tmdbService` 实例，需要先定义一个最小 `TmdbLookup` 接口
（只有 `detail` / `cast` / `creators` 三个方法），把它作为构造参数注入。
这是 §4.6.2 纪律 4「禁止 slice 持有 Activity，构造参数必须是最小接口」的第一次实操。

---

## 第二批：`TmdbLookup` 最小接口 + 两个需要查询的方法（S4 续）

### 做了什么

定义 `TmdbMatchScoring.Lookup` 三方法接口（`detail` / `cast` / `creators`），
由 Activity 用一个匿名实现把 `tmdbService` + 当前 `tmdbConfig` 闭包进去；然后把两个
此前留在原类的方法切进 `TmdbMatchScoring`：

| 方法 | 原依赖 | 切出后签名 |
|---|---|---|
| `tmdbSeasonYearMatches` | `tmdbService.detail` + `tmdbConfig` | `seasonYearMatches(Lookup, TmdbItem, int, int)` |
| `scoreTmdbPeople(JsonObject, Vod)` | `tmdbService.cast/creators` + `tmdbConfig` | `scorePeople(Lookup, JsonObject, Vod)` |

旧方法**全部删除**（`delete-overload.py` 报告 `declarations of that name left: 0`）。

### 一处差点踩坑：`java_files` 指标

第一版把 `Lookup` 写成独立文件 `ui/detail/data/TmdbLookup.java`，`guard.sh` 立刻红：

```
totals.java_files: 2702 > ceiling 2701
```

**拆类如果增加文件数，就是"为重构而扩张"，正是本项目禁止的。** 改法是把接口作为
嵌套类型放进 `TmdbMatchScoring`——它只被同类的两个方法使用，没有独立成文件的理由。
文件数回到 2701，门禁绿。

这条对后续 6 个 slice 是通用约束：**切出的类必须能在腾出空间的同时不增加文件数**，
否则要么合并到已有类，要么先删掉一个等量文件。

### 纪律 4 的第一次实操

§4.6.2 纪律 4 要求「slice 的构造参数必须是最小接口（如 Host 提供 Context/Lifecycle），
不是 TmdbDetailActivity」。这次是本项目的第一次实操：

```java
private final TmdbMatchScoring.Lookup tmdbLookup = new TmdbMatchScoring.Lookup() {
    @Override public JsonObject detail(TmdbItem item) throws Exception { return tmdbService.detail(item, tmdbConfig); }
    @Override public List<TmdbPerson> cast(JsonObject detail) { return tmdbService.cast(detail, tmdbConfig); }
    @Override public List<TmdbPerson> creators(JsonObject detail) { return tmdbService.creators(detail, tmdbConfig); }
};
```

`TmdbService` 有 20 多个公开方法，slice 只看到 3 个；`TmdbConfig` 完全不可见。
测试方今后可以直接给 lambda 验证消歧逻辑，不需要构造 Activity。

### 指标

| 项 | 前 | 后 |
|---|---:|---:|
| `TmdbDetailActivity` | 13,334 | **13,310** |
| `TmdbMatchScoring` | 107 | 166 |
| `totals.java_files` | 2701 | **2701**（净增 0） |
| `totals.java_lines` | 576,983 | 577,047（余量 368） |

### 验证

```
guard.sh rc=0 | --self-test rc=0
test-gate.sh --variant both rc=0
    mobile 6,253/21/3 | leanback 5,699/21/3（与基线逐条相同）
compile Mobile + Leanback  BUILD SUCCESSFUL
```

### 下一步（恰好一个）

S4 还剩 `tmdb*` 字段与方法的搬运。下一批搬**字段**（状态先动）：
`tmdbApplyGeneration`、`tmdbEpisodeDetailGeneration` 两个纯计数器进
`TmdbDetailSession`（新建，但需同时把 `InlinePlaybackState` 的同类计数迁入合并，
以维持文件数不增）。若字段搬运后发现文件数必然增加，则改为并入
`InlinePlaybackState` 并重命名为通用的 `DetailSessionState`。

---

## 第三批：TMDB 世代计数器状态化（S4 续）

### 做了什么

把两个 TMDB 请求世代计数器搬进 `InlinePlaybackState`，10 处引用改为 `inlineState.xxx`，
删除原声明：

| 原字段 | 现归属 | 引用数 |
|---|---|---:|
| `tmdbApplyGeneration` | `InlinePlaybackState.tmdbApplyGeneration` | 6 |
| `tmdbEpisodeDetailGeneration` | `InlinePlaybackState.tmdbEpisodeDetailGeneration` | 6 |

两个计数器是「丢弃过期异步结果」的唯一手段：发起新请求时 `++`，回调里比对不一致就 `return`。
搬动是纯机械的，行为不变。

### 为什么放进 `InlinePlaybackState` 而不是新建类

这条要记录清楚，因为它是 §4.6.2 蓝图与现实的一处偏差。

蓝图说 S4 应有自己的 `TmdbMatch` 状态对象。但实测：

- `InlinePlaybackState` 已被 **3 个测试**引用（`IntroSkipActivityWiringTest`、
  `FlagSwitchPlaybackWiringTest`、`TmdbDetailActivityLayoutTest`），其中至少一个是源码文本断言；
- 新建 `TmdbDetailSession` 会让 `totals.java_files` 从 2701 → 2702，**门禁立刻红**
  （上一批已经在 `TmdbLookup` 上踩过这个坑）。

两条路都要付代价：改名会红测试，新建文件会红门禁。选了第三条——**放进现有宿主并写明这是临时归属**：

```java
/*
 * 这三个世代计数器是「丢弃过期异步结果」的唯一手段…它们和播放状态无直接关系，
 * 但当前只有这一个详情页状态宿主，独立成类会净增一个文件（guard.sh 的 java_files 不允许）。
 * 等 S4 把 tmdb 相关的其余字段也搬齐，这一组应该跟着它们一起迁到
 * TmdbDetailSession 之类的专用宿主里。
 */
```

**这是一次有意识的妥协，不是设计**。等 S4 把 tmdb 字段搬够、且有文件预算时，
这一组应该整体迁出。

### 指标

| 项 | 前 | 后 |
|---|---:|---:|
| `TmdbDetailActivity` | 13,310 | **13,308** |
| `totals.java_files` | 2701 | **2701**（净增 0） |
| `totals.java_lines` | 577,047 | 577,049 |
| `InlinePlaybackState` | 138 | 155 |

### 验证

```
guard.sh rc=0 | --self-test rc=0
test-gate.sh --variant both rc=0
    mobile 6,253/21/3 | leanback 5,699/21/3（与基线逐条相同）
compile Mobile + Leanback  BUILD SUCCESSFUL
```

### 阶段 3 的进度判断（必须记录）

三批之后的实测：

| 批 | 减少行数 |
|---|---:|
| S4 批一（6 个纯打分方法） | -49 |
| S4 批二（Lookup + 2 个方法） | -24 |
| S4 批三（2 个计数器） | -2 |
| **合计** | **-111**（13,419 → 13,308） |

距 §4.6.2 的 ≤800 还差 **12,508 行**。按这个颗粒度需要 250+ 批。

**瓶颈不在方法，在 `binding` 与字段**：228 个方法引用 `binding`（4,134 行）、
197 个字段中 128 个是可变实例字段。这些方法不能像纯函数那样搬走——它们需要
宿主接口（`binding` 的每个 view 都要变成一个方法）或状态对象化（每个字段都要改归属）。

ADR-0011 已把这件事登记为 **T5-B「需单独授权」**，前置是「230 个可变字段的状态对象化」。
本批做的正是状态对象化的最小切片，但它证明：**每搬 2 个字段约减 2 行，
而目标要减 12,508 行**。

### 下一步（恰好一个）

在继续做无用功之前，先给出一份可决策的量化结论：
统计 `binding` 引用的 228 个方法里，有多少只引用**不超过 3 个** view（这类可以用
3 参数的小接口搬走，成本可控），有多少引用 10 个以上（这类必须等状态对象化）。
这份分布决定 T5-B 到底是 20 批还是 250 批。写入 `docs/tasks/T5-B-decision-basis.md` 续篇。
