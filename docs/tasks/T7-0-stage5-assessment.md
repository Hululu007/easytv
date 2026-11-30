# T7-0：阶段 5（模块抽取）前置评估

> **状态**：评估完成；**§4 的前两刀已实施**（`:core`、`:exception`）。
> 本文回答「从哪开始、拆哪些、脚手架去留、目标数字怎么达到」。
>
> **前置**：c6（单包化）已完成并合入 `master`（`20192b8`）。
> 本文所有数字都在 `master@20192b8` 上重测，**不是** c6 之前的历史数据。
> 实施记录见 §8。

## 恢复锚点（Recovery anchor）

- **目标**：在开工抽模块之前，把阶段 5 的起点、顺序、脚手架去留和回收目标写死。
- **状态**：评估完成；脚手架已删（ADR-0024）；`:core`、`:exception` 已抽出。
- **已完成**：SCC 重测、三脚手架判定与删除、抽模块顺序、回收目标对齐、两刀实施。
- **下一步（恰好一个）**：`:device` 抽取，但必须先解决它的 14 处包级私有
  `resolve(...)` 测试调用（见 §8.4）——那是本批次唯一未解的技术前置。

---

## 1. 先把起点说清楚：c6 改变了什么

阶段 5 上一轮的评估（`docs/tasks/T6-4.6-c6-module-split-assessment.md`）是在
**双 flavor 世界**里做的，其核心结论是「flavour 类无法单独搬，因为 R 与 databinding
只存在于 `app`」。c6 之后这个前提已经消失：

| 项 | c6 之前（评估文档记录） | 现在（实测 `20192b8`） |
|---|---|---|
| `mode` 维度 | 存在 | **已删除** |
| `app/src/leanback`、`app/src/mobile` | 存在 | **不存在**（`ls` 均为 no such directory） |
| `flavor.dup_files` | 3 | **0** |
| `offenders.isLeanback_callsites` | 3 | **0** |
| 设备差异的表达方式 | 编译期 flavor | 运行期 `DeviceModePolicy`（`device/` 包，3 文件 172 行） |
| 测试变体 | 2 个（mobile / leanback） | **1 个** `testArm64_v8aDebugUnitTest` |

> **含义**：旧评估里「必须一次性迁移 300+ 文件、中间态不可编译」的结论**已失效**。
> 那份文档继续作为历史记录保留，但**不要用它来规划阶段 5**。

---

## 2. SCC 重测（本批第一件事）

```
bash scripts/arch/dep-graph.sh --json-out build/depgraph.json
```

实测（`master@20192b8`）：

```
package_count = 47
edge_count    = 329
bidirectional_pairs = 23        (pinned 上限 23，目标 0)
cycle_count   = 1
ui_to_player_files = 49         (目标 0)
```

### 2.1 强连通分量：**1 个，包含 31 个包**

上一轮记录的是「9 个目标模块全在一个 29 包 SCC 里」。**现在重算的结果是 31 个包**——
比旧数据多了 2 个，不是变好了，是 c6 把 flavour 代码搬进 `main` 之后更多的包被卷进来。

SCC 成员（31）：

```
ai  api  bean  browse  cache  db  dlna  event  following  gitcloud
history  impl  lab  model  node  playback  player  plugin  receiver
remote  server  service  setting  subtitle  theme  title  ui  update
utils  viewing  web
```

不在 SCC 里的包（16）：`(root)`、`App`、`BuildConfig`、`Constant`、`Product`、`R`、
`Updater`、`androidx/media3/mpvplayer`、`content`、`core`、`databinding`、`device`、
`exception`、`nodejs`、`tts`、`widget`。

### 2.2 双向依赖 23 对（按 total 降序）

| # | A | B | A→B | B→A | total |
|---:|---|---|---:|---:|---:|
| 1 | `player` | `ui` | 6 | 162 | **168** |
| 2 | `player` | `setting` | 79 | 24 | **103** |
| 3 | `api` | `bean` | 72 | 19 | 91 |
| 4 | `service` | `ui` | 3 | 63 | 66 |
| 5 | `bean` | `playback` | 6 | 56 | 62 |
| 6 | `bean` | `utils` | 38 | 24 | 62 |
| 7 | `player` | `utils` | 53 | 6 | 59 |
| 8 | `bean` | `setting` | 14 | 31 | 45 |
| 9 | `api` | `utils` | 36 | 7 | 43 |
| 10 | `ui` | `web` | 28 | 12 | 40 |
| 11 | `api` | `setting` | 21 | 11 | 32 |
| 12 | `bean` | `db` | 10 | 18 | 28 |
| 13 | `server` | `setting` | 16 | 5 | 21 |
| 14 | `bean` | `following` | 7 | 13 | 20 |
| 15 | `player` | `service` | 4 | 7 | 11 |
| 16 | `setting` | `utils` | 8 | 2 | 10 |
| 17 | `api` | `player` | 2 | 7 | 9 |
| 18 | `api` | `web` | 3 | 6 | 9 |
| 19 | `player` | `server` | 4 | 4 | 8 |
| 20 | `bean` | `event` | 3 | 4 | 7 |
| 21 | `dlna` | `service` | 1 | 4 | 5 |
| 22 | `node` | `playback` | 2 | 1 | 3 |
| 23 | `receiver` | `utils` | 1 | 1 | 2 |

**`player ↔ ui` 的 168 是最大的一块**，其中 `ui → player` 占了 162。
这就是 `ui_to_player_files = 49` 的根：49 个 `ui` 文件里共 162 处 import `player`。
阶段 5 的 `ui_to_player_files = 0` 必须先解决这一条，否则任何 `:player` 模块都不能真正独立。

---

## 3. 三个脚手架的去留

### 3.1 现状：**三个都是零源文件的空壳**

```
:feature-api    namespace com.fongmi.android.tv.feature.api      src 下 .java = 0
:feature-tv     namespace com.fongmi.android.tv.feature.tv       src 下 .java = 0
:feature-phone  namespace com.fongmi.android.tv.feature.phone    src 下 .java = 0
```

`settings.gradle:29-31` include 了它们，`app/build.gradle` **没有任何一条**
`implementation project(':feature-*')`。全仓除 `settings.gradle` 外零引用。

### 3.2 判定：**按设备划分，c6 之后已失效 → 作废并删除**

证据是脚手架提交 `866176e` 自己的提交信息：

> ```
> leanback-only 34 classes: 26 reference app's R, 27 use databinding, 2 use neither
> mobile-only   23 classes: 19 reference app's R, 22 use databinding, 0 use neither
> ```
> 「So the split cannot be batched: it has to move resources + classes together」

这两个模块的**唯一设计目的**是承接 `app/src/leanback/java`（34 类）与
`app/src/mobile/java`（23 类）两个**编译期设备分支**的物理搬迁。

c6 之后：

- `app/src/leanback` 与 `app/src/mobile` **目录已不存在**，被搬迁的 57 个类现在
  在 `app/src/main/java/.../{tv,phone}` 子包里，共用同一个 `app` 模块与同一份 `R`；
- 设备差异改由运行期 `DeviceModePolicy` 表达，**不存在**「TV 代码」和「手机代码」
  两个物理上可分离的集合；
- 因此 `:feature-tv` / `:feature-phone` 没有任何东西可以装。它们不是「尚未填充」，
  而是**目标集合已经不存在**。

**处置：删除 `:feature-tv` 与 `:feature-phone`，以及 `settings.gradle` 中对应的两行。**

### 3.3 `:feature-api` 单独判定：**也删除，但理由不同**

`:feature-api` 的设计目的是「给 `:feature-tv` / `:feature-phone` 提供跨模块接口」。
它的两个消费者不存在了，接口层就失去了存在理由——**空接口模块不是架构，是占位符**。

但如果只是把它改名成 `:core` 之类的，那又变成「先建模块再找内容」，
正是 `AGENTS.md` §1 禁止的「超前的抽象设计」。

**处置：三个一起删除。** 等 §4 里第一个真正有内容的模块（`:core`）抽出来时，
再按实际需要建——那时模块里已经有 2 个文件、117 行真实代码，不是空壳。

### 3.4 这需要一条 ADR

删除脚手架是**撤销上一轮的设计决策**，必须留档，否则下一个人会看到
`866176e` 的提交信息并重新建出它们。→ **ADR-0024：按设备拆分的模块脚手架作废**
（见 §7）。

---

## 4. 模块切分顺序：按「出边最少 → 最多」剥洋葱

判定标准（用户给定）：**抽出来后模块内部对 `app` 的 import 数 = 0**。

### 4.1 第一梯队：可以立刻抽、零阻断

| 顺序 | 候选包 | 文件 | 行数 | 包外依赖（去重） | R | databinding | SCC |
|---:|---|---:|---:|---|---|---|---|
| **1** | `device` | 3 | 172 | `core.AppContext`、android.* | ❌ | ❌ | 否 |
| **2** | `core` | 2 | 117 | `com.fongmi.hook.Hook`（`app/libs/hook-release.aar`）、android.content | ❌ | ❌ | 否 |
| **3** | `exception` | 1 | 12 | `androidx.annotation.Nullable`、`java.util.concurrent` | ❌ | ❌ | 否 |

**为什么这三个能立刻抽**：c6 之前阻断搬迁的两个硬条件（引用 `app.R`、引用 databinding）
在它们身上**都不成立**——这是实测 `grep "^import "` 的完整结果，不是抽样。

**依赖前置**：

- `:device` 依赖 `:core`（`RuntimeDeviceModePolicy` import `core.AppContext`）
  → **`core` 必须先抽或同批抽**；
- `:core` 依赖 `hook-release.aar` → 该 aar 需要从 `app/libs` 提升为模块级依赖，
  或 `:core` 用 `compileOnly` 声明。这是本梯队唯一的工程细节；
- `:exception` 零依赖，可任意时刻抽。

**推荐第一刀：`:core`（连同 `:device` 一起）**。理由：

1. `core` 是全仓入边第二多的包（in=22），抽出去之后 `AppContext` / `AppHooks`
   的引用方全部改为依赖模块，一处改动覆盖 22 个文件；
2. `device` 只依赖 `core`，两者同批抽可以避免「先抽 `device` 再回头改 `core`」的返工；
3. 合计 5 文件 289 行——**这是整个阶段 5 里最小的一刀**，适合验证流程。

### 4.2 第二梯队：需要先做去环

| 顺序 | 候选包 | 文件 | 行数 | 出边入 SCC | 阻断 |
|---:|---|---:|---:|---:|---|
| 4 | `ai` | 2 | 739 | 1（→`bean`） | 单向出边，需 `bean` 先行或接口反转 |
| 5 | `impl` | 15 | 266 | 1（→`bean`） | 同上 |
| 6 | `update` | 12 | 795 | 1（→`utils`） | 同上 |
| 7 | `gitcloud` | 29 | 1,646 | 1（→`web`） | 同上 |
| 8 | `theme` | 29 | 5,571 | 1（→`setting`） | 同上 |

这 5 个包**各自只有 1 条出边**，是 SCC 里的叶子。但它们都在 SCC 内，
意味着对方也有边指回来——所以不能直接抽，必须先**打断那条回边**：
把「我调用它」改成「它注册到我」或「经接口调用」。

### 4.3 第三梯队：不宜在本轮动

`bean`（93 文件 16,471 行）、`utils`（84 / 15,647）、`setting`（52 / 12,387）、
`player`（320 / 92,937）、`ui`（447 / 161,660）——这 5 个包合计 996 文件、
299,102 行，是全仓的绝对主体，也是 23 对双向依赖里 18 对的参与方。
**它们的抽取必须以「先去环、再去重、最后搬」三步走，不是一批能完成的。**

---

## 5. 与 ADR-0021 回收目标的对齐（关键：抽模块本身达不到这些数字）

阶段 5 结束时 ADR-0021 要求：

| 指标 | 当前 | 阶段 5 目标 | 差距 | 抽模块能贡献多少 |
|---|---:|---:|---:|---|
| `setting_static_callsites` | 1,061 | **≤50** | −1,011 | **0** |
| `bean_history_files` | 57 | **≤10** | −47 | **0** |
| `ui_to_player_files` | 49 | **0** | −49 | **部分**（去环后可归零） |
| `bidirectional_pairs` | 23 | **0** | −23 | **部分**（去环后可归零） |
| `source_text_locks` | 218 | **0** | −218 | **0** |
| `java_lines` | 579,202 | **≤450,000** | **−129,202** | **0** |
| `java_files` | 2,699 | ≈2,500 | −199 | **0** |

### 5.1 必须明确的结论

> **抽模块是「搬家」，不是「删除」。** `mv` 一个文件不改变它的行数，
> 也不减少任何一个 import 的调用点数量。上表里 5 项中的 4 项（`setting_static_callsites`、
> `bean_history_files`、`source_text_locks`、`java_lines`/`java_files`）
> **靠抽模块一条都降不下来**。

如果阶段 5 只做抽取，结束时 `guard.sh` 会**依然是红的**（或者说，只是从
「当前值压线」变成「同样的值压线」）。ADR-0021 的回收承诺无法仅靠模块化兑现。

### 5.2 因此必须配套三个清理批次（规模估算）

| 配套批次 | 目标指标 | 手段 | 粗估规模 |
|---|---|---|---|
| **C-1 死代码清理** | `java_lines` −129,202、`java_files` −199 | 删无调用者的类/方法/字段；已确认可删但被 `@SuppressWarnings("unused")` 掩盖的；被 c6 弃用的转发壳（`HomeActivity`/`LiveActivity`/`VideoActivity`）在模块抽完之后消失 | **最大的一项**。−129k 行相当于全仓 22%，不是「顺手清理」量级 |
| **C-2 Setting 静态调用点收敛** | `setting_static_callsites` 1,061 → ≤50 | 引入 `SettingSource` 构造注入，逐模块替换 `Setting.xxx()` 静态调用 | 1,011 个调用点 / 138 个文件 |
| **C-3 Bean 历史与源码文本断言** | `bean_history_files` 57 → ≤10、`source_text_locks` 218 → 0 | `HistoryView` 收窄接口继续推进（ADR-0015 记录 42 是旧布局下的终点，c6 后需重算）；218 个源码文本断言随被测类搬迁/删除而消失 | 47 个文件 + 218 条断言 |

### 5.3 与 §4 的关系

C-1 应该**跟着抽取走**而不是等抽完再做：

> 每抽一个模块，必须同时删除该模块内已无可达调用者的代码。

这与 ADR-0021「二次上调」里写下的回收路径是同一句话：
> 「阶段 5 每抽出一个模块必须删除等量死代码，阶段 6 前 java_lines 回落到 577,365 以下」

按 §4.1 的第一刀（`core` + `device`，289 行）计算，若同期能删掉 289 行死代码，
`java_lines` 就回到起点而不会增长。**这是「抽取 + 清理」配对的最小样例。**

### 5.4 一个必须先回答的问题（本轮不回答）

`source_text_locks = 218` 的 218 条断言是**按源码路径读取**的。
模块抽取会让路径从 `app/src/main/java/com/fongmi/android/tv/X.java` 变成
`core/src/main/java/.../X.java`，**218 条断言会全部失效**（与 c6 时 546 条失败的
NoSuchFile 是同一类问题）。

因此阶段 5 第一刀落地时，必须同步决定：
- 要么这些断言随被测类一起迁移并改路径（工作量大但保覆盖）；
- 要么按主方案 §7「阶段 5 结束时 `source_text_locks = 0`」直接删除它们
  （更符合目标，但需要确认覆盖不靠它们兜底）。

**建议**：第一刀只抽 `core`/`device`，先实测「有多少条 `source_text_locks` 指向这 5 个文件」，
用真实数字决定，而不是现在拍脑袋。

---

## 6. 结论与建议顺序

1. **删三个脚手架**（ADR-0024），`settings.gradle` 回到只有 5 个真实模块；
2. **第一刀 `:core` + `:device`**（5 文件 289 行，零 R / 零 databinding）；
3. 每批同步删死代码，保证 `java_lines` 不因抽取而增长；
4. `player ↔ ui`（168 条）与 `player ↔ setting`（103 条）是 `bidirectional_pairs = 0`
   的唯一实质障碍，必须在抽 `:player` 之前单独做去环批次；
5. `java_lines ≤450,000` 是**独立的清理工程**（−129k 行），不能挂在模块抽取的账上。

---

## 7. 待落 ADR

- **ADR-0024：按设备拆分的模块脚手架作废（`:feature-api` / `:feature-tv` / `:feature-phone`）**
  —— 本文 §3 的判定。

（`core`/`device` 第一刀本身不需要新 ADR：它是 §4 已论证的顺序，属于执行。）

---

# 8. 实施记录（2026-11-30 / 12-01）

## 8.1 已完成的四个批次

| 批次 | 提交 | 内容 | 恢复标签 |
|---|---|---|---|
| 0 | `20192b8` | 账面对齐：drift +2,400/stage 6、`known_failures` 27→24、单变体基线落定 | `recovery/T6-c6-batch0-account-align/...` |
| 1 | (ff) | `c6-single-package` 90 提交 fast-forward 进 `master` | — |
| 2 | `fc9feae` | 本文 + ADR-0024 | `recovery/T7-0-stage5-assessment/...` |
| 3 | `fd4f0a9` | 删除 `:feature-api` / `:feature-tv` / `:feature-phone` | `recovery/T7-0-retire-feature-scaffolds/...` |
| 4 | `1bb2bb6` | 抽出 `:core`（`AppContext`、`AppHooks`，2 文件 117 行） | `recovery/T7-1-core-module/...` |
| 5 | `758b8ad` | 抽出 `:exception`（`ExtractException`，1 文件 12 行） | `recovery/T7-2-exception-module/...` |

`settings.gradle` 从 8 项 → 5 项（删脚手架）→ 7 项（加 `:core`、`:exception`）：

```
include ':app' ':catvod' ':chaquo' ':core' ':exception' ':nodejs' ':quickjs'
```

## 8.2 每一项的验收证据（用户给定判据）

| 项 | `:core` | `:exception` |
|---|---|---|
| 模块对 `com.fongmi.android.tv.*` 的 import 数 | **0** | **0** |
| 实际 import 全集 | `android.content.Context`、`com.fongmi.hook.Hook` | `androidx.annotation.Nullable`、`java.util.concurrent.ExecutionException` |
| `R` / databinding 引用 | 0 / 0 | 0 / 0 |
| `bidirectional_pairs` | 23 → 23（未增） | 23 → 23（未增） |
| `ui_to_player_files` | 49 → 49（未增） | 49 → 49（未增） |
| `totals.java_files` / `java_lines` | 2,699 / 579,202 前后一致 | 2,699 / 579,202 前后一致 |
| 双 ABI `assemble*Debug` | ✅ 4m18s | ✅ 2m42s |
| `guard.sh` | ✅ 绿 | ✅ 绿 |
| `badging-gate.sh` 双 ABI | ✅ 绿 | ✅ 绿 |

**「指标前后一致」是预期结果，不是缺陷**：抽模块是搬家，行数与文件数不变
（见 §5.1）。它同时也是**正确性证据**——如果这两个数字变了，说明多搬或漏搬了东西。

## 8.3 为什么第二刀是 `:exception` 而不是评估里排第 1 的 `:device`

`§4.1` 的排序按「出边最少」把 `device` 排在第一位，但**实施时发现了一个评估阶段
没有查到的前置条件**：

`RuntimeDeviceModePolicy` 有两个**包级私有**的 `resolve(...)` 重载（`resolve(Context)`、
`resolve(boolean,boolean,int)`），它们是 ADR-0003 三维谓词的纯函数本体。
`RuntimeDeviceModePolicyTest` 直接调用它们 **14 处**（`RuntimeDeviceModePolicy.resolve(...)`）。

Java 的包级私有可见性**跨 Gradle 模块不生效**（模块 = 独立的编译单元 + 独立的
classpath）。所以 `:device` 抽出后，要么：

- **改可见性**为 `public` → 扩大公开 API，违反「不改公开行为/API」的红线精神；
- **搬测试**进 `:device/src/test` → `test-gate.sh` 只统计 `app/src/test`，
  6,618 的用例基数会掉到 6,618 − device 的用例数，而 `passed_floor` 6,591 是刚在
  批次 0 落定的实测值，会立刻变红。

这两条都不是「零行为变化」，所以本批**跳过了 `device`**，按同一判据选了
`exception`（1 文件 12 行、零测试、零内部依赖），并把 `device` 的前置条件记在这里。

## 8.4 下一个动作的确切内容

`:device` 抽取之前必须二选一：

| 选项 | 内容 | 代价 |
|---|---|---|
| **A（推荐）** | 给 `RuntimeDeviceModePolicy` 加两个 `public static` 的委托方法（或把现有两个改成 public 并加 `@VisibleForTesting`），测试改调公开方法 | 扩大 2 个方法的可见性；行为不变 |
| **B** | 把两个 device 测试类一起搬进 `device/src/test/...`，并给 `test-gate.sh` 加多目录扫描 + 重算 `passed_floor` | 改门禁口径，需要新 ADR |

**建议 A**：`resolve` 的两个重载本来就是纯函数、ADR-0003 的判定本体，
公开它是合理的——它们不是「内部实现细节」，而是契约本身。
`@VisibleForTesting` 只是注释，不改变可见性，所以必须真的 `public`。

## 8.5 与 `source_text_locks` 的关系（§5.4 那个待决问题的实测答案）

§5.4 提出「218 条源码文本断言里有多少指向 `core` / `device`」需要在第一刀时实测。
答案是：**指向 `core` 的为 0 条**（`grep "core/AppContext.java\|core/AppHooks.java" app/src/test` 无输出，
`app/src/test/.../core/` 目录也不存在）。所以 `:core` 抽取对 `source_text_locks` 零影响。

`:exception` 同样零测试。这也是它们适合做前两刀的原因之一：**零测试耦合**。
`:device` 则有两个测试类，是第一个会碰到「测试跟不跟着搬」这个问题的候选——
这也是为什么 §8.4 必须先决策。
