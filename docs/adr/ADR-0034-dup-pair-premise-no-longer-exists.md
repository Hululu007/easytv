# ADR-0034：「61 对双实现去重」的对象已不存在；现存 9 对 Tv/Phone 无一对可合并

- **状态**：已定稿
- **日期**：2026-12-01
- **批次**：T8-23（§6 表格第 8 行，B 线）
- **相关**：ADR-0020（删除 mode 维度）、ADR-0029/0030（`player ↔ ui` 断开）

## Context

§6 第 8 行写的是「双实现去重（**61 对**里 Jaccard 高的）」。

这个数字来自 **c6 之前的双 flavor 世界**：当时 `app/src/leanback` 与 `app/src/mobile`
两个并列源集里有 61 对同路径文件。c6 删除 `mode` 维度时，两个目录被物理删除，
文件搬进 `app/src/main` 并按 `*Tv` / `*Phone` 后缀区分。

**实测（`metrics.sh`）**：

```
flavor.dup_files        0
flavor.dup_lines        0
byte_identical          []   (0 项)
line_set_identical      []   (0 项)

ls -d app/src/leanback app/src/mobile   →  NONE (deleted by c6)
```

**「61 对」这个对象不存在。** 这不是本轮删掉了它们，而是 c6 已经删掉了。

## 本轮替代工作：测量现存的 9 对 Tv/Phone，判断有无可合并的

`dup_files` 归零不代表「没有成对实现」——只是**不再有「同路径双份文件」**这种形态。
按 `*Tv` / `*Phone` 同目录配对扫描，现存 **9 对**：

| 对 | 行数 Tv/Phone | Jaccard（原始） | Jaccard（去样板） |
|---|---|---:|---:|
| `AdRuleAdapter` | 289 / 288 | 0.839 | **0.818** |
| `CustomScroller` | 86 / 79 | 0.719 | **0.706** |
| `KeepAdapter` | 108 / 131 | 0.500 | 0.467 |
| `VideoActivity` | 13,258 / 11,848 | 0.447 | 0.438 |
| `HistoryAdapter` | 128 / 140 | 0.441 | 0.407 |
| `LiveActivity` | 1,479 / 2,468 | 0.400 | 0.386 |
| `BaseVodHolder` | 18 / 19 | 0.400 | **0.250** |
| `HomeActivity` | 1,755 / 545 | 0.099 | 0.071 |
| `SiteDialogTheme` | 137 / 67 | 0.059 | 0.020 |

「去样板」口径剔除了 `import` / `package` / 单独的花括号行——那些在两侧必然相同，
会虚高 Jaccard。

## 逐对核实：没有一对是可合并的重复

### 最高的两对（0.818 / 0.706）是交互范式差异

**`AdRuleAdapter`（0.818）**

| TV | Phone |
|---|---|
| `holder.toggle.setOnClickListener(v -> listener.onXxxToggleClick(...))` 直接回调 | `onToggleClick(holder, item)` 里读 `holder.toggle.isChecked()` |
| — | `MaterialSwitch` 会先改自身状态，确认完成前要保持列表展示持久化状态（注释明写） |
| `contentDescription = item.getName()` | `contentDescription = (enabled ? "关闭" : "启用") + item.getName()` |
| `delete` 有 click listener | `delete.setOnClickListener(null)`，走长按菜单 |
| 有 `RuleType.HLS_RULE` 分支 | 无 |

合并等于把「直接回调」的 TV 语义塞进手机的「先改状态再回滚」路径——**行为会变**。

**`CustomScroller`（0.706）**

| TV | Phone |
|---|---|
| `onScrollStateChanged` + `isBottom(view)` 手工判定最后一项 | `onScrolled(view, dx, dy)` + `view.canScrollVertically(1)` |
| `checkMore()` 无参 | `checkMore(RecyclerView view)` 带参 |

TV 走焦点滚动（无 fling），Phone 走惯性滚动——判定「到底」的时机本就不同。

### 父类都不同的一对

**`BaseVodHolder`（0.250，18 / 19 行）**

```
Tv:    public abstract class BaseVodHolderTv extends Presenter.ViewHolder
Phone: public abstract class BaseVodHolderPhone extends RecyclerView.ViewHolder
```

一个是 leanback `Presenter.ViewHolder`，一个是 `RecyclerView.ViewHolder`。
18 行里真正相同的只有字段声明——**结构上无法合并**。

### 其余五对

`KeepAdapter` / `HistoryAdapter` / `VideoActivity` / `LiveActivity` / `HomeActivity`
的差异都是同一模式：TV 侧有 `TvFocusScale`、`Product.getColumn()`、
`requestFocus` 等焦点体系代码，Phone 侧有 `RecyclerView` 增量刷新、
`canScrollVertically` 等触屏代码。

`VideoActivity`（13,258 / 11,848）与 `LiveActivity`（1,479 / 2,468）的合并
**已在 ADR-0029 量化过**：重复方法的相同性来自「调用的成员恰好同名」，
不是「不依赖上下文」，需先做状态对象化（主方案 §4.6，阶段 6 工作量）。

## Decision

**不改任何代码。** 本轮把 §6 第 8 行的对象核实清楚，并将结论落盘，
避免下一轮重复调查同一件事。

## Alternatives

- **A：取 `AdRuleAdapter` 合并，用 `DeviceModePolicy.isTv()` 在方法内分支。**
  否决。这正是 ADR-0002/0020 建立 `*Tv`/`*Phone` 双实现要避免的形态——
  把两种交互范式塞进一个类，会长成 `VideoActivity` 那样的 13,000 行上帝类。
  当前的分离是**正确的结构**，尽管 Jaccard 高。
- **B：抽 `AdRuleAdapterBase` 放公共部分，两侧只留差异。** 可能可行，但要先确认
  「公共部分」真的行为一致（目前看 `toggle` 的语义就不同）。这属于主方案
  §4.6 的垂直切片工作，不是「去重」。
- **C：把 `dup_files` 指标当成已完成。** 事实上它已经归零了——但要注意归零的
  原因是「双份文件变单份 + 后缀区分」，不等于「成对实现消失了」。

## Consequences

- §6 第 8 行**不产出代码改动**。这是核实结论，不是执行失败。
- `dup_files = 0` 是 c6 的成果，不是本轮的。
- 现存 9 对 Tv/Phone 的 Jaccard 分布已记录，下一轮若要做真正的合并，
  应当从 `KeepAdapter`（0.467，规模小）开始，并先写 ADR 说明如何处理
  `TvFocusScale` / 增量刷新的语义差异。
- 本轮 `java_lines` 净变化 **0**（无代码改动）。

## 验证

```
bash scripts/arch/metrics.sh            # flavor.dup_files=0, dup_lines=0
ls -d app/src/leanback app/src/mobile   # 均不存在
# 9 对 Tv/Phone 的 Jaccard 由一次性脚本算出，方法与结果见上表
bash scripts/arch/guard.sh              # 绿（未改代码）
bash scripts/arch/test-gate.sh          # 6624 / 23 / 3 / 6598
```
