# ADR-0013：阶段 3 本轮不达标，按实测下限登记

- **状态**：已接受（2026-11-27）
- **取代**：ADR-0011 中「T5-B 待授权即可推进到 ≤800 行」的隐含假设
- **关联**：`docs/tasks/T5-B-decision-basis-binding-distribution.md`

## 一、决策

阶段 3（`TmdbDetailActivity` → 6 个 slice + facade，每个 ≤800 行）**本轮不追求达标**。

理由不是"工作量大"，而是**已实测的两条硬边界**：

1. **可搬上限约 2,540 行**。925 个方法里，只有 180 个（2,540 行）既不碰 `this`/slice 外状态、
   又只依赖 ≤3 个 `binding` 子视图，可以用视图参数搬走。其余 745 个方法要么依赖
   11+ 个视图（14 个方法 / 722 行），要么依赖 Activity 状态。
2. **搬完仍是 10,600+ 行**。13,179 − 2,540 = 10,639，距 800 差 9,839 行。
   这 9,839 行必须靠**状态对象化 + 方法重写**，不是迁移。

## 二、已完成的实际进展（可审计）

| 批次 | 内容 | `TmdbDetailActivity` 行数 | 提交 |
|---|---|---:|---|
| S4 批一 | 6 个纯打分方法 → `TmdbMatchScoring` | 13,419 → 13,370 | `fd65810` |
| S4 批二 | `Lookup` 最小接口 + 2 个 service-bound 方法 | → 13,346 | `6a38b48` |
| S4 批三 | 2 个 TMDB 世代计数器状态化 | → 13,344 | `8f2e77d` |
| 死代码批 | 12 个孤立成员 | → 13,308 | `e8ab15b` |
| 路径 A 批一 | 5 个纯视图工具 → `InlineQuickFocus` | → 13,267 | `4e52103` |
| 路径 A 批二 | 2 个只读工具 + 断言同步 | → 13,253 | `dcfb7a5` |
| 路径 A 批三 | `ThemeColors` 提升 + `styleMetaChips` | → **13,179** | `7a828fb` |

**累计 13,419 → 13,179（-240 行，-1.8%）**。目标 800，达成 1.8%。

## 三、被实测否掉的两条"捷径"

### 3.1 「搬完就能达标」——否

见第一节。

### 3.2 「T5-B 能改善 `java_lines`、解锁批次 C」——否

`java_lines` 统计全树。把 12,379 行从一个文件搬进 6 个类，总量几乎不变（新类的
import 与 javadoc 还会让它略增）。实测已经验证：路径 A 三批共让 `TmdbDetailActivity`
减少 129 行，而 `totals.java_lines` 从 577,072 涨到 577,094。

**这一条我在 `T4-C11` 里已经错过一次并更正过，这里是第二次记录**——因为大型重构摆在
面前时特别容易重犯。

### 3.3 「`ThemeColors` 与 `Palette` 是重复定义」——否

字段名与顺序精确匹配，但实际色值 **dark 3/14、light 1/14 相同**。是两套独立设计，
合并会改变详情页所有颜色。已在 `68a2c3b` 撤回。

## 四、什么条件下阶段 3 才可能达标

按实测推算，达标的真实前提是**状态对象化**（ADR-0011 里的 T5-B 原定义）：

- 128 个可变实例字段需要搬进状态对象；
- 228 个引用 `binding` 的方法需要改为接受视图参数或视图组结构体；
- 剩下一部分需要**重写**（不是搬），因为它们的控制流与 Activity 生命周期纠缠。

这**不是 15–20 批，而是数量级更大**的工作，且**不改善任何现有门禁指标**
（`max_file_lines` 除外，而它不在 Gate T5 之外的地方被约束）。

## 五、后果

1. `debt-baseline.pinned.json` 的 `large_files` 仍把 `TmdbDetailActivity` 记为已知大文件，
   **不允许增长**（只减不增）——这条继续生效，本轮已从 13,419 降到 13,179。
2. Gate T5 的判定按 ADR-0011 的 T5-A（零依赖池 0/0、LayoutTest 8 个用例、文本锁只减不增）
   适用，**T5-B 的 ≤800 行本轮不适用**。
3. 阶段 5 的模块抽取不受影响——模块边界由包依赖决定，不由单文件行数决定。
4. 若将来要重启 T5-B，必须先有「状态对象化」的独立授权与独立任务文档。

## 六、为什么不直接删掉这个目标

删掉就失去约束。本 ADR 保留的是：**文件不允许增长、可搬的部分继续搬、每一批仍有
可执行退出标准**（三条门禁 + 双变体构建 + 指标单调）。只是承认"≤800"这个数字
在本轮手段下不可达，而不是假装它可达。

上一轮 roadmap 失败的原因正是把不可达的目标留在计划里、然后烂尾；
本轮的选择是**把不可达的部分显式登记、把可达的部分继续做**。

## 七、复现方式

```bash
# binding 耦合分布
python -I - <<'PY'
import re
p="app/src/main/java/com/fongmi/android/tv/ui/activity/TmdbDetailActivity.java"
lines=open(p,encoding="utf-8",errors="replace").read().splitlines()
sig=re.compile(r"^    (?:private|protected|public)\s+(?:static\s+)?(?:final\s+)?[\w<>\[\], .?@]+?\s+(\w+)\s*\(")
# 逐方法花括号配平，统计 body 里 binding\.(\w+) 的去重数量
PY

# 行数趋势
git log --oneline -- docs/tasks/T5-B-decision-basis-binding-distribution.md
```

---

## 附：同批核实的 4.5 状态（结论同样成立）

写本 ADR 时顺带核了 4.5「测试源集合并」的剩余部分，结论是**它不能先于 4.6 完成**。

### 实测

| 项 | 数量 |
|---|---:|
| `test` / `testLeanback` / `testMobile` | 787 / 49 / 109 |
| `testMobile` 中**真正阻塞**合并的测试 | **42 / 109** |
| `testLeanback` 中真正阻塞的 | 0（该类文件的阻塞已在早前批次移入 `test`） |
| `leanback ∩ mobile` 同名同 FQN 类 | **62** |
| 其中 `main` 也有的 | **0** |

「真正阻塞」的口径含同包免 import 引用——42 个测试引用的是
`VideoActivity` / `HomeActivity` / `SiteDialog` / `ConfigDialog` 这类
**只存在于 flavour 源集、main 里没有**的类。

### 为什么不能先做 4.5

`test` 源集为**两个变体各编译一次**：

```
leanback 变体: main + leanback + test
mobile 变体:   main + mobile  + test
```

一个移入 `test` 的测试若引用 `VideoActivity`，mobile 变体编译时它会解析到
**mobile 版**——而 62 对同名类里 `VideoActivity` 两侧 API 差异达 387/316 个成员。
编译失败或行为改变都是必然的。

**所以 42 个测试的解锁条件是「这 62 个类合进 `main`」**，也就是 4.6 / §4.8 单包化的工作。
在 flavor 维度仍存在时，4.5 最多只能做到 67/109 + 全部 49 个 `testLeanback`
（后者已经清空），**无法完成"合并"这个动作**。

### 与阶段 3 的共同点

两者都被同一个东西挡住：**flavor 维度**。

- 阶段 3 的 `TmdbDetailActivity` 是 `main` 单份，不受阻塞，但受 `binding` 耦合限制（本 ADR 第一节）；
- 4.5 的 42 个测试受 flavor 维度限制。

**能同时解开两者的只有 §4.8 单包化**：62 个类合进 `main` → 4.5 可合并 → 4.6 可删维度 →
阶段 5 的模块边界才成立。这是任务队列里唯一有量级效应的动作，但它改变 APK 构建方式，
需要明确授权。
