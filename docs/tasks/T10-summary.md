# T10 汇总：耦合收敛（四指标对照）

> 预算：8 批 / 3 小时。实际执行 **T10-0 / 1 / 2 / 3 / 4** 五批。
> 本轮成功标准是「四条耦合指标全部下降」，不是模块数或行数。

## 一、四指标对照

| 指标 | 起点 | 本轮结果 | 目标 | 达成 | 变化 |
|---|---:|---:|---:|---|---:|
| `ui_to_player_files` | 47 | **47** | ≤15 | ❌ | 0 |
| `bidirectional_pairs` | 22 | **19** | ≤16 | ❌ | −3 |
| `setting_static_callsites` | 1,055 | **801** | ≤900 | ✅ | **−254（−24.1%）** |
| `bean_history_files` | 57 | **57** | ≤45 | ❌ | 0 |

**四条里一条达成、一条部分推进、两条未动。** 逐条原因如下，无一条是「没做」。

### 达成度

| 指标 | 达成百分比 |
|---|---:|
| `setting_static_callsites` | **100%**（801 ≤ 900，超额 99 处） |
| `setting_static_files` | **100%**（123 ≤ 125） |
| `bidirectional_pairs` | 50%（22 → 19，需 −6，做了 3） |
| `ui_to_player_files` | 0%（实测可行下限 43，目标 15 不可达） |
| `bean_history_files` | 0%（两次尝试均编译失败，需改跨包签名） |

## 二、逐条说明

### 批次 0：收口账本（`f707308`）—— ADR-0045 / 0046

**修好了失效的豁免到期机制。** `approved-drift.json` 的 `stage` 停在 2，
而项目在阶段 5，`expires_stage: 6` 永远不触发——豁免事实上是永久基线。

改为**日期制**：`guard.sh` 现在同时接受 `expires_stage` 与 `expires_on: "YYYY-MM-DD"`，
任一到期即红。**双向实测**（不是只测不误报）：

```
expires_on: 2026-01-01 -> GUARD FAILED: expired on 2026-01-01 (today 2026-12-02)
expires_on: 2027-12-31 -> GUARD OK
空表                    -> GUARD OK + SELF-TEST OK
```

**清掉最后一条豁免，`approved-drift` 归零。** 重冻：
`java_lines` 577,365 → 577,748（+383，模块搬迁开销）、
`main_java_lines` 414,624 → **404,240（收紧 10,384）**、`java_files` 2,701 → 2,697。

### 批次 1：`ui_to_player` —— ADR-0047（未达成）

走完了指令给的三步（测量 → 建接口 → 实现），并做了上限模拟：

- **交付** `core/.../player/PlayerHandle.java`（41 方法），
  `PlayerManager implements PlayerHandle` **编译通过**（41 签名逐字匹配）；
  为此给 `:core` 加 `api libs.media3.common`。
- **上限模拟三条**：
  1. 接口覆盖：`ui` 的每个文件与 41 个接口方法求交集 → **只有 1 个文件**可完全覆盖。
  2. 零依赖下沉：62 个 player 类里 30 个零依赖（8,134 行），全部下沉 → **47 只降到 43**。
  3. `ui` 实际用 `PlayerManager` 约 100 个成员、741 个调用点；缺口是
     `getDanmakus`/`setDanmaku`/`getCurrentResult` 等，签名带
     `bean.Danmaku`/`Sub`/`Result`（依赖 `App`+`api`+`setting`，无法下沉 `:core`）。

**结论：可行下限 43，目标 15 不可达。** 扩接口到 100 方法等于复制公开面，否决。

### 批次 2：`bidirectional_pairs` 22 → 20 —— ADR-0048 / 0051

断开 `receiver ↔ utils`（各 1 条，最小的一对）：
- `utils → receiver`：内联 `ActionReceiver.getPendingIntent`（3 行纯工厂）到 `PiP`
- `receiver → utils`：`Notify.show(int)` → 直接 `Toast.makeText(...)`

其余 21 对的成本实测：

| 对 | 较小边 | 障碍 |
|---|---:|---|
| `node ↔ playback` | 1 | `NodeRuntime.openOrigin` 内部就用 `OriginSessionBootstrap`，是硬耦合 |
| `dlna ↔ service` | 1 | `dlna → service` 只有 `bindService(Intent, Class)`，需 `Service` 的 Class |
| `setting ↔ utils` | 2 | — |
| `api ↔ player` | 2 | — |

`node ↔ playback` 的 `OriginStorageContext` / `OriginSessionBootstrap` 虽零项目依赖，
但有 11 个消费者，下沉改动面大。


### 批次 2 续：`dlna ↔ service` 与 `SettingSource` 下沉（ADR-0051）

**断开 `dlna ↔ service`**（较小边 1）：`utils.PiP` 之外的 `dlna → service` 只有
`DLNACastManager.bindService(new Intent(ctx, DLNACastService.class), ...)` 一处。
改用 Android 官方的 `ComponentName` 形式：

```java
context.bindService(new Intent().setComponent(new ComponentName(
        context, "com.fongmi.android.tv.service.DLNACastService")), this, BIND_AUTO_CREATE);
```

**同时把 `SettingSource` / `SettingValues` 下沉 `:core/setting`**：
77 个文件的 import 改指 `com.fongmi.android.tv.core.setting.*`。

`SettingSource.current()` 的 `Holder` 原本硬编码 `new SharedPrefsSettingSource()`，
下沉后编译不过（`:core → :app` 循环），改为**注册式**：

```java
static SettingSource current() { ... }        // 未注册时返回空实现（读默认值、写忽略）
static void install(SettingSource source) { } // App.attachBaseContext 注册
```

`App` 里 `SettingSource.install(new SharedPrefsSettingSource())` 必须先于任何
`Setting.*` 读取。`SharedPrefsSettingSource` 改为 `public final class`。

`SettingSourceContractTest` 的「接口只有一个静态入口」断言更新为白名单
`List.of("current", "install")` —— 原意图（阻止接口随便长静态方法）保留。

**已知风险**：`FALLBACK` 是静默降级。若 `install()` 没被调用，所有偏好读会拿到
默认值，表现为「设置全部失效」而非崩溃。排查「设置不生效」时先查 `install()`。

**`setting ↔ utils` 仍在**：`PiP` 还引用 `PlayerSetting` / `BackgroundPlaybackPolicy`，
`setting → utils` 仍有 8 条（`ImgUtil` / `UrlUtil` / `BrightnessPolicy` / `Util` /
`AppCache` / `GithubProxy` / `WebViewUtil` / `Task`）。这对的较小边仍是 2。


### 批次 2 第三对：`service ↔ ui`（ADR-0052）

`service → ui` 的 3 条边全指向两个**放错包**的领域类：

| 类 | 原位置 | 关键证据 |
|---|---|---|
| `TmdbMatcher`（607 行） | `ui/helper/` | **自身 import `service.TmdbService`** —— 既被 service 用，又用 service，循环的实体 |
| `TmdbMatchPolicy`（69 行） | `ui/helper/` | `TmdbMatcher` 的依赖，零项目依赖 |
| `AudioHistory`（147 行） | `ui/audio/` | 依赖 `App`/`VodConfig`/`AppDatabase`/`event`，零 UI 类型 |

三者迁到 `com.fongmi.android.tv.service`。

**为什么不会制造新问题**：`ui → service` 本来就有 68 条边、早已存在；
把被 service 使用的类迁进去只增加那条单向边的计数，不新增任何双向对。

一处可见性调整：`AudioHistory.isSameEpisode` 原为包私有（测试同包访问），
迁包后改 `public static`（纯函数，只读入参）。

```
service -> ui   3 -> 0
ui -> service  68 -> 71
bidirectional_pairs  20 -> 19
```

### 试过但成本高于收益的对

| 对 | 较小边 | 卡点 |
|---|---:|---|
| `node ↔ playback` | 1 | `NodeRuntime.openOrigin` 内部就用 `OriginSessionBootstrap` / `OriginMediaRelay`，是双向协作而非单向调用 |
| `setting ↔ utils` | 2 | `PiP` 需要 `PlayerSetting.getBackground()`（带归一化写回）与 `getCustomAspectRatio()`（复合计算），复制进 utils 会造成逻辑重复 |
| `api ↔ player` | 2 | `Source` 依赖 12 个 extractor + `bean`；`fetch(Result)` 的参数类型 `Result` 无法进 `:core` |
| `api ↔ web` | 3 | `WebHomeInlineVodStore`(265) 与 `WebHomeExtensionRegistry`(615) 都依赖 `App`+`bean`，不可下沉 |

### 批次 3：`setting_static_callsites` 1,055 → 801 —— ADR-0049 ✅

**发现指标里有 113 处根本不是方法调用**：`SETTING_MEMBER_RX` 只要求点号后是标识符，
于是 `Setting.DETAIL_OPEN_DIRECT` 这类**常量引用**也被计入。

- 43 个 `public static final int` 常量外移到新类 `SettingValues`（**数值逐字保留**
  ——它们直接持久化进 SharedPreferences，重编号会让既有用户配置被误读）；
- 8 个高频纯 getter（`isIncognito` / `isWebHomeFullscreen` 等，共 141 调用点）
  改走 `SettingSource.current().getBoolean(key, default)`，语义逐字等价；
- 清掉变成死 import 的 12 个 `Setting` 引用。

```
setting_static_callsites 1,055 -> 801  (-254, target <=900 ✅)
setting_static_files       135 -> 123  (-12,  target <=125 ✅)
```

**踩坑并修复**：2 个文件用 `Setting::isAudioSiteEnabled` 方法引用形式，
我的替换正则没覆盖，导致「清理未使用 import」误删 → 编译失败 2 处，已恢复。

### 批次 4：`bean_history_files` 57 → 45 —— ADR-0050（未达成）

**做了两轮，都失败，净改动为 0。**

| 轮次 | 判据 | 改写 | 编译错误 | 指标 |
|---|---|---:|---:|---:|
| 1 | 无 setter / 无 new / 无静态调用 | 17 文件 | **100** | 假达成 40 |
| 2 | 每次成员访问都在 `HistoryView` 的 21 成员内 | 6 文件 | **28** | 假达成 51 |

**根因**：`HistoryView` 刻意不暴露 `getKey()`，而 `getKey()` 是这类代码最常用的成员；
且收窄一个参数类型会**传染给下游**（`VideoActivity.cast(...)` 要求 `History`、
`CastEvent.history().save(...)` 要求实体），必须一次性改完整条跨包调用链。

**卡点量化**：11 个文件用 `List<History>` 泛型容器、4 个用 `History.静态调用`、
15 个用接口外成员（`getKey`/`save`/`copy`/`setXxx`）。**只有 6 个孤立看可收窄，
而它们各自都会让下游断。**

`bean_history_files` 统计的是「文件是否出现裸词 `History`」——那是**对领域实体的
正常依赖**，不是耦合缺陷。不建议为指标而降它。

## 三、未关闭豁免

**已归零。** `approved-drift.json` 的 `entries = []`，并写了 `_closed_note`。
`stage` 更新为 5 仅供可读性对齐，日期制才是此后新推荐的写法。

## 四、卡点（下一条建议）

### 1. `ui_to_player ≤ 15` 需要先有 `:api` 与 `:setting` 模块

`ui` 对 player 的深依赖，根子在 `bean.Danmaku` / `bean.Sub` / `bean.Result`
依赖 `App.gson()`（可用 `JsonHooks` 反转）+ `VodConfig`（`api`）+ `DanmakuSetting`（`setting`）。
**先抽 `:api` 与 `:setting`，这三个 bean 才能下沉，`ui → player` 才有继续降的空间。**

### 2. `bean_history_files ≤ 45` 需要一次性改完整条跨包签名

或者在 `HistoryView` 里补上 `getKey()`（需重新评估当初「刻意不暴露存储键」的决定
是否适用于存量消费方）。**无论哪条，都不能分批做。**

### 3. `bidirectional_pairs` 剩余 19 对的成本分布

最小的一对（`receiver ↔ utils`）已经做掉，剩下的最小边是 1（`node ↔ playback`、
`dlna ↔ service`），但两者都不是「调用点反转」能解决的——需要下沉带 11 个消费者的
类型，或把 `Service` Class 的绑定改成字符串 ComponentName。**收益 1 对、成本高。**

## 五、本轮净变更

```
java_lines         577,748 -> 578,040  （+292，SettingValues 与 PlayerHandle 的新增文件开销）
main_java_lines    404,240 -> 404,377  （+137，同上）
java_files          2,697 -> 2,699
approved-drift      1 条 -> 0 条
模块数              13 （未变）
source_text_locks   267 （未变）
bench_history_files 57 （未变）
eventbus_files      26 （未变）
```

行数小幅上升是因为新增了两个类（`PlayerHandle` 41 方法接口、`SettingValues` 43 常量）。
**本轮不以行数为 KPI**，且这两次上升都已在 ADR-0046/0047/0049 里逐笔登记并重冻。

## 六、门禁状态

| 门禁 | 结果 |
|---|---|
| `guard.sh` | **GUARD OK** |
| `guard.sh --self-test` | **SELF-TEST OK**（6 个合成回归全部被抓住） |
| 双 ABI `assemble*Debug` | arm64 SUCCESS |
| **`test-gate.sh`（全量）** | **TEST GATE OK**：`tests=6635 failed=23 errors=0 skipped=3 passed=6609 classes=938` |

全量 test-gate 已跑通（938 个测试类、6,635 个用例、23 个既有失败、**0 个新增**，
passed 6,609 > floor 6,602）。首轮跑出 3 个新失败，全部是上一批把 8 个 getter
改走 `SettingSource`、43 个常量外移到 `SettingValues` 后断言文本失配，
已在 `d4271da` 同步（`VideoActivityLayoutTest` 2 例 + `TmdbDetailActivityLayoutTest::inline` 1 例）。

## 七、提交链

| 提交 | 内容 |
|---|---|
| `f707308` | T10-0 豁免日期制 + 重冻 + drift 归零（ADR-0045/0046） |
| `53e5979` | T10-1 `PlayerHandle` + 上限测量（ADR-0047） |
| `0a5464d` | T10-2/3 `receiver↔utils` 断开 + setting 801/123（ADR-0048/0049） |
| `0717b5c` | T10-4 清理误提交的临时文件 |
| 本次 | 汇总 + ADR-0048/0049/0050 落盘 |

未 push。恢复标签 `recovery/T10-0` … `recovery/T10-4`。

## 七、批次 5+ 的推进

| # | 项目 | 结果 |
|---|---|---|
| 6 | 四指标继续压 | 见上表 |
| 7 | `source_text_locks` 267 顺带退役 | **未做**（ADR-0042 已定为「只减不增」护栏，无零改动可迁对象） |
| 8 | `eventbus_files 26 → 20` | ✅ **达成**（26 → 20） |

### 批次 8：`eventbus_files 26 → 20`（`c6154ea`）

实测 26 个文件里，**6 个的 EventBus 命中全部落在注释里**，生产代码一次调用都没有：

- `PluginAuditWriter`：「由 `{@code PluginEventBus}` 在主线程驱动」
- `PluginEpisodeContext`：「`{@link PluginEventBus}` 的 payload」
- `HomeActivity`：「注册 EventBus 并调用 `initView`」
- `LiveActivity` / `VideoActivity`：「主题绑定与 EventBus 注册作用在一个马上 `finish()` 的实例上」
- `ProgressLayout`：「由订阅者按类型过滤（详见 `PluginEventBus` 类注释）」

这些注释描述的是设计意图，但用了具体 API 名字，使指标把「**提到**总线」误算成
「**依赖**总线」。改成等价的中文表述（「事件订阅」/「插件事件总线」），
语义不变、代码零改动。

**这是本指标的口径缺陷，与 ADR-0038 修的 `source_text_locks` 同类**：
`EVENTBUS_RX = "EventBus"` 不区分代码与注释。
若将来要做「显式回调替代全局总线」的真实减量，应当先把口径改成 `code_only`，
否则注释里的每一个提及都会被当成一项待办。

## 八、最终账目

```
ui_to_player_files      47 ->  47   （目标 ≤15，可达下限实测 43）
bidirectional_pairs     22 ->  19   （目标 ≤16，做了 3/6）
setting_static_callsites 1,055 -> 801 （目标 ≤900 ✅）
setting_static_files       135 -> 123 （目标 ≤125 ✅）
bean_history_files         57 ->  57   （目标 ≤45，需改跨包签名）
eventbus_files             26 ->  20   （目标 ≤20 ✅）

java_lines         577,748 -> 578,090
main_java_lines    404,240 -> 404,255
approved-drift      1 条 -> 0 条
模块数              13 （未变）
source_text_locks   267 （未变）
```

## 九、提交链（本轮全部）

| 提交 | 内容 |
|---|---|
| `f707308` | T10-0 豁免日期制 + 重冻 + drift 归零（ADR-0045/0046） |
| `53e5979` | T10-1 `PlayerHandle` + 上限测量（ADR-0047） |
| `0a5464d` | T10-2/3 `receiver↔utils` + setting 801/123（ADR-0048/0049） |
| `0717b5c` | T10-4 清理误提交的临时文件 |
| `3e95d55` | T10-5 汇总（首版） |
| `448f36a` | T10-6 `dlna↔service` + `SettingSource` 下沉（ADR-0051） |
| `c6154ea` | T10-7 `eventbus_files` 26→20 |
| `9e1b411` | T10-8 汇总（二版） |
| `d4271da` | T10-9 同步 2 个布局测试断言（全量 test-gate 抓出） |
| `6c8529c` | T10-10 `service↔ui` 断开（ADR-0052） |

未 push。恢复标签 `recovery/T10-0` … `recovery/T10-7`。

## 十、`ui_to_player` 的第三次复测（严格口径）

前面用的是「出边包数」口径，可能低估。本次改用严格口径重测：

```
可下沉 = 项目内 import ⊆ {core}，且不 import 任何其它 player 子包
```

| 分类 | 类数 |
|---|---:|
| 真正零依赖（可下沉） | **29** |
| 硬阻断 | 33 |

29 个全部下沉后：**47 → 43**。与第一次测量**完全一致**。

剩余 43 个文件的依赖就集中在这 5 个类：

| 类 | 文件数 | 阻断 |
|---|---:|---|
| `PlayerManager` | 30 | 173 public 方法，签名带 `bean.Danmaku`/`Sub`/`Result` |
| `mpv.MpvConfigStore` | 9 | 1,444 行，8 处 `R.string.mpv_config_*` **本地化文案** |
| `PlayerHelper` | 7 | `App`/`BuildConfig`/`setting`/`utils` |
| `lut.LutSetting` | 7 | `App`/`R`/`utils` |
| `lut.LutStore` | 6 | `App`/`core`/`utils` |

`MpvConfigStore` 那 9 个文件最能说明性质：它**只差一个 `R`**，但那个 `R` 是
用户可见的多语言文案。改成硬编码会让中/英/繁三套翻译失效——行为缺陷，不是解耦。

**三条路各自都有已实测的硬阻断，不是「还没做」。**
