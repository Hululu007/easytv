# ADR-0038：`source_text_locks` 口径修正 — 206 → 267，一次重冻而不是一次放宽

- **状态**：已定稿
- **日期**：2026-12-01
- **批次**：T9-1（批次 1）
- **取代**：TE 指令批次 1 退出条件里的「`source_text_locks = 241 ± 2`」——该数值
  在任何可行口径下都无法从当前树复现，正式由 **267 / 1,905** 取代（见 §2.1）
- **相关**：ADR-0025（记录口径缺陷，欠下这笔账）、ADR-0037（目标重定）、`T9-0`

## Context

ADR-0025 记录了一个缺陷并明确推迟：

> **不修改 `SOURCE_TEXT_RX`。** 补正则会把 68 个此前漏计的真实文本断言一次性
> 变成新债务，让 `guard.sh` 红在一个与本轮无关的原因上。这个缺陷应当在
> **单独的口径修正批次**里处理，配一条自己的 ADR 和重冻。

本文就是那个批次。

旧正则：

```python
SOURCE_TEXT_RX = re.compile(
    r"readJava\(|readSourceFile\(|Files\.readString\(|readMainJava|MainJavaPath"
)
```

它有两个方向的错误：

| 方向 | 表现 |
|---|---|
| **误计**（假阳性） | `Files.readString(` 是任何读文件的测试都会出现的东西。6 个类读的是**输出文件 / JSON / markdown**，不是 Java 源码 |
| **漏计**（假阴性） | 67 个类用 `read(sourcePath().resolve(Path.of("com","fongmi",...,"Foo.java")))` 这类写法读源码，一个模式都不匹配 |

ADR-0025 当年估的语义口径是 **241 类 / 1,659 用例**。本文实测是 **267 / 1,905**。
**估算与实测不一致，必须解释**（见 §2）。

## Decision

### 1. 口径改为「读调用 ∧ Java 源码目标」的合取

一个测试类算作 `source_text_locks`，当且仅当**两件事同时成立**：

```
SOURCE_TEXT_READ_CALL_RX  —— 存在一次读文件内容的调用
  Files.read*(  |  Files.newBufferedReader(  |  Files.lines(
  new String(Files…  |  static String read(  |  readJava(  |  readSourceFile(

SOURCE_TEXT_JAVA_SRC_RX   —— 读的目标确实是 Java 源码
  "…Foo.java"        .java 字面量
  Path.of("src","main",…)
  "src/main/java/…"
  Path.of("com","fongmi",…)                      本仓库测试读源码的惯用写法
  MainJavaPath | readMainJava | readJava( | readSourceFile(
  SourcePaths. | sourcePath()                    本仓库两个读源码 helper
```

两条口径单独使用都是错的（实测）：

| 判据 | 类 | 用例 | 为什么不行 |
|---|---:|---:|---|
| 只用 READ_CALL | 281 | 2,037 | 把「读了任意文件」算进来 |
| 只用 JAVA_SRC | 270 | 1,934 | 把常量名/注释里含 `.java` 的算进来 |
| **两者取交集（采纳）** | **267** | **1,905** | 语义精确 |

### 2. 为什么是 267 而不是 ADR-0025 的 241

ADR-0025 的 241 来自一棵**已经不存在的树**：

> 若把 `TestSource.read` 补进正则以免漂移，计数变成 **241**……

那个数字的前提是「172 处 `read(...)` helper 已收敛到 `TestSource` 工具类」。
那次重构**整批已 revert**，`TestSource` 在当前树里**一个引用都没有**：

```
$ grep -rn "TestSource.read(" app/src/test  →  0 hits
```

所以 241 是对「另一棵假想树」的推算，不是对当前树的测量。本文不追求复现它，
而是直接测当前树。**目标是测量的结果，不是测量的前提**——这条原则对指标口径同样适用。

### 2.1 正式裁决：「241 ± 2」已被 267 取代

TE 指令的批次 1 退出条件原本写的是 `source_text_locks = 241 ± 2`。
本文**正式声明该数值退出条件作废，由 267 / 1,905 取代**。理由与取证：

| 口径 | 类数 | 用例 | 是否可达 |
|---|---:|---:|---|
| 旧 5 模式（`SOURCE_TEXT_RX` 原样） | 206 | 1,507 | 可测，但语义错（ADR-0025） |
| 只用 READ_CALL | 281 | 2,037 | 可测，过宽 |
| 只用 JAVA_SRC | 270 | 1,934 | 可测，过宽 |
| **READ_CALL ∧ JAVA_SRC（采纳）** | **267** | **1,905** | **可测，语义正确** |
| ADR-0025 推算的「241」 | —— | —— | **不可测**：前提树不存在 |

「241 不可达」的直接取证（当前树实测）：

```
$ python -I - <<'PY'
# TestSource.read( 在当前树的引用数
0
# 有 `static String read(` 私有 helper 的类
169
# 旧 5 模式口径
206 类
# READ_CALL ∧ JAVA_SRC 口径
267 类
```

ADR-0025 的 241 由 **173 + 68** 构成：173 是「helper 化之后 `Files.readString`
口径的残余」，68 是「被 helper 掩盖、补进 `TestSource.read` 后重新暴露的类」。
这两个数**都只在 helper 已收敛的那棵树上成立**。当前树里 helper 仍是 169 份
各自独立的 `private static String read(...)`，`TestSource` 零引用——
**没有任何可行口径能从当前树得到 241**，因为 241 不是当前树的函数。

因此：
- 241 不是「差一点的近似值」，而是**测量对象本身不同**；
- 用 267 不是「放宽标准」，而是**换成唯一可测且语义正确的口径**（ADR-0038 §4 的收紧论证）；
- 后续任何引用 `source_text_locks` 的文档、ADR、任务清单，**一律以 267 / 1,905 为准**，
  不得再出现 241 / 1,659 作为「真实值」。

若将来确实需要 241 这个数，必须**先重建那棵树**（把 169 份 `read(...)` helper 收敛到
`TestSource` 并全部改调用点），那是一次独立的重构工程，且它的产物会是一个**新的**测量结果
——届时应当重新测量而非沿用 241。

### 3. 重冻：267 / 1,905 / 54,782

| 文件 | 字段 | 旧值 | 新值 |
|---|---|---:|---:|
| `debt-baseline.json` | `tests.source_text_locks_max` | 218 | **267** |
| `debt-baseline.json` | `tests.source_text_lock_cases_max` | 1,661 | **1,905** |
| `debt-baseline.json` | `tests.source_text_locks_by_set` | `{test: 218}` | **`{test: 267}`** |
| `debt-baseline.pinned.json` | 同上三项 | 同上 | **同上** |

### 4. 这次重冻是「收紧」而不是「放宽」——给出理由，不是断言

计数确实上升了（206 → 267，+61）。但**计数上升不等于门槛变松**，理由是判据变严了：

- 旧口径下，「读一个 JSON 就算文本锁」是**假阳性**，那些类本来不该被这个指标约束；
- 新口径要求「读的目标必须是 `.java` 源码」，这是一个**更强的**必要条件；
- 新算进来的 67 个类不是新债务，是**之前就在读源码、只是没人统计**的既有债务。

换句话说：**这个指标第一次看见了真实规模。** 指标值的上升，对应的是
「测量遗漏被补上」，而不是「代码质量下降」。

对照判据（红线 5 的等价性要求）：如果这是一次放宽，应该伴随**取消某条约束**。
本次没有任何约束被取消——

- `source_text_locks` 仍然必须**只减不增**（`check_at_most` 语义未变）；
- `passed_floor` **未动**（6,602）；
- `total_cases` / `failed` / `skipped` **未动**；
- 任何其它指标**未动**；
- `guard.sh --self-test` 的 6 个合成回归**全部仍被抓住**，包括
  `source_text_locks grow`（把当前值 +1 后必须报错）。

指令明确要求「**不允许**同时上调 `passed_floor` 或任何其他指标来配合」。
本文严格照办：本次只改了 `tests.source_text_*` 三项，其余 30+ 项指标逐位不变。

## Alternatives

- **A（采纳）：合取判据 + 重冻 267/1,905。** 计数诚实，判据比旧口径更严。
- **B：保留旧口径 206，不动。** 否决。这是 ADR-0025 已经否掉的选项——
  指标继续低报 61 个真实风险点，且任何「把 `Files.readString` 换成 helper」的重构
  都会让计数假降，门禁在说谎。
- **C：只补 `TestSource.read`，复现 ADR-0025 的 241。** 否决。`TestSource` 在当前树
  不存在（0 引用），补一个不存在的模式等于给口径加一个永远为 0 的分支，
  既不增加覆盖面也不减少误报——它只会让数字看起来符合旧预测。
- **D：把 267 当成新债务，同时上调 `passed_floor` 或放宽其它指标。** 否决。
  那是用「配合」掩盖口径变化，指令明文禁止。

## Consequences

- `source_text_locks` 从 206 → **267**，`source_text_lock_cases` 从 1,507 → **1,905**，
  `source_text_lock_lines` 从 43,860 → **54,782**。三者都是**口径修正的直接结果**。
- **退役路线图的规模被重新量化**：之前按 206 排的批次（T8-19 的「第二批 4 个」、
  T8-28 的「§6 第 6 行达标」）是在低报 61 个类的基数上做的。若要按真实规模重排，
  应当以 267 为起点重新配额。
- ADR-0025 的「两个数字并存」（门禁 215 / 语义 241）状态**终结**：
  从此只有一个数字 267，它同时是门禁口径和语义口径。
- `guard.sh` 与 `--self-test` 均绿；指标值变化**只**发生在 `tests.source_text_*`。
- 风险：`source_text_lock_lines` 也随口径一起变了（43,860 → 54,782），
  但该指标当前不在 `guard.sh` 的 `check_at_most` 链路上（只被记录）。
  若将来要接门禁，必须以 54,782 为起点。

## Rollback

`git revert` 本 ADR 的提交即可。回滚会恢复 `_archlib.py` 的单一 `SOURCE_TEXT_RX`、
`metrics.sh` 的单条件判定，以及 `debt-baseline*.json` 的 218/1,661。
回滚**不影响任何运行期行为**——本 ADR 只改计量。

## 验证

```
bash scripts/arch/metrics.sh            # source_text_locks=267 cases=1905 lines=54782
bash scripts/arch/guard.sh              # 重冻前必红（已记录），重冻后必须绿
bash scripts/arch/guard.sh --self-test  # 6 个合成回归全部仍被抓住
```

重冻前的红（保留作为「门禁第一次看见真实债务」的证据）：

```
GUARD FAILED: 2 metric regression(s) vs docs/refactoring/baseline
  tests.source_text_locks: 267 > ceiling 218
  tests.source_text_lock_cases: 1905 > ceiling 1661
```
