# ADR-0045：豁免到期机制改为日期制 —— `expires_stage` 曾是死的

- **状态**：已定稿
- **日期**：2026-12-02
- **批次**：T10-0（批次 0.1）
- **相关**：ADR-0021（二次上调）、ADR-0026（`approved-drift` 到期条件重述）、ADR-0046（本批重冻与归零）

## Context

`approved-drift.json` 是门禁的「显式豁免」通道。它的设计意图写在
`_readme` 第 2 条：

> `expires_stage` 是失效阶段号，到达后 `guard.sh` 直接判红——豁免必须被清掉，
> 不能变成永久基线。

**但这个机制事实上是死的。**

`guard.sh` 的判据是：

```python
CURRENT_STAGE = int(drift.get("stage", 0))
...
if isinstance(expires, int) and CURRENT_STAGE >= expires:
    failures.append("... expired at stage %s ...")
```

而 `approved-drift.json` 的 `stage` **停在 2**：

```json
{ "stage": 2, "entries": [ { ..., "expires_stage": 6 } ] }
```

`2 >= 6` 为假，于是这条 `expires_stage: 6` 的豁免**永远不会触发**。
项目早已在阶段 5，豁免却表现得像永久基线——**正是 `_readme` 第 2 条要禁止的状态。**

这是「自动化守卫依赖一个手工维护的变量」的典型失效：没人记得在阶段推进时改 `stage`，
于是守卫从「到期判红」退化成「永远绿」。

## Decision

**采纳方案 A：日期制。**

1. `guard.sh` 的 `check_drift_entries()` 现在接受两种到期条件，**任一到期即红**：

   | 字段 | 形式 | 依赖 |
   |---|---|---|
   | `expires_stage` | `int` | 手工维护的 `stage`（保留兼容） |
   | **`expires_on`** | **`"YYYY-MM-DD"`** | **系统时钟**（不依赖任何手工变量） |

2. 字段校验同步放宽：`expires_stage` 不再是无条件必填，改为
   **「至少要有 `expires_stage` 或 `expires_on` 之一」**。两者都给则任一到期即红。

3. `expires_on` 有格式校验：必须是 `YYYY-MM-DD` 且能被 `datetime.date.fromisoformat`
   解析，否则直接判红（防止 `"2026-13-45"` 这种「永远不到期」的假日期）。

4. **此后新开豁免一律用 `expires_on`。** `expires_stage` 只为兼容既有条目保留，
   且既有条目也已清空（ADR-0046）。

## Alternatives

- **A（采纳）：日期制。** 用系统时钟替代手工变量，机制无法再被「忘记更新」绕过。
- **B：`stage` 改为从 `stage.txt` 读取。** 否决。它仍然是**手工维护**的文件——
  只是把「忘记改 json」换成「忘记改 txt」。失效模式完全一样，只是多一个文件。
  日期制的关键优势是**不需要任何人记得维护它**。
- **C：强制要求 `expires_stage`，把 `stage` 更新纳入每阶段门禁。** 否决。
  「每个阶段门禁时更新 stage」本身就是 B 的变体，同样依赖人的记性。
- **D：删掉豁免通道，只允许重冻。** 否决于本轮。豁免对「临时脚手架」仍有价值
  （例如某个批次需要短暂加行），只是必须带一个**不会被遗忘**的到期条件。

## Consequences

- `guard.sh` 多一个 `import re`（`check_drift_entries` 用它校验日期格式）。
- 已实测验证机制真的生效（见 §验证）：过期日期判红、未来日期通过、
  当前空表通过——**两个方向都测了**，不是只测「不误报」。
- `approved-drift.json` 的 `stage` 更新为 5 仅为可读性对齐，并加了
  `_stage_note` 说明它不再是唯一判据。
- **机制层面的收益**：以后任何人都无法通过「不改 stage」让豁免永久留着。

## Rollback

`git revert` 本 ADR 的提交即可：恢复 `check_drift_entries` 的单条件版本、
去掉 `import re`、还原 `approved-drift.json` 的 `stage`/`_stage_note`。
回滚不影响任何运行期行为——本 ADR 只改门禁脚本。

## 验证

用一条**已过期**的假豁免验证机制生效：

```
$ # 临时插入 expires_on: "2026-01-01"
$ bash scripts/arch/guard.sh
GUARD FAILED: 1 metric regression(s) vs docs/refactoring/baseline
  approved-drift[0]: drifted allowance expired on 2026-01-01 (today 2026-12-02)
                    — delete the entry or close the debt
```

用一条**未来**日期验证不误报：

```
$ # 临时插入 expires_on: "2027-12-31"
$ bash scripts/arch/guard.sh
GUARD OK: all metrics are at or better than baseline
```

还原为真实（空）表后：

```
$ bash scripts/arch/guard.sh
GUARD OK: all metrics are at or better than baseline
$ bash scripts/arch/guard.sh --self-test
SELF-TEST OK: current tree is clean, all 6 synthetic regressions were caught,
              tolerance boundary and drift expiry both behave.
```
