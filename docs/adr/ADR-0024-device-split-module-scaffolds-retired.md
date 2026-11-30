# ADR-0024：按设备拆分的模块脚手架作废（`:feature-api` / `:feature-tv` / `:feature-phone`）

- **状态**：已定稿
- **日期**：2026-11-30
- **批次**：T7-0（阶段 5 前置评估）
- **相关**：ADR-0002（单包化）、ADR-0004（flavor 收敛先于模块抽取）、ADR-0006（library 模块不声明 mode 维度）、ADR-0021（基线重冻）
- **Supersedes**：`866176e` 的模块脚手架决策（未编号；见下）

## Context

`866176e`（2026-11-29 11:17）新增了三个空 Android library 模块：

```
:feature-api     namespace com.fongmi.android.tv.feature.api
:feature-tv      namespace com.fongmi.android.tv.feature.tv
:feature-phone   namespace com.fongmi.android.tv.feature.phone
```

它们的建立依据写在提交信息里，是**按编译期设备维度**承接 flavour 源码：

> ```
> leanback-only 34 classes: 26 reference app's R, 27 use databinding, 2 use neither
> mobile-only   23 classes: 19 reference app's R, 22 use databinding, 0 use neither
> ```
> 「So the split cannot be batched: it has to move resources + classes together in one commit」

即：`:feature-tv` 装 `app/src/leanback/java` 的 34 个类，`:feature-phone` 装
`app/src/mobile/java` 的 23 个类，`:feature-api` 装两者共用的跨模块接口。

**这个前提被 c6 直接取消了。** 实测（`master@20192b8`）：

| 项 | 脚手架建立时 | 现在 |
|---|---|---|
| `app/src/leanback` 目录 | 存在（37 类 / 23,438 行） | **不存在** |
| `app/src/mobile` 目录 | 存在（27 类 / 19,718 行） | **不存在** |
| `flavor.dup_files` | 3 | **0** |
| `offenders.isLeanback_callsites` | 3 | **0** |
| 设备差异的载体 | 编译期 flavor | 运行期 `DeviceModePolicy`（`device/` 包，3 文件 172 行） |

原 `leanback`/`mobile` 的 57 个阶级别搬进了 `app/src/main/java/.../{tv,phone}` 子包，
共用同一个 `app` 模块、同一份 `R`。**「TV 代码」与「手机代码」不再是物理上可分离的
两个文件集合**——同一个 `VideoActivityTv` 与 `VideoActivityPhone` 现在是同一个模块里
按运行期 `DeviceModePolicy` 选中的两个实现，它们引用同一套资源、同一套 `R`。

三个脚手架的源文件数实测均为 **0**；`app/build.gradle` 没有任何
`implementation project(':feature-*')`；全仓除 `settings.gradle:29-31` 外零引用。

## Decision

**删除 `:feature-tv` 与 `:feature-phone`，以及 `:feature-api`。**

1. `:feature-tv` / `:feature-phone` 的**目标集合已不存在**。它们不是「尚未填充」，
   而是没有东西可装——按设备划分的模块在单包化之后没有对应的物理边界。
2. `:feature-api` 的存在理由仅仅是「为上面两个提供跨模块接口」。消费者消失，
   接口层随之失去理由。空接口模块不是架构，是占位符。
3. **不在同一动作里改名为 `:core` 等新模块**。先建模块再找内容，正是
   `AGENTS.md` §1 禁止的「超前的抽象设计」。第一个真实模块（`:core`，2 文件 117 行）
   会在 T7 第一刀落地时按实际内容建立，而不是现在空建一个再改名。

模块抽取的**正确顺序**改由 `docs/tasks/T7-0-stage5-assessment.md` §4 承载：
按「出边最少 → 最多」剥洋葱，第一刀是 `:core` + `:device`（5 文件 289 行，
零 `R`、零 databinding 引用）。

## Alternatives

- **A：保留三个脚手架，视作「阶段 5 的预留位」。** 否决。空模块会让下一个人以为
  「按设备拆分仍然有效」，从而照着 `866176e` 的思路再走一遍已经失效的路。
  `settings.gradle` 里三个空的 `include` 是**误导性的架构声明**，不是无害的占位。
- **B：把 `:feature-tv`/`:feature-phone` 改名为业务 feature（`:feature-playback` 等）。** 否决。
  改名不改变「模块内容为空」这一事实，而且业务 feature 的边界应当由
  `dep-graph.sh` 的出边数据决定，不是由一次改名决定。等第一刀跑通、顺序被验证后再建。
- **C：保留 `:feature-api`，因为它「总归要有」。** 否决。它现在没有任何内容，
  而且它的命名（`feature`）承诺了一种按业务切分的结构，与实际第一刀（`core`/`device`，
  基础设施而非 feature）不符。
- **D：不动，等模块抽取时一并处理。** 否决。这三个空模块会进入阶段 5 的评估基线，
  让「当前有几个模块、各装什么」这个问题持续产生错误答案。

## Consequences

- `settings.gradle` 从 8 个 `include` 回到 5 个真实模块：`:app`、`:catvod`、`:chaquo`、
  `:nodejs`、`:quickjs`。
- 阶段 5 的起点变得诚实：**当前没有任何 library 模块承载 app 代码**，
  第一刀是真正的第一刀，而不是「往已有空壳里塞东西」。
- 损失：无。三个模块零源文件、零引用、零构建产物，删除不影响任何编译单元。
- 风险：若将来确实需要按业务切分，需要重新建模块并写新的 ADR。这是**期望的**约束——
  新模块必须带着内容一起出现。

## Rollback

`git revert` 本 ADR 的提交即可：恢复 `settings.gradle` 的三行 `include` 与三个
`build.gradle` 目录。回滚不涉及任何源码，因为被删的模块本来就没有源码。

## 验证

```
bash scripts/arch/guard.sh                 # 必须绿
bash gradlew :app:assembleArm64_v8aDebug   # 必须 BUILD SUCCESSFUL
bash gradlew :app:assembleArmeabi_v7aDebug # 必须 BUILD SUCCESSFUL（改了 settings.gradle → 双 ABI 都要验）
bash scripts/arch/badging-gate.sh          # 改了构建图 → 必须跑
```

删除空模块**不应**改变任何指标：`metrics.sh` 只统计 `.java` 文件，
三个模块各 0 个，故 `totals.java_files`/`java_lines` 前后一致。若出现变化，说明
删错了东西，必须回滚。
