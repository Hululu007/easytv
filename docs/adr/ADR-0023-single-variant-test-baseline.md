# ADR-0023：单包化之后的测试基线重建

- **状态**：已决定（基线重建，尚未达标）
- **日期**：2026-11-29
- **批次**：T6-4.6-c6 收尾 · 批次 2
- **相关**：ADR-0021（基线重冻）、ADR-0022（Robolectric 限定符限制）

> **编号说明**：收尾指令把本份记为 ADR-0020，该编号已被
> `delete-mode-by-package-and-qualifier` 占用；ADR-0021/0022 亦已使用，
> 故为 ADR-0023。

## Context

c6 删除 `mode` 维度后只剩一个测试变体 `testArm64_v8aDebugUnitTest`。旧基线
（`6,118 用例 / 21 失败 / 6,094 通过`）属于「mobile 变体 + 双测试源集」时代，
它的三个前提现在都不成立：

1. **变体名不存在**。`testMobileArm64_v8aDebugUnitTest` /
   `testLeanbackArm64_v8aDebugUnitTest` 已随 `mode` 维度一起删除。
2. **用例基数变了**。`app/src/testLeanback` 与 `app/src/testMobile` 在
   `3029dd0` 并入 `app/src/test`，两个源集里从未在其他变体跑过的用例现在都进来了
   （6,118 → 6,618，+500）。
3. **失败集合变了**。合并后的测试树在 `3b7b785` 之前**根本编译不过**——
   15 个 javac 错误（`VideoActivityLayoutTest` 里 9 处调用已被删除的
   `findMobileJavaPath()`/`findLeanbackJavaPath()`）。也就是说上一轮记录的
   「546 条失败」是在一个连测试都没跑起来的树上统计的，那个数字本身不可信。

`test-gate.sh` 也还停留在双变体形状：任务名、`--variant` 参数、
`baseline_leanback` 分支全部指向已删除的任务，属于「永远报未记录基线」的死代码。

## Decision

### 1. `test-gate.sh` 改为单变体

- 任务固定为 `:app:testArm64_v8aDebugUnitTest`，结果目录
  `app/build/test-results/testArm64_v8aDebugUnitTest`。
- 删除 `--variant` / `--record-leanback` 参数、`VARIANTS` 表、
  `baseline_leanback` 判定分支、`_leanback-baseline.pending.json` 生成逻辑。
- 保留全部三条可信性校验（源码 mtime 比结果新即红、结果类数 < 50 判为过滤残留、
  `passed >= floor` 与「失败集合 ⊆ known_failures」双条件）。

### 2. `tests.baseline` 的处置：**保持旧值不动，另立新块**

`passed_floor` **不上调**到当前实测值。理由：当前 6,145 通过里包含 452 条
`known_failures` 之外的失败所对应的「其他用例」，把 floor 提到 6,145 等于承认
「这 452 条可以长期存在」，正是本轮要消除的「用登记掩盖不确定性」。

新基线块 `tests.baseline_single_package` 记录实测事实，`status: "not-yet-accepted"`：

| 字段 | 旧 `baseline` | 新 `baseline_single_package` |
|---|---|---|
| task | `:app:testMobileArm64_v8aDebugUnitTest`（已删除） | `:app:testArm64_v8aDebugUnitTest` |
| total_cases | 6,118 | **6,618** |
| failed | 21 | **470** |
| skipped | 3 | 3 |
| passed | 6,097 | **6,145** |
| passed_floor | 6,094 | **6,094（沿用，不上调）** |
| known_failures | 21 条 | 21 条（不变） |
| 基线外失败 | 0 | **452** |

### 3. `baseline_leanback` 标注为已并入

保留字段但加 `status: "merged-into-single-variant"` 与说明，避免有人以为还能跑
leanback 变体；实际判定已不再读取它。

### 4. 用例数 +500 的来源

| 来源 | 用例数 |
|---|---:|
| 旧 mobile 变体（`app/src/test` + `app/src/testMobile`） | 6,118 |
| `app/src/testLeanback` 并入、此前在 mobile 变体从未执行 | **+500** |
| 合计 | 6,618 |

`source_text_locks_by_set` 同步从 `{test:144, testMobile:48, testLeanback:26}`
变成 `{test:218}`——218 = 144+48+26，合计不变，只是三个源集的名字合并成一个。

## 与验收条件的关系：本轮**没有**达成 `test-gate` 绿

必须明确：重建基线≠门禁变绿。当前实测 452 条基线外失败，按
`test-gate.sh` 的判定规则**必须是红的**，而且应当保持红。

分类与处置：

| 桶 | 条数 | 性质 | 处置 |
|---|---:|---|---|
| Assertion | 243 | c6 前提取消（「两侧内容不同」不再成立） | 需逐条三选一，见批次 1c |
| NoSuchFile | 122 | 46 个类各自手写路径，无全局模式 | 逐类手改，见批次 1a 剩余 |
| Inflate | 56 | Robolectric 不加载 `-television` 资源 | ADR-0022：接受限制，保持红 |
| Other | 37 | 未分类 | 逐条查 |
| IndexOOB | 12 | 未分类 | 逐条查 |

其中 56 条按 ADR-0022 是**结构性不可解**的，因此 `test-gate` 在 c6 收尾阶段
不可能变绿。这是 ADR-0022 的直接后果，不是本轮工作的缺陷。

## Alternatives

- **把 452 条全部写进 `known_failures`。** 否决。这正是用户上一轮点名的
  「聚合用例藏 18 条失败」的翻版；`known_failures` 的语义是「既有失败不是回归」，
  不是「本轮失败的停车场」。
- **把 `passed_floor` 上调到 6,145 让门禁绿。** 否决。等于把 452 条失败合法化。
- **保留双变体门禁形状。** 不可能：任务名已不存在，脚本会直接报「没有测试结果」。
- **先修完 452 条再改门禁。** 顺序反了。门禁必须先说真话，才能用来驱动收敛；
  否则每修一批都无法判断净效果。

## Consequences

- `test-gate.sh` 从此只有一个变体，不再有指向已删除任务的死分支。
- `test-gate` **现在是红的**，且短期内保持红（56 条结构性 + 其余待收敛）。
  这是设计意图：门禁重新具有分辨力，任何新增失败都会被立刻点名。
- `tests.baseline` 仍保留旧值作为历史锚点；新块标注 `not-yet-accepted`，
  等 452 条收敛到只剩 ADR-0022 的 56 条之后再改写为正式基线（届时
  `passed_floor` 按那时的实测值重新取值）。

## Rollback

回滚本 ADR 的提交即可恢复双变体形状的 `test-gate.sh`。注意：回滚后脚本会因
`testMobileArm64_v8aDebugUnitTest` 任务不存在而直接报错——所以回滚等于把门禁
变成不可运行状态，不建议。

## 验证

```
bash scripts/arch/test-gate.sh --no-run
# 期望：[arm64_v8a] tests=6618 failed=470 passed=6145 classes=937
#       TEST GATE FAILED: 452 failure(s) outside known_failures   ← 已知且应当如此
```
