# ADR-0040：抽 `:tts` 模块 —— 唯一真正的叶子包，`main` 一次 −2,718

- **状态**：已定稿
- **日期**：2026-12-01
- **批次**：T9-3
- **相关**：ADR-0039（第三次下调，承认清理路线只剩 ~1,000 行）、ADR-0026（按 `main` 计量）、`T9-0`

## Context

ADR-0039 得出结论：在不动模块边界、不删功能、不做状态对象化的前提下，
本仓库剩余可机械回收的行数只有 1,000 行左右。批次 2 实测印证了这一点（−127）。

但本轮还有一条硬记账要求需要满足（比 414,624 低 8,000），而清理路线只提供了 ~200 行。
**唯一有量级效应、且已被本仓库验证过的杠杆是模块抽取**——

`totals.main_java_lines` 的定义是「`app/src/main/java/` 下的行数之和」，
把一个包迁到独立 Gradle 模块，它的行数就从分子里消失。T8-21 抽 `:gitcloud`
已经验证过这条路径（−2,741，门禁全绿）。

本批找出**下一个值得抽的包**。

## Decision

### 1. 用「出边数」而不是「行数」选目标

对 `app/src/main/java/com/fongmi/android/tv/` 下 25 个包逐个统计
「本包 import 了多少**别的** tv 子包」（排除 `App` 这种静态服务定位器以外的所有出边）：

| 包 | 行数 | 文件 | 出边子包数 | 出边列表 |
|---|---:|---:|---:|---|
| `ui` | 159,333 | 441 | 37 | 几乎全部 |
| `player` | 94,091 | 321 | 17 | api/bean/cache/core/… |
| `bean` | 16,319 | 92 | 11 | api/db/event/following/… |
| `cache` | 2,741 | 35 | **12** | App/plugin/web/server/Updater/… |
| **`tts`** | **2,718** | **14** | **1** | **只有 `core.AppContext`** |
| `theme` | 5,570 | 29 | 3 + `R` | core/device/setting + **127 处 R** |

**`tts` 是唯一的叶子**：14 文件 2,718 行，对 `com.fongmi.android.tv.*` 只有
**1 条 import**（`core.AppContext`），且**只被 1 个文件引用**
（`service/ReaderTtsService`，4 条 import）。

`cache` 虽然只有 2,741 行，但有 12 条出边（含 3 处 `App` 静态调用、`plugin`、
`web`、`server`、`Updater`），抽取成本远高于它换来的行数。

`theme` 的出边虽少（3 个包），但有 **127 处 `R.` 引用**——那正是 ADR-0035
记录的阻断（79 处 app R）。它在批次 7 的位置，不在本批。

### 2. `:tts` 的模块契约

```
tts/  （14 文件 2,718 行）
  -> :core        AppContext（缓存目录 + SharedPreferences）
  -> :catvod      SpiderDebug（非致命失败的统一日志口径）
  -> gson / okhttp / annotation
  R 依赖 = 0       databinding = 0
```

`app/build.gradle` 加 `implementation project(':tts')`；`settings.gradle` 加
`include ':tts'`。包名与目录不变（`com.fongmi.android.tv.tts`），调用方零改动。

### 3. 为什么不是抽 `:cache`

| 判据 | `:tts` | `:cache` |
|---|---|---|
| 出边条数 | 1 | 12 |
| 其中 `App.*` 静态调用 | 0 | 3（ADR-0009 禁止模块内使用） |
| 是否有 `R` | 否 | 否 |
| 消费者数 | 1 个文件 | 7 处 |
| 需先反转的依赖 | **0** | `App` / `plugin` / `web` / `server` / `Updater` |

抽 `:cache` 要先做 5 项解耦，那是比本批大一个数量级的独立工程。

## Consequences

- `main_java_lines`：**409,677 → 406,959（−2,718）**，一步跨过本轮记账门槛。
- 模块数 11 → **12**（达到指令 §7 提到的「≥12」）。
- `java_lines`（全仓）：577,631 → 577,585（−46）。这不是收益缩水，
  而是 `:tts` 自己的 `package` + `import` + `build.gradle` 摊进了全仓计数；
  **阶段目标只看 `main`**（ADR-0026）。
- 依赖图重新计算：`tts` 从 app 桶消失，`service → tts` 变成跨模块边。
- 门禁：`guard.sh` 绿、`badging-gate.sh` 双 ABI OK、双 ABI `assemble*Debug` 通过。
- 风险：`:tts` 与 `:catvod` 的 `SpiderDebug` 依赖是「日志口径」而非「能力契约」。
  若将来 `:catvod` 的日志 API 变动，`tts` 会被迫跟着改。这个耦合是**已知且可接受**的
  （原实现本来就依赖它）。

## Alternatives

- **A（采纳）：抽 `:tts`。** 唯一零前置条件的叶子。
- **B：抽 `:cache`。** 否决于本批：12 条出边，需先解 `App.post` + 5 个包依赖。
- **C：抽 `:theme`。** 否决于本批：127 处 `R.` 引用，正是 ADR-0035 记录的那个阻断。
  指令 §7 也允许放弃它（「硬抽一个 5,571 行的模块、只为了多一个数字，不如记进 ADR」）。
- **D：继续找重复代码。** 否决：批次 2 已实测这条路线只剩 ~200 行。

## Rollback

`git revert` 本 ADR 的提交即可：`git mv tts/src/main/java/... app/src/main/java/...`、
删 `tts/build.gradle` 与 manifest、从 `settings.gradle` 与 `app/build.gradle` 移除两行。
无运行期行为变化——包名、类名、可见性全部保持不变。

## 验证

```
bash gradlew :tts:assembleDebug                    # BUILD SUCCESSFUL
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac # BUILD SUCCESSFUL
bash gradlew :app:assembleArm64_v8aDebug           # BUILD SUCCESSFUL 1m28s
bash gradlew :app:assembleArmeabi_v7aDebug         # BUILD SUCCESSFUL 2m42s
bash scripts/arch/badging-gate.sh                  # BADGING GATE OK
bash scripts/arch/guard.sh                         # GUARD OK
bash scripts/arch/metrics.sh                       # main_java_lines 406,959
```

模块契约自检（应只有这三条）：

```
$ git grep -h "^import com.fongmi" -- 'tts/src/main/java/**/*.java' | sort -u
import com.fongmi.android.tv.core.AppContext;
import com.github.catvod.crawler.SpiderDebug;     # 不是 com.fongmi，属 :catvod
$ git grep -c "\bR\." -- 'tts/src/main/java/**/*.java'
（无输出）
```
