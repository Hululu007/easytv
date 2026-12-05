# T4-46：割点分析漏掉的那一半——6 个分量全被源码文本断言锁住

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。
> 本批**纯测量，零代码改动**。

## 一、目标

`T4-45` 用割点分析证明「切片在调用图上是可行的」：切 40 个割点、
facade 1,806 行、最大分量 68 方法 / 625 行。

本批准备执行分量 #6（10 方法 / 130 行，最小）作为试探，**在动手前核实测试锁定面**。
结果：**全部 6 个分量都被源码文本断言锁在原文件里**。

## 二、分量 #6 的实测

10 个方法共 130 行，依赖面清晰：

| 方法 | 行数 | 依赖 |
|---|---:|---|
| `handleInlineKey` | 63 | `binding`、`inlineState.{fullscreen,keySpeedChanging,started}`、6 个方法调用 |
| `handleInlineSeekKey` | 14 | `inlineKeySeekEnd`、`inlineState.keySeekTime` |
| `toggleInlinePlayback` | 13 | `inlineState.{fullscreen,playbackReconnectPending}`、`selectedEpisode` |
| `onSeeking` | 10 | `binding`、4 个 gesture 视图、`inlineState.pauseInfo` |
| `onSpeedUp` | 8 | `binding`、`inlineState.gestureSpeed` |
| `onSpeedEnd` | 6 | `binding`、`history`、`inlineState.gestureSpeed` |
| `handleInlineFullscreenHiddenKey` | 5 | 纯委托 |
| `isInlineFullscreenHiddenPlaybackKey` | 4 | `inlineState.fullscreen` |
| `rememberInlineControlFocus` | 4 | `inlineControlFocus` |
| `isSamePendingInlinePlayback` | 3 | `inlineState.playbackPending`、`selectedEpisode` |

**依赖面是可切的**（都通过 `inlineState` 与少数视图），但——

### 2.1 7 个方法被 29 处源码文本断言锁定

```
handleInlineKey        10 处
toggleInlinePlayback    8 处
onSpeedEnd              6 处
onSeeking               3 处
handleInlineSeekKey     1 处
onSpeedUp               1 处
```

形如：

```java
int handle = activity.indexOf("private boolean handleInlineKey(KeyEvent event)");
assertTrue(handle > 0);
activity.indexOf("if (handleInlineKey(event)) return true;", hiddenPlayback)
```

这些断言要求方法**留在 `TmdbDetailActivity.java` 里、签名一字不改**。
搬进新类 → 29 处同时红。

## 三、这不是分量 #6 的问题，是全部 6 个的问题

对 6 个分量逐个统计「测试里以带引号字面量出现的方法名」：

| 分量 | 方法数 | 被锁的测试文件数 | 引号内方法名引用数 |
|---|---:|---:|---:|
| #1 inline 播放 | 68 | **16** | 36 |
| #2 TMDB 应用/渲染 | 39 | 9 | 17 |
| #3 追剧/元数据 | 28 | 6 | 13 |
| #4 剧集视图 | 16 | 5 | 6 |
| #5 TMDB 搜索 | 11 | 4 | 4 |
| #6 inline 按键 | 10 | 2 | 3 |
| **合计** | **172** | — | **79** |

最重的测试文件：

```
36 处  TmdbDetailActivityLayoutTest.java
 7 处  VideoActivityHistoryTitleTest.java
 4 处  DetailPlaybackHandoffSourceTest.java
 4 处  VideoActivityLayoutTest.java
```

**`TmdbDetailActivityLayoutTest` 独占 36 处（45%）。**

## 四、这意味着什么

### 4.1 阶段 3 的真实前置条件不是「切调用网」，而是「先处置测试锁定」

主方案 §4.6.2 的执行纪律第 5 条已经写明：

> **【本方案最硬的一条】每个 slice 批次内，必须同步处置锁定该 slice 的源码文本断言**
> （§2.9）：能迁行为就迁（A），能变契约就变（B），纯锁现状就删（C，记 ADR）。
> **禁止"先留着以后再说"**——旧 roadmap 正是这样烂掉的。

本批只是把这句话量化：**79 处引用、6 个分量全部受影响**。

### 4.2 `T4-45` 的割点分析是对的，但不完整

| 维度 | T4-45 答了 | 缺什么 |
|---|---|---|
| 调用图可切性 | ✅ 125 割点，切 40 个即可 | — |
| facade 代价 | ✅ 1,806 行 | — |
| **测试锁定** | ❌ 未看 | **79 处引用，6/6 分量全锁** |

**只看调用图会得出「可以切」；加上测试锁定后是「可以切，但要先付 79 处断言的处置成本」。**

### 4.3 处置成本的真实形状

79 处引用分布不均：

- 36 处在 `TmdbDetailActivityLayoutTest`（单一文件，已按主题聚合成 8 个入口）；
- 43 处散在 11 个其他测试文件。

按 §2.9.4 分类需要逐条判定 A/B/C。以分量 #6 的 3 处为样本：

| 引用 | 断的是什么 | 初判 |
|---|---|---|
| `"private boolean handleInlineKey(KeyEvent event)"` | 方法签名文本 | **C**（纯锁现状） |
| `"if (handleInlineKey(event)) return true;"` | 调用顺序片段 | **A**（可迁为行为断言） |
| `"private void toggleInlinePlayback()"` | 方法签名文本 | **C** |

**每处都要读上下文才能定，不能批量。**

## 五、当前状态

分支 `master`，本批只新增本文档，待提交。
`tmdb_detail_lines` 12,989、`java_lines` 576,997、`pairs` 20 均未变。

## 六、可选路径（供裁决）

| 路径 | 做法 | 前置成本 | 能否达到 6×800 |
|---|---|---|---|
| **A. 先处置 `TmdbDetailActivityLayoutTest`** | 把 36 处引用按 A/B/C 分类并处置 | 1 个文件、36 处，约 2–3 批 | 能，但只覆盖 45% 的锁 |
| **B. 全量处置 79 处** | 12 个测试文件全部分类 | 约 5–8 批 | 能 |
| **C. 放弃「搬 slice」，改「就地分层」** | 不动方法位置，只在文件内按 slice 分段 + 提取共享状态对象 | 0（不触发文本断言） | **不能**（文件仍 12,989 行） |

路径 C 值得注意：它**不改变任何方法的位置与签名**，因此不触发那 79 处断言，
能让 `TmdbDetailActivity` 的内部结构变清晰，但**不减少行数**。
这与 `ADR-0013` 登记的「本轮不追求 ≤800 行」是一致的。

## 七、下一步（恰好一个）

等待裁决：
- 若授权 **A 或 B**，下一步是逐条分类 `TmdbDetailActivityLayoutTest` 的 36 处引用；
- 若选 **C**，下一步是在文件内做分区注释 + 提取状态对象（不改签名）；
- 若都不授权，本轮在此收尾——批次 A/B/C 的具名标准已达成，2.1 的机械部分已做完。
