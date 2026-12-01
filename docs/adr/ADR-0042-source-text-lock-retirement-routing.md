# ADR-0042：`source_text_locks` 退役路线 —— 按真实规模（267）重排，本轮不可归零

- **状态**：已定稿
- **日期**：2026-12-01
- **批次**：T9-6（批次 6）
- **相关**：ADR-0025（口径缺陷）、ADR-0038（口径修正 206→267）、`T8-30`（13 个剩余锁逐个核实）

## Context

批次 6 的任务是「`source_text_locks` 退役（现在口径对了，可以按真实规模排）」。

口径已经在 ADR-0038 修正为 **267 类 / 1,905 用例 / 54,801 行**。
本 ADR 用修正后的真实规模重新排退役路线，并给出本轮可达的边界。

前置调查已经完成（`847a577` / T8-30）：把 `TmdbUIAdapterTest` 剩余 13 个文本锁
逐个读完，并逐个 grep 它们锁的 token 是否还在生产代码里——**全部命中**。
结论是「这 13 个锁的都是当前真实存在的实现约束，不是 c6 遗留的僵尸断言，删掉是真丢保护」。

## 一、真实规模的分布（修正口径下实测）

```
python -I - <<'PY'   # 见本文末尾「复现」
总计 267 类 / 1,905 用例 / 54,801 行
```

### 1.1 用例集中度

| 前 N 个类 | 用例数 | 占 1,905 的比例 |
|---|---:|---:|
| 前 4 | 295 | 15.5% |
| 前 8 | 408 | 21.4% |
| 前 16 | 561 | 29.4% |
| 前 21 | 638 | 33.5% |
| 前 32 | 793 | 41.6% |
| 前 64 | 1,115 | 58.5% |

**头部的用例密度远低于直觉。** 最大的单类 `VideoActivityLayoutTest` 只有 159 个用例
（占 8.3%），`TmdbUIAdapterTest` 61 个（3.2%）。这与「4 个大类占多数」的旧印象相反：

| 类 | 行数 | 文本锁用例 |
|---|---:|---:|
| `VideoActivityLayoutTest` | 4,240 | 159 |
| `TmdbDetailActivityLayoutTest` | 3,831 | **8** |
| `TvFocusRingContractTest` | 1,523 | 27 |
| `TmdbUIAdapterTest` | 1,346 | 61 |
| **合计** | **10,940** | **255（13.4%）** |

**10,940 行里只有 255 个文本锁用例。** `TmdbDetailActivityLayoutTest` 尤其说明问题：
3,831 行的文件里只有 8 个用例读源码文本，其余都是 Robolectric 布局断言——
「按文件大小排」会把它排在第二位，但它的可迁移量是零头。

### 1.2 长尾

| 用例数区间 | 类数 | 占比 |
|---|---:|---:|
| 1–2 | **54** | 20.2% |
| 3–9 | **162** | 60.7% |
| 10–29 | 46 | 17.2% |
| 30–99 | 4 | 1.5% |
| 100+ | 1 | 0.4% |

**81% 的锁类是「只有 1–9 个用例」的小类**（216 个，合计 612 个用例）。
54 个「1–2 用例」的类总共只有 88 个用例。

## 二、为什么「按大小排」是错的排序策略

T8-30 已经实测过这条，本 ADR 用修正后的数字复述：

| 类 | 行数 | 文本锁用例 | 归零需要 | 可行性 |
|---|---:|---:|---|---|
| `VideoActivityLayoutTest` | 4,240 | 159 | 159 次逐条判断 | ❌ 单批不可能 |
| `TmdbDetailActivityLayoutTest` | 3,831 | **8** | 8 次判断，但同文件 132 个 `check__` 是 Robolectric 断言 | ❌ 迁移量是零头，且 Robolectric 部分本就正确 |
| `TvFocusRingContractTest` | 1,523 | 27 | Robolectric 读 stroke（compileSdk 37 不可用） | ❌ **API 层阻断** |
| `TmdbUIAdapterTest` | 1,346 | 61（已迁 1） | 13 次生产代码提取（T8-30 逐个核实） | ❌ 单批不可能 |

**排序判据应当是「断言是否已经驱动公开纯函数」，不是「类有多大」。**
`TmdbDetailActivityLayoutTest` 就是反例：按行数它排第二，但它的文本锁只有 8 个用例——
3,831 行里绝大部分是 Robolectric 布局断言，本来就该那样写。

## 三、决议：退役分三档，本轮只做第 1 档

### 第 1 档：**已可迁移**（断言已驱动公开纯函数）

这类测试的文本锁是因为「生产代码把纯逻辑内联在方法体里」。
一旦纯函数被提取出来，断言就可以改写为直接调用——**不需要设计决策，只需一次提取**。

已完成（T8 期间）：`PlayerDetailControllerSourceTest`、`M3u8LegacyFallbackTest`、
`TmdbDetailGenerationTest`、`TmdbDetailPoolBlockingSourceTest`、
`SiteAdapterSelectionTest`、`TvFocusRingContractTest`（12 token 改读 `ThemeTokens`）等。

**本轮新增可执行项**：0。剩余 267 类里，T8-30 已确认没有「零改动可迁移」的对象。

### 第 2 档：**需要生产代码提取**（13 个锁 / `TmdbUIAdapterTest`）

T8-30 已逐个核实，每个都需要一次具体的生产代码重构：

| 锁的内容 | 需要的提取 |
|---|---|
| `Map<Integer,TmdbEpisode> episodesByNumber = indexEpisodesByNumber(...)` | 局部变量不可从外部观测，需把索引结果对象化 |
| cache 检查相对 TMDB 搜索的字符下标顺序 | 需提取排序逻辑 |
| `this.episodeTasks = new Task.Scope(...)` 与 `seasonEpisodeCache.clear()` 的位置 | 需把 executor/cache 生命周期对象化 |
| `detailPrefetch.start(item)` 的调用顺序 + `assertFalse(contains("new Vod("))` | **否定性全称断言**，行为测试在有限输入下无法证明 |
| `TmdbSeasonResolver.resolve(` 与 `currentEpisodeMetadataSeason()` 的相对位置 | 需提取季解析流程 |

**收益**：13 个用例（占 1,905 的 0.7%）。
**成本**：5 次生产代码重构 + 5 次逐条验证。
**本轮裁决：不做。** 性价比与「只做 4 个最大的类」同样差。

### 第 3 档：**需要架构约束**（`VideoActivityLayoutTest` 159 个文本锁用例）

这类断言的本质是「某条路径**不得**做某三件事」（否定性全称断言）。
行为测试在有限输入下无法证明「不存在这样的路径」——正解是**类型/架构约束**
（让那条路径拿不到被禁止的 API），即主方案 §4.6 的垂直切片工作。

`TmdbDetailActivityLayoutTest` 也归此档，但原因不同：它的 3,831 行里只有 **8** 个
文本锁用例，其余 132 个 `check__` 是 Robolectric 布局断言——**它们本来就该那样写**，
不是债务。这个类的正确处置是「不动」。

`TvFocusRingContractTest` 的 27 个用例另有硬阻断：需要 Robolectric 读
`GradientDrawable.getStrokeWidth()`，而 compileSdk 37 下该 API 不可用（ADR-0022 已记）。

**本轮裁决：不做，且不应在阶段 5 内尝试。**

## 四、对 `source_text_locks` 指标的正确期待

| 期待 | 是否正确 |
|---|---|
| 「本轮退役掉它」 | ❌ 不可能。81% 的锁类是小类，逐个处理是 267 次判断 |
| 「只做 4 个最大的类就归零」 | ❌ 实测证伪：4 个大类合计只占 **255 / 1,905 = 13.4%**，且一个都迁不动 |
| 「按文件大小递减推进」 | ❌ 排序判据错误。`TmdbDetailActivityLayoutTest` 3,831 行里只有 8 个文本锁用例 |
| 「按『断言是否已驱动纯函数』筛，一次提取换一组用例」 | ✅ **这是唯一有效的路线**，T8 期间已用它迁了 5 组 |
| 「把它当『只减不增』的护栏，不做退役目标」 | ✅ 本 ADR 采纳 |

### 决议

1. **`source_text_locks` 不再是退役目标，改为「只减不增」的回归护栏。**
   当前 267，任何批次不得增长。
2. **新迁移的准入判据**：只有当某次重构已经把纯函数提取出来、且断言可以直接
   调用它时，才顺手把该类的文本锁改掉。**不为迁移而迁移。**
3. **阶段 5 内不再有「source_text_locks 退役批次」。** 批次 6 到此关闭。
4. 若阶段 6 的状态对象化真的落地，第 3 档的断言语义会自然失效（被禁止的路径
   在类型上不存在了），届时再成批删除。

## Alternatives

- **A（采纳）：改为护栏 + 准入判据。** 承认它不是可批量退役的债务。
- **B：按类大小递减硬推。** 否决。T8-30 已实测：4 个大类一个都迁不动，
  且 `TvFocusRingContractTest` 有 compileSdk 37 的 API 层阻断。
- **C：把第 2 档的 13 个也做掉。** 否决于本轮：13 个用例（0.7%）换 5 次生产重构，
  与 ADR-0039 的「提取成本 > 收益」同一条判据。
- **D：直接删测试换取指标下降。** 否决。这些锁全部命中当前生产代码（T8-30 逐个 grep 证实），
  删除是真丢保护。

## Consequences

- **批次 6 关闭，标记为「改为护栏，不再作为退役目标」**，不是「未完成」。
- 指标维持 267 / 1,905 / 54,801，`guard.sh` 的 `check_at_most` 语义不变。
- 本轮不再有依赖 `source_text_locks` 下降的交付项。
- 遗留风险：267 个类里有 216 个「1–9 用例」的小类，它们锁的是局部实现细节。
  这些断言在未来的重构中会最先失效——届时按第 2 档的方式逐个处理，
  而不是批量迁移。

## Rollback

本文只记录决议，不改代码、测试或门禁数字。无需回滚。

## 复现

```python
# 修正口径下的规模与分布（ADR-0038 的两条正则）
import os, sys
sys.path.insert(0, "scripts/arch")
import _archlib as L
rows = []
for p in L.walk_files("app/src/test", (".java",)):
    t = L.read_text(p)
    if L.SOURCE_TEXT_READ_CALL_RX.search(t) and L.SOURCE_TEXT_JAVA_SRC_RX.search(t):
        rows.append((t.count("@Test"), t.count("\n"), os.path.basename(p)))
rows.sort(key=lambda r: -r[0])
print("classes:", len(rows), "cases:", sum(r[0] for r in rows), "lines:", sum(r[1] for r in rows))
# -> classes: 267 cases: 1905 lines: 54801

tot = sum(r[0] for r in rows)
for n in (4, 8, 16, 21, 32, 64):
    print("top %2d: %.1f%%" % (n, 100.0 * sum(r[0] for r in rows[:n]) / tot))
# -> top 4: 15.5%   top 8: 21.4%   top 16: 29.4%   top 32: 41.6%   top 64: 58.5%
```

```bash
bash scripts/arch/metrics.sh   # tests.source_text_locks = 267
bash scripts/arch/guard.sh     # GUARD OK
```
