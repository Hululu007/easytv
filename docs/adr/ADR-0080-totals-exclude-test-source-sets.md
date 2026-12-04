# ADR-0080：`totals.java_files` / `totals.java_lines` 排除测试源集，`approved-drift` 归零

- **状态**：已定稿
- **日期**：2026-12-04
- **批次**：T12-35-totals-caliber
- **相关**：ADR-0026（行数目标按 `main` 计量）、ADR-0021（基线策略 v2 / drift 通道）、ADR-0045（`expires_on` 日期制）、ADR-0078（`PlaybackStateView`）、ADR-0079（可靠性门禁）

## Context

`approved-drift.json` 在封版时是 4 条，全部是同一件事的产物：

| # | 指标 | 增量 | 来源 |
|---|---:|---:|---|
| 1 | `totals.java_files` | +1 | `T12-31`：新增 `playstate/PlaybackStateView.java` |
| 2 | `totals.java_lines` | +30 | 同上 |
| 3 | `totals.java_files` | +1 | `T12-34`：新增 `ForwardingShellManifestSmokeTest.java` |
| 4 | `totals.java_lines` | +140 | 同上（测试类本体） |

其中 **3、4 两条完全不涉及生产代码**：它们存在的唯一原因是 `metrics.sh` 的
`java_file_metrics(root)` 遍历**整棵树**，把 `app/src/test/` 的 949 个文件也数了进去。
于是「写了一个测试」这个纯粹的好事会撞红债务门禁，只能开一条到 2027-06-30 的豁免。

这个模式在本仓库已经栽过两次：

1. 第一次 70 条无上限豁免（基线策略 v1），被 ADR-0021 收成 1 条。
2. 第二次那条 `stage=2` 的永不过期豁免，被 ADR-0045 引入 `expires_on` 日期制才收口。

两次的共同形态都是：**指标口径包含了它不该保护的东西** → 正常工程行为触发门禁 →
开豁免 → 豁免变成永久基线。ADR-0026 已经为行数单立了 `totals.main_java_lines`
（只计 `app/src/main/java`），但**总量指标当时没有跟着改口径**，缺口留到了本轮。

### 旧口径的实际构成（HEAD `ba1fd51`，实测）

```
totals.java_files = 2,707    totals.java_lines = 578,548
                                   |
      +----------------------------+----------------------------+
      |                                                         |
  各模块 src/main/java                                   test / androidTest / 变体
  1,693 文件 / 420,105 行                                1,014 文件 / 158,443 行
      |                                                         |
  app 1,506 / 402,716                                 app/src/test  949 / 146,758
  其余 12 模块 187 / 17,389                           app/src/androidTest 48 / 9,337
                                                      catvod/src/test 11 / 1,111
                                                      app/src/debug  2 / 267
                                                      app/src/full   1 / 493
                                                      chaquo/src/full 3 / 477
```

测试与变体代码占全树 27.4% 的行数、37.5% 的文件数。把它们算进「债务不得增长」
等于要求**删测试换数字**，与 `test-gate.sh` 的 6,605 用例下限直接冲突。

## Decision

1. **`totals.java_files` / `totals.java_lines` 的口径改为 `<module>/src/main/java/`**：

   ```
   MAIN_JAVA_RX = re.compile(r"^[^/]+/src/main/java/")
   ```

   不含 `test` / `androidTest` / `testMobile` / `testLeanback`，也不含变体源集
   `app/src/debug`、`app/src/full`、`chaquo/src/full`。

   判定用「模块前缀 + `src/main/java`」而不是只认 `app`，因为已抽出 12 个模块
   （`core`/`device`/`impl`/`update`/`gitcloud`/`tts`/`cache`/`catvod`/`quickjs`/`chaquo`/`nodejs`/`exception`），
   它们的 `src/main` 同样是生产代码。只认 `app` 会让**拆模块凭空减少行数**——
   那正是 ADR-0026 批评过的「用口径换数字」。

2. **`totals.main_java_lines` 语义不变**（只计 `app/src/main/java`，402,716）。
   ADR-0080 之后它是 `java_lines` 的**真子集**，两者差额恒等于其余 12 模块的 `src/main`。

3. **数值跳变**：旧 2,707 文件 / 578,548 行 → 新 **1,693 文件 / 420,105 行**。
   降幅 1,014 文件（−37.5%）/ 158,443 行（−27.4%），逐项可对账（见下表）。
   这是**口径变化，不是代码减少**；任何跨 ADR 的对比都必须在同一口径下重算。

   | 排除项 | 文件 | 行 |
   |---|---:|---:|
   | `app/src/test` | 949 | 146,758 |
   | `app/src/androidTest` | 48 | 9,337 |
   | `catvod/src/test` | 11 | 1,111 |
   | `app/src/debug` | 2 | 267 |
   | `app/src/full` | 1 | 493 |
   | `chaquo/src/full` | 3 | 477 |
   | **合计** | **1,014** | **158,443** |

4. **`debt-baseline.json` 与 `debt-baseline.pinned.json` 的两个字段一并重冻到新实测值**
   （`java_files_max` = 1,693、`java_lines_max` = 420,105，容差照旧 1% / 50 行）。
   两层必须同步：只改工作基线会让 pinned 地板继续用旧口径的 2,707/578,423，
   pinned 就成了一个永远碰不到的空门槛，`guard.sh` 的「取更严者」退化成只看工作基线。

5. **`approved-drift.json` 的 4 条全部删除，归零。** 删除后 `guard.sh` 必须绿：
   口径变化已经把它们要放行的增长全部消掉，不需要再用豁免兜。

6. **已知不计入（有意收窄，登记上限）**：`app/src/debug`、`app/src/full`、
   `chaquo/src/full` 合计 6 文件 / 1,237 行不再受总量门禁保护。
   `ponytail:` 若变体代码超过 2,000 行或出现单文件坦克，升级路径是新增
   `variant_java_lines` 独立指标，而不是把它们塞回全树口径。

## Alternatives

- **A：保留全树口径，继续用 `approved-drift` 放行测试增长。** 否决。
  这正是前两次失败的形态。而且它把「写测试」和「加上帝类」放进同一个天平：
  两者都会撞红，于是红与红之间失去分辨力。豁免期到 2027 年，等于第三个永久豁免。

- **B：`totals.java_files` 只认 `app`，不认其余 12 个模块。** 否决。
  读起来更接近「起点 2,697 → 现在」的叙事，但代价是**每抽出一个模块就凭空少算行数**。
  当前 `:core`/`:tts`/`:cache` 等模块已搬出 17,389 行，只认 `app` 会让这些搬迁
  看起来是「删了 17k 行」，而实际它们还在 —— 用口径伪装收益，比旧缺口更糟。

- **C：把变体源集（debug/full）也纳入 `src/main` 口径。** 否决。
  它们确实会打进特定构建，但随构建类型增减；纳入后 `--fastRelease`/渠道包的
  加减会让总量指标抖动，制造假的回归。登记为已知上限（Decision §6）更诚实。

- **D：只改 `approved-drift`，不动口径。** 否决。那样两条 2027-06-30 的豁免
  仍在，下一个人加测试时会原样复用这个通道，缺口留着就一定会被再次踩到。

## Consequences

- **`approved-drift.json` 归零**，且「新增一个测试文件」不再是需要豁免的事件。
  这是本 ADR 的主要目的，已用实测证明（见「验证」§3）。
- 总量指标第一次只计量**它真正想保护的东西**：常驻生产代码规模。
  与 ADR-0026 的 `main_java_lines` 口径方向一致，两个指标的关系变得可解释
  （`main_java_lines ≤ java_lines`，差额 = 其余模块）。
- **跨 ADR 的数字不再可比。** `FINAL_REPORT.md`、`docs/refactoring/baseline/README.md`
  里 577,187 / 578,548 / 2,697 / 2,707 这些值全部是旧口径，本轮已在原处标注口径。
  历史 ADR（0021/0026/0031/0037 等）里的 `java_lines` 数字保持原样不改——
  它们是当时口径的实测记录，追改等于伪造历史；新 ADR 负责说明断点在这里。
- 风险：变体源集 1,237 行脱离总量门禁（Decision §6）。上限已登记升级路径。
- 风险：`<module>/src/main/java/` 这个正则会匹配任何以此结构出现的目录。
  实际扫描受 `_archlib.walk_files` 的 `SKIP_DIRS`（`build`/`.git`/`third_party`/
  `node_modules`）约束，不会被生成物命中。

## Rollback

`git revert` 本 ADR 的提交即可：恢复 `metrics.sh` 的全树遍历、两层基线的
2,707/578,423 与 2,705/578,330、以及 `approved-drift.json` 的 4 条。
回滚不影响任何运行期行为——本 ADR 只改计量与门禁数据。

## 验证

```bash
# 1. 新值必须与 per-module 合计精确相等（脚本对账，非估算）
bash scripts/arch/metrics.sh --json-out /tmp/m.json
#   totals.java_files = 1,693   totals.java_lines = 420,105
#   totals.main_java_lines = 402,716
#   java_lines - main_java_lines = 17,389 = 其余 12 模块 src/main 之和

# 2. 两层地基线一致，门禁绿
bash scripts/arch/guard.sh
bash scripts/arch/guard.sh --self-test

# 3. 「加一个测试文件」不再需要豁免 —— 实测
#    （新增 app/src/test/.../TotalsCaliberProbeTest.java，空测试类）
bash scripts/arch/guard.sh     # 必须仍绿，且 approved-drift 为空
rm app/src/test/.../TotalsCaliberProbeTest.java
bash scripts/arch/guard.sh     # 恢复绿

# 4. 单元测试门禁不受影响
bash scripts/arch/test-gate.sh --no-run
```
