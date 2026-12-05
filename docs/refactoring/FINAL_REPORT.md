# WebHTV 架构治理 · 最终报告（FINAL REPORT）

| 项 | 内容 |
|---|---|
| 报告日期 | 2026-12-04 |
| 治理区间 | HEAD `91cdb8c`（基线采样）→ `f3af08f` + 本轮封版提交 |
| 总提交数 | 486 |
| 本报告原则 | **所有数字来自脚本实测，不接受估算**。复现命令见 §6 |
| 结论 | 阶段 0–5 已完成；7 项指标有具名下限 ADR；剩余工作由产品需求驱动 |

---

## 1. 起点 / 终点对照

下表左列是治理开始时（`91cdb8c`）的实测值，右列是封版时的 `metrics.sh` / `dep-graph.sh` 输出。
**中间标注「起点值来源」的，取自主方案 §2 的原始实测或 `debt-baseline.pinned.json` 的冻结记录**——
因为仓库历史已被首提交压平，无法重跑当时的脚本。

| 指标 | 起点 | 终点 | 变化 | 数据来源 |
|---|---:|---:|---|---|
| Java 行数（旧口径：全树） | 577,187 | **578,548** | +1,361 | `metrics.sh`（起点取自主方案 §7）。**口径已于 ADR-0080 变更**，见下行 |
| Java 行数（新口径：各模块 `src/main`） | — | **420,105** | 不可与上一行对比 | `metrics.sh`（ADR-0080；另含测试/变体 158,443 行不计入） |
| `main` 侧 Java 行数 | 414,624 | **402,716** | **−11,908** | `metrics.sh`（起点取自 ADR-0026 记录） |
| Java 文件数（旧口径：全树） | 2,697 | **2,707** | +10 | `metrics.sh`（起点取自 ADR-0046 记录）。**口径已于 ADR-0080 变更** |
| Java 文件数（新口径：各模块 `src/main`） | — | **1,693** | 不可与上一行对比 | `metrics.sh`（ADR-0080；另含测试/变体 1,014 文件不计入） |
| 顶层包双向依赖对 | **49** | **13** | **−36（−73%）** | `dep-graph.sh`（起点取自 `pinned.deps.bidirectional_pairs` 列表长度） |
| `ui → player` 直接 import 文件数 | **36** | **17** | **−19（−53%）** | `dep-graph.sh` |
| flavor 双份文件数 | **80** | **0** | **归零** | `dup-scan.sh` |
| flavor 双份行数 | **58,466** | **0** | **归零** | `dup-scan.sh` |
| `Util.isLeanback()` 调用点 | **232** | **0** | **归零** | `metrics.sh`（`isLeanback_callsites`） |
| `Setting.*` 静态成员引用 | **1,055** | **801** | **−254（−24%）** | `metrics.sh`（起点修正说明见 ADR-0025） |
| `App.get()` 引用文件数 | **93** | **5** | **−88（−95%）** | `metrics.sh` |
| `bean.History` 引用文件数 | **56** | **46** | **−10** | `metrics.sh`（口径见 ADR-0072） |
| `source_text_locks` | **267** | **245** | **−22** | `metrics.sh`（构成见 §4.2） |
| `androidx.*` 应用代码文件 | **48 / 14,962 行** | **48 / 14,962 行** | 未动（已论证下限） | `metrics.sh` |
| Gradle 模块数 | **5** | **13** | **+8** | `settings.gradle` |
| 单测通过数 | 6,202 | **6,605** | **+403** | `test-gate.sh`（新增 3 个转发壳冒烟用例） |
| 架构类 CI 门禁数 | **0** | **6** | **+6** | 见 §5 |
| `approved-drift` 条目 | **0** | **0** | 归零（见 §1.2） | `approved-drift.json` |

### 1.1 两条必须一起看的行

**旧口径全仓行数 +1,361，但 `main` 侧 −11,908。**

旧的全仓计数把 `test`、`androidTest`、变体源集、以及各 library 模块的
`package`/`import`/`build.gradle` 全部算进去。抽模块（`:core`/`:device`/`:update`/
`:tts`/`:cache`/`:gitcloud`）时，每搬一个类都要在目标模块补一份包声明与 import，
这部分开销全落在旧口径里。所以**旧口径上涨不等于代码变多**——`main` 侧减了
11,908 行才是真实收益。

**ADR-0080 已把总量指标口径改为「各模块 `src/main/java`」**，正是为了消掉这个歧义：
新口径下 1,693 文件 / 420,105 行，全部是生产代码，测试（158,443 行 / 1,014 文件）
不再参与债务门禁。旧口径的 578,548 / 2,707 保留在上表中仅作历史记录，
**跨口径不可比**。

这也是主方案 §7 「全仓 ≤450,000」被证伪的直接原因：那个数字是按比例推算的，
没有计入模块化与门禁建设的行数开销（ADR-0040 / ADR-0043 有完整记账）。

### 1.2 `approved-drift` 归零 —— 用改口径代替开豁免

封版轮曾经新增过两条具名豁免（`T12-31` 的 `PlaybackStateView`、`T12-34` 的
`ForwardingShellManifestSmokeTest`，各 +1 文件，行数 +30 / +140），
后来又在同一模式上累积到 4 条，失效期都推到 2027-03/2027-06。
**ADR-0080 把这 4 条全部删除了**，现在 `approved-drift` 条目数 = **0**。

**为什么不用豁免而改口径：**

1. **4 条里有 2 条纯粹是「加了测试」。** 测试代码增长不是债务，把它算进
   `totals.java_files`/`java_lines` 等于要求「删测试换数字」，与 `test-gate.sh`
   的 6,605 用例下限直接冲突。
2. **同一模式已经失败过两次**（70 条无上限豁免 → ADR-0021 收成 1 条；
   `stage=2` 永不过期 → ADR-0045 加日期制）。共同形态都是「指标口径包含了
   它不该保护的东西」，所以这一轮改的是口径而不是再加期限。
3. **实证**：ADR-0080 落地后，临时新增一个空测试类，`guard.sh` 仍绿；
   删除后仍绿。新增**生产**文件仍然会撞红——那是对的。

原豁免要保护的交付物一个都没丢：`PlaybackStateView`（5 个真实接入方）与
`ForwardingShellManifestSmokeTest`（3 个转发壳冒烟用例，删清单条目即变红）
现在都是**正常计入生产/测试统计**的代码，不再需要任何豁免。

### 1.3 `source_text_locks` 有两个并存的口径数字

同一个指标在仓库里有两个数字，**两个都是对的，只是口径不同**。读表时不要把它们当成矛盾：

| 脚本 | 值（2026-12-04 封版） | 口径 |
|---|---:|---|
| `scripts/arch/metrics.sh`（`source_text_locks`） | **245** | **guard 门禁用的严格口径**：「只是读了个文件」`AND`「读的目标确实是 Java 源码」的合取判定（ADR-0038 / ADR-0075），按**类**计数。`guard.sh` 只消费这个值 |
| `scripts/arch/source-text-tests.sh`（`classes`） | **275 类 / 2,013 用例** | **更宽的迁移面口径**：只要类里出现读源码文本的信号就纳入，并按 A/B/C 三档分类（A 可迁行为 / B 应变契约 / C 无法迁移），用于规划「哪些锁该先迁」 |

差异来源有两处，都是刻意的：

1. **判定式不同**。`metrics.sh` 用的是合取判定「**有读文件调用 ∧ 读的目标是 Java 源码**」
   （ADR-0038 引入、ADR-0075 收紧），两个条件同时成立才算一个锁类；`source-text-tests.sh`
   只看第一个条件——**类里只要出现一次读文件内容的调用就纳入**（`SOURCE_TEXT_RX` 在
   `_archlib.py` 里就是 `SOURCE_TEXT_READ_CALL_RX` 的别名）。后者宽了 `275 − 245 = 30` 个类，
   这 30 个多数读的是 res/Markdown/输出文件，不是 Java 源码。
2. **计数单位不同**。`metrics.sh` 只报**类**数（`245`）；`source-text-tests.sh` 报的是
   **类 + 用例 + 行**三元组（`275 / 2,013 / 57,352`），且每条带 A/B/C 分级。

**各自适用场景**：门禁判红/判绿、债务上限、ADR 里的「下限」一律只认 `metrics.sh` 的 `245`
（`debt-baseline.json` 的 `source_text_locks_max` 就是这个值）；讨论「下一批先迁哪些类」
时才用 `source-text-tests.sh` 的 `275` 与 A/B/C 分级。两个脚本都读 `scripts/arch/_archlib.py`
的正则，但**不要**用 `source-text-tests.sh` 的 `classes` 去对比 `metrics.sh` 的历史值——
那是跨口径比较。

> 记录背景：`FINAL_REPORT.md:34` 与「指标下限表」（`docs/adr/README.md`）引用的 `245`
> 是 `metrics.sh` 口径，正确。此前两份脚本的差异没有任何文档说明，容易被误读成
> 「指标不一致」或「其中一个脚本坏了」。

---

## 2. 被证伪的假设清单

治理过程中有 6 个曾经被当作目标或前提的假设，被实测推翻。
**记录它们的价值高于记录成功项**——因为下一个接手的人很容易重新相信它们。

### 2.1 `≤800 行 / 单文件` —— 证伪

假设：`VideoActivityTv` 这类上帝类可以按 feature 切成若干 ≤800 行的文件。

实测：该文件是**单一状态机**。方法之间通过 278 个字段互相读写，按 feature 切开后
每个碎片仍要访问大部分字段，于是要么把字段全提成共享状态对象（等于把上帝类改名），
要么造出大量双向引用。ADR-0011 实测证明「按 feature 切」在该文件上不可行，
ADR-0013 把它登记为下限：**13,260 行 / 1,096 方法**。

### 2.2 `全仓 ≤450,000 行` —— 证伪

见 §1.1。推算时假设「删除冗余 = 行数线性下降」，未计入模块化开销。
实际 `main` 侧 −11,908 行，全仓 +1,361 行。

### 2.3 `dup 归零` —— **达成，但不是靠删文件**

假设：`leanback`/`mobile` 两个源集有 80 个双份文件，需要逐个合并去重。

实际路径不同：4.6-c6 直接**删除 `mode` flavor 维度**，两个源集从构建配置里消失，
80 个双份文件随之归零（`dup_files=0`、`dup_lines=0`、`avg_jaccard=0`）。
这条是「换个做法比原计划更彻底」的例子——原计划的「逐对合并」会留下 8 个中间态文件。

### 2.4 「29 个零依赖类可以批量搬进 player 包」 —— 证伪

假设：有些 `player` 子类没有 `com.fongmi` import，可以整包搬走。

实测：**同包耦合被脚本漏看**。例：`PanEndpoint` 不 import 任何 `com.fongmi` 类型，
但它与 `PanProvider` 在同一个包内互相引用，搬走 `PanEndpoint` 会在原包留下断链。
脚本只看 import 行，看不见同包符号。该批改动已整体回退。

### 2.5 「聚合不丢覆盖」—— 证伪（`source_text_locks` 口径缺陷）

假设：`source_text_locks` 数的是「读 Java 源码的测试类」，可以直接当回收目标。

实测两个口径缺陷：
1. **按类计数、不按用例**：一个类里只要还有一条用例读 `.java`，整类仍计入。
   所以「把一个类的 4 个用例改成行为断言、留 1 个」= 指标不变（ADR-0074）。
2. **`src/main` 匹配过宽**：正则 `src[/\\]+main\b` 没检查后面跟的是 `java/` 还是
   `res/`/`assets/`，把 17 个读资源/脚本的测试也计成了源码锁（ADR-0075）。

修正口径后 `267 → 245`。**其中只有 2 个类是真迁移，15 个是口径误计的消除**——
这个区别必须如实记录，否则会高估工程成果。

### 2.6 「instrumented 路径可用」—— 证伪（腐坏数月无人发现）

假设：`app/src/androidTest` 是可运行的第二道测试防线。

实测：三个文件引用已不存在的 API，源集**无法编译**。而当时：
- `test-gate.sh` 只跑 JVM 单测 → 绿
- `badging-gate.sh` 只看主 APK → 绿
- `assemble<Abi>Debug` 完全不碰 androidTest → 绿
- `guard.sh` 只查指标 → 绿

**没有任何门禁编译这个源集**，所以它烂了几个月没人知道。
本轮已修好并加 `androidtest-compile-gate.sh`（见 §5）。

---

## 3. 走过的弯路

### 3.1 `InlineHost` 抽象 —— 已删除

为解决「TV/手机两套 UI 共享逻辑」，曾引入 `InlineHost` 接口把宿主能力抽象出来。
实测：调用方只有 2 个，而接口有 11 个方法，等于为 2 个使用者造了 11 个契约点。
按「接口价值取决于接入点数」，删掉。

### 3.2 `db ↔ playback` 拆环 —— 放弃

想让 `:db` 不依赖 `playback` 的记录模型。实测：`playback` 的实体是 `:db` 的
Room 实体类型的直接字段（`@Entity` 注解在 `playback` 侧的类上），拆环等于拆表结构，
会改变落盘格式（红线）。ADR-0052 记录为「不可拆」。

### 3.3 `PlayerHandle` 接口 —— 已删除

曾建一个 41 方法的 `PlayerHandle` 接口，打算让 `PlayerManager` 实现后逐步替换调用点。
实测：**零调用方**。它把 `PlayerManager` 的公开面又抄了一遍，没有任何一个文件改用
`PlayerHandle` 类型。ADR-0047 显式接受了它的行数成本，但三个月后仍然零接入，于是删除。

**教训**：先测量调用方，再写接口。这条直接催生了 `docs/tasks/T12-1-player-manager-clusters.md`
的工作方式——先出「每文件方法集」表，再决定接口边界。

### 3.4 批量搬「零 `com.fongmi` import」的 player 类 —— 已回退

见 §2.4。脚本判据（只看 import）与真实耦合（同包符号）不一致。

### 3.5 `MpvConfigStore` 只搬字符串 —— 不够

第一步只把 18 个 `R.string.mpv_config_*` 搬进 `:core`，以为 `ui` 的 import 会「自动消失」。
实测：**不会**。`ui` 依赖的是 `MpvConfigStore` 这个类本身，不是它引用的字符串。
真正要做的两件事是：
1. `:core` 加 `api project(':catvod')`（已核实不成环）；
2. 把 `MpvConfigStore`/`MpvConfigSync` **整体**搬进 `:core`（ADR-0077）。

搬完后 `ui` 下 10 个文件的 import 从 `tv.mpvconf.*` 变成 `tv.core.mpvconf.*`。
**如实说明：import 行数没有减少**，真正的收益是 `ui` 不再依赖 `:app` 内部的实现包。

### 3.6 手写清单门禁 —— 只修一次

P0 回归的根因不是「忘了加 6 个 `<activity>`」，而是 `badging-gate.sh` 的
`REQUIRED_ACTIVITIES` 是**手写数组**。修一次能过，下次新增壳/真身对时没人会记得同步。
本轮新增 `dispatch-manifest-gate.sh` 从源码派生（见 §5.1）。

---

## 4. 遗留债务清单

每条都写清**触发条件**——什么情况下必须处理它。没有触发条件的债务不列。

| # | 债务 | 现状 | 触发条件 | 相关 ADR |
|---|---|---|---|---|
| 1 | `VideoActivityTv` 13,260 行 / 1,096 方法 | 单一状态机，已论证下限 | 产品要改播放页生命周期时，必须先做 T5-B 状态对象化 | ADR-0011 / ADR-0013 |
| 2 | `ui_to_player` 17 个文件 | 已论证下限 | 若要降到 0，需拆 `PlayerManager` 本身（13,000 行 / 195 方法） | ADR-0064 / ADR-0078 |
| 3 | `bidir` 13 对 | 已论证下限 | `node ↔ playback` 需改进程隔离语义；其余 12 对需改事件载荷 | ADR-0076 |
| 4 | `source_text_locks` 245 类 | 口径已修正；单批可迁移面 2 类 | 引入自定义 lint 规则替代「读源码文本」模式 | ADR-0025 / 0065 / 0074 / 0075 |
| 5 | `androidx.*` 48 文件 / 14,962 行 | MPV fork 补丁，与上游交织 | 能独立重建 fork 时（`third_party/media-lock.json` 覆盖） | ADR-0007 |
| 6 | `Setting.*` 801 处 | `SettingSource` 化已完成可做的部分 | 全面构造注入（要改 119 个文件签名） | ADR-0025 / 0035 / 0041 |
| 7 | `App.get()` 5 个文件 | 在 `App` 自身与启动路径上 | 启动路径改显式参数传递 | ADR-0066 / 0009 |
| 8 | `bean.History` 46 个文件 | 口径已修正为「只数代码引用」 | 给 `HistoryView` 补 6 个成员并整链降窄 | ADR-0072 |
| 9 | **instrumented 用例从未在设备上跑过** | 仅验证「能编译」 | **有设备时必须补三条冒烟**：启动 / 详情页 / 播放页 | ADR-0079 |
| 10 | `OriginIsolationPlaybackTest` 6/6 失败 | 缺夹具（`runtime/origin-fixture.jar`、真实 AVC HLS、可下载配置源） | 补齐上述三样夹具 | ADR-0079 |
| 11 | `dispatch-manifest-gate` 的 `[unresolved]` 5 条 | 派发到源码里不存在的类型（`ControlDialog` 等已重命名的类） | 清理这些历史派发字符串时应顺手处理 | ADR-0079 |

---

## 5. 本轮封版新增的门禁

### 5.1 `dispatch-manifest-gate.sh` —— 派生式清单检查

**解决什么**：手写 `REQUIRED_ACTIVITIES` 漏了壳/真身对。

**做法**：扫源码里的字符串派发目标（`setClassName` / `Class.forName` /
`new ComponentName` / `setComponent`），包括「常量赋给局部变量再派发」这种形态
（正是 P0 的形态），判定目标是否为组件子类，再要求它出现在合并清单里。

**实测能力**：派生集 **14 个组件**，含全部 6 个壳真身
（`HomeActivityTv`/`HomeActivityPhone`/`LiveActivityTv`/`LiveActivityPhone`/
`VideoActivityTv`/`VideoActivityPhone`），来源标注为
`dispatch-var(impl <- TV_IMPL)`。

**三项自测**（`--self-test`）：
1. 基线绿 ✅
2. 删掉 `HomeActivityTv` → 红 ✅（**真实执行**：删源清单 → 重建合并清单 → 门禁报
   `FAIL ... HomeActivity.java:64 dispatch-var(impl <- TV_IMPL)`）
3. 不存在的探针 FQN → 被识别为 unresolved ✅

### 5.2 `androidtest-compile-gate.sh` —— 防再次腐坏

**解决什么**：androidTest 源集烂了几个月没人发现（§2.6）。

**做法**：跑 `assemble<Abi>DebugAndroidTest`，断言测试 APK 产出、体积正常、
且**比源码新**（防「编译被跳过但残留旧产物」）。

**实测能力**：故意删掉一个 import → 门禁红（exit 1）；恢复 → 绿。

### 5.3 门禁全景

| 门禁 | 查什么 | 本轮变化 |
|---|---|---|
| `guard.sh` | 全部指标 vs 基线（含 `--self-test` 注入回归） | 不变 |
| `test-gate.sh` | JVM 单测通过数 + 基线外失败 | 不变 |
| `badging-gate.sh` | APK 的 uses-feature + 手写组件清单 + **派生式清单** | **新增派生检查** |
| `dup-scan.sh` | flavor 双份文件/行 | 不变 |
| `source-text-tests.sh` | 源码锁清单 | 不变 |
| **`dispatch-manifest-gate.sh`** | 字符串派发目标是否都在清单里 | **本轮新增** |
| **`androidtest-compile-gate.sh`** | instrumented 源集能否编译 | **本轮新增** |
| **`resource-parity-gate.sh`** | 布局引用的 style/string/color/dimen 是否都有**无 qualifier 的 base 定义**（防「只在 values-television 定义」的运行期崩溃） | **发版后补（ADR-0083）** |

---

## 5.4 发版验证（2026-12-05，真机实测）

封版之后又跑了一轮完整发版验收：真实 R8 构建 + 两台真机安装启动 + 人工交互。
这一节只记结论与指针，全部原始输出在 `docs/release/RELEASE_CHECKLIST.md`。

**已验证（机器 + 真机，有截图/命令输出为证）**

| 项 | 结果 | 证据 |
|---|---|---|
| 完整 R8 构建 | `BUILD SUCCESSFUL`，**26 MB**（fastRelease 基线 36.5 MB，**−30.2%**） | checklist §1 |
| R8 keep 规则 | **0 条新增**（失败点是 `lintVitalRelease`，不是 R8 missing class） | checklist §1.5 |
| 产物静态门禁 | `applicationId` 正确、`leanback/touchscreen/microphone` 全 `not-required`、6 个转发壳真身在场、14 个派发组件在场 | checklist §2 |
| 安装 | 电视盒子与手机均：**升级安装 Success**（`firstInstallTime` 保留）+ **全新安装 Success**（`firstInstallTime` 重置） | checklist §3 / §4A.0 |
| 桌面入口 | **1 个**（块级解析；`HomeActivityHistory` 在 `disabledComponents`） | checklist §4.1 / §4A.1 |
| 冷启动 ×3 | 3/3 `Status: ok` / `LAUNCH_STATE: COLD`，零 `FATAL`、零 `ActivityNotFoundException` | checklist §4.2 / §4A.2 |
| 形态判定 | 电视落 `HomeActivityTv`、手机落 `HomeActivityPhone`（同一 APK） | checklist §4.2 / §4A.2 |
| 手机横竖屏 | 完整周期不崩，同一 `ActivityRecord` + 同一 pid | checklist §4A.4 |
| **手机起播** | 点卡片进 `VideoActivityPhone`，**视频实际播放**（字幕 + 进度条） | checklist §4B.5 |
| **音频输出** | 我们进程 `state:started` 的 `USAGE_MEDIA` AudioTrack，SPEAKER 路由、未静音、信号功率约 −48 dBFS | checklist §4C.2 |
| **定时器停播** | 设 5 分钟后同一条 AudioTrack 由 `started` → `paused`，画面停住，未崩溃 | checklist §4C.3 |

**未验证 —— 需人工（不要当成已覆盖）**

| 项 | 为什么没做 | 怎么验 |
|---|---|---|
| **TMDB 详情页**（`TmdbDetailActivity`，13k 行） | 「详情页模式」已切到「原生增强」并确认生效，但 **TMDB 数据配置 = 未配置**；`Setting.isTmdbDetailPage()` 要求 `TmdbConfig.isReady()`，故回落 `VideoActivityPhone`。**没有 TMDB API key 跑不起来**，adb 无法绕过 | 配好 TMDB key 后从 TMDB 入口点一部影片 |
| 声音**主观**可听 | 已用 `dumpsys audio` 证明我们进程有 `state:started` 的 `USAGE_MEDIA` AudioTrack、输出到 SPEAKER、未静音、信号功率约 −48 dBFS；但**内容是否正确/有无爆音**只有人耳能判 | 起播后听一段 |
| 历史记录持久化（Room） | 未做「退出再进」的对比 | 起播 → 杀进程 → 重进看进度 |
| 电视遥控器焦点 | 未用遥控器实测方向键/返回 | 电视上用遥控器走一遍 |

> 原本列在这里的「定时器到点停播」已补验通过：04:54:34 设 5 分钟，
> 05:00:26 同一条 `AudioTrack (piid:10935)` 由 `state:started` 变 `state:paused`，
> 画面停在 15:37，进程存活。详见 `docs/release/RELEASE_CHECKLIST.md` §4C.3。

**这一轮修掉的两个真机崩溃**（都是 c6 单包化的资源遗留，编译/单测/guard 全绿时不可见）：

| ADR | 症状 | 根因 |
|---|---|---|
| ADR-0081 | 完整 R8 构建从未通过（60 个 lint error） | 19 个 string 只在 `values-television`；`CastActivity` 重复注册；`layout-land/activity_live` 无 base |
| ADR-0082 | 手机进详情页 `InflateException: You must supply a layout_width attribute` | 5 个 style 只在 `values-television`（179 个节点受影响） |

**由此新增的门禁**：`resource-parity-gate.sh`（ADR-0083）。它把「只在 qualifier 目录
定义的资源」变成编译前就能红的机器检查 —— 上面两起事故都是这一类，此前只能靠
真机装上手机才发现。

---

## 6. 新人接手：先看这三份文档

按顺序读，不要跳：

### 1️⃣ `docs/refactoring/ARCHITECTURE_REFACTOR_MASTER_PLAN.md` §7.2

**只看 §7.2「实际终点」那一张表。** §1–§4 是治理开始时的快照，读它是为了理解
「当时为什么这么想」；**判断当前状态必须用 §7.2**。那张表每行都标了实测值和对应 ADR，
是唯一权威的终点记录。

### 2️⃣ `docs/adr/README.md` 的「指标下限表」

改任何指标之前先查这张表。在表里的指标**不要试图顺手优化**——先读对应 ADR 的
「突破它需要什么前提」。不在表里的可以正常动。

### 3️⃣ `docs/tasks/T12-1-player-manager-clusters.md`

这份是**方法论样本**，不是结论。它记录了一次「先测量、再定义接口、当场接入」的完整过程：
- §三 逐文件方法集怎么测（区分静态调用/实例调用/访问器链）
- §4.1 / §4.1b 为什么要按**变量**而不是按文件粒度判断可接入性
- §5.2 穷尽搜索怎么做的、为什么第一版 8 方法簇不能用
- §5.4 `PlaybackStateView` 的 8 个方法是怎么从 34 组候选里选出来的

**读它的理由**：本仓库历史上最贵的两次浪费（`PlayerHandle` 零接入、批量搬 player 类被回退）
都是「先写接口/先动手、再找用户」。这份文档是把那个教训变成可复用流程的记录。

---

## 7. 复现命令

```bash
# 指标（全部数字的来源）
bash scripts/arch/metrics.sh
bash scripts/arch/dep-graph.sh
bash scripts/arch/dup-scan.sh

# 门禁
bash scripts/arch/guard.sh
bash scripts/arch/guard.sh --self-test
bash scripts/arch/test-gate.sh
bash scripts/arch/badging-gate.sh
bash scripts/arch/dispatch-manifest-gate.sh
bash scripts/arch/dispatch-manifest-gate.sh --self-test
bash scripts/arch/androidtest-compile-gate.sh

# 主 APK / 测试 APK
bash gradlew :app:assembleArm64_v8aDebug
bash gradlew :app:assembleArm64_v8aDebugAndroidTest
```

**注意**：`dispatch-manifest-gate.sh` 读的是**合并清单产物**。直接跑之前如果没有
合并清单，先执行 `bash gradlew :app:processArm64_v8aDebugMainManifest`。
`badging-gate.sh` 已把这个前置包含在内（它从 APK 路径推变体名后自动调用）。
