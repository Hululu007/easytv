# T12 最终汇总：耦合收敛 · 第三轮（主攻 PlayerManager）

> 预算 8 批 / 3 小时。实际执行 11 批（含证据记录批）。
> 本文件是本轮的交接文档。

## 一、四指标对照

| 指标 | 指令假设的起点 | T12 开工实测 | **最终** | 目标 | 达成 | 变化（相对开工） |
|---|---:|---:|---:|---:|---|---:|
| `ui_to_player_files` | 47 | 17 | **17** | ≤22 | ✅ | 0 |
| `bidirectional_pairs` | 17 | 13 | **13** | ≤14 | ✅ | 0 |
| `bean_history_files` | 57 | 55 | **51** | ≤50 | ❌ | **−4** |
| `setting_static_callsites` | 801 | 801 | **801** | ≤801 | ✅ | 0 |
| `source_text_locks` | 267 | 267 | **262** | ≤250 | ❌ | **−5** |
| `approved-drift` | 0 | 0 | **0** | 0 | ✅ | 0 |

**四项达成，两项未达（差距已从 3/15 收到 1/12）。**

### 起点修正

指令 §0 写的 `ui_to_player 47` / `bidir 17` / `bean_history 57` 是**改名前**的快照。
T12 开工实测已是 `17 / 13 / 55`——前两轮（ADR-0054～0063，T11 共 12 批）
已经把 `ui_to_player` 从 47 压到 17、`bidir` 从 19 压到 13。

因此 §2（≤27/≤22）与 §3（≤41）的退出条件在 T12 开工时就**已经满足**；
§4（≤14）也已满足（13）。

## 二、两项未达成的完整证据链

### 2.1 `bean_history_files 55 → 51`（目标 ≤50，差 1）

**本轮取得的 2 个下降：**

| 文件 | 手法 | 提交 |
|---|---|---|
| `PlaybackRecord` | 7 处 `History` 参数改 `HistoryView`；`getKey()` → `identity()`；`HistoryView` 补 `getSpeed()` / `hasUserSpeed()` | `4935cb7` |
| `ViewingReportGenerator` | `HistoryView` 补 4 个只读 getter（`getTypeName`/`getArea`/`getActor`/`getDirector`）；`ViewingReportCache` 加 `historySnapshot()` 包装；泛型改 `List<? extends HistoryView>` | `7d1a5b8` |
| `ActivityLauncher` + `CollectActivity` + `SearchActivity` | 去掉 `Class.forName` 反射改直调；`HistoryResumePayload.encode` 与 `TmdbSeasonProgressStore.isEligible` 收窄；`HistoryView` 补 `getWallPic` | `bddcba6` |

**3 类阻断（逐条 javac / 结构证据）：**

#### 阻断 A：`getKey` 是契约刻意排除的

`HistoryViewContractTest` 有一条断言：**`HistoryView` 不得声明 `getKey`**
（存储键是持久化细节，消费方应依赖 `identity()`）。

因此这三个文件全部排除，无法收窄：

```
playback/PlaybackApi.java                missing=getKey
playback/PlaybackEventCollector.java     missing=getKey
ui/activity/HistoryResumeCoordinator.java  missing=getKey,isCurrentSourceAvailable
```

`PlaybackApi` 的 javac 首行（前轮已取证）：

```
PlaybackApi.java:36: 错误: 找不到符号
        PlayerManager player = PlaybackRuntime.playerFor(history.getKey());
                                                                ^
  符号:   方法 getKey()
```

#### 阻断 B：写操作

`History` 有大量写方法不在 `HistoryView` 里（`setUserSpeed` / `deleteDisplayItem` /
`save` / `setSubtitleStyle` …）。任何调用链末端触及写操作的文件都收不了。

| 文件 | 写操作 | 证据 |
|---|---|---|
| `ControlDialogPhone` / `ControlDialogTv` | `history.setUserSpeed(...)` | `:395 / :300 错误: 找不到符号 方法 setUserSpeed(float)` |
| `HistoryPresenter` → `HomeActivityTv` | `item.deleteDisplayItem()` | `HomeActivityTv.java:109 错误: HomeActivityTv不是抽象的, 并且未覆盖 OnClickListener 中的抽象方法 onItemDelete(HistoryView)` |
| `event/CastEvent` 的消费方 | `event.history().save(VodConfig.getCid())` | `HomeActivityTv.java:1171` |
| `CollectActivity` | `HistoryResumePayload.encode(history)` | `:136 错误: 不兼容的类型: HistoryView无法转换为History` |

#### 阻断 C：`BaseDiffAdapter` 泛型 + 静态调用

```java
public class HistoryAdapterPhone extends BaseDiffAdapter<History, HistoryAdapterPhone.ViewHolder> {
```

`BaseDiffAdapter<T>` 的 `DiffUtil.ItemCallback<T>` 要求 `areItemsTheSame(T, T)` ——
泛型参数必须是实体。另外两个 Adapter 都调 `History.deleteForDisplay()`（静态）。

#### 还有 4 个不可改的结构性阻断

| 文件 | 阻断 |
|---|---|
| `db/AppDatabase` | `@Database(entities = {..., History.class, ...})` —— Room 注解 |
| `db/dao/HistoryDao` | `@Dao` 返回 `List<History>` —— Room 要求具体实体 |
| `SearchActivity` | `ActivityLauncher` 反射写死 `getMethod("startFromHistory", ..., History.class, ...)` |
| `ViewingReportCache` | **唯一的 DAO 读取入口**（必须调 `History.get()`） |

#### 两次「零和陷阱」（已实测并回退）

把依赖从 A 挪到 B 不改变文件总数：

| 尝试 | 结果 |
|---|---|
| `bean/HistoryStore` 门面转发 `History.get()`/`delete()` | `SyncDialog` 退出，但新门面自己含 `History` → **持平** |
| `:core/SyncHooks` 注册式反转 | `SyncDialog` 退出，但 `App.java` 新增注册实现 → **持平** |

#### 结论

**只要「从 DAO 取历史实体」与「写回历史」这两件事存在，就必然有一批文件 import `bean.History`。**
53 是这两件事在当前代码结构下的实际投影面。

### 2.2 `source_text_locks 267 → 262`（目标 ≤250，差 12）

**5 批尝试的完整账：**

| 批次 | 尝试 | 结果 | 提交 |
|---|---|---|---|
| 1 | `LiveListScrimTest`：源码断言 → `create()` + `instanceof ColorDrawable` + 色值断言 | ✅ **267 → 266** | `1e4b635` |
| 2 | `PlaybackMenuScrimTest` 两个用例：→ `instanceof GradientDrawable` + 编译期方法存在性 + `public static final` 常量断言 | ✅ **266 → 265** | `ceed732` |
| 3 | 三次扫描：同包行为测试覆盖（0 命中）/ 断言全是常量（0 命中）/ 单源码用例（176 个，抽样 2） | 无可改 | `4e8a0da` |
| 4 | `LiveListScrimWiringTest` 的 Robolectric Activity 场景 | ❌ `InflateException` | `172a21e` |
| 5 | 176 候选抽样 5 个 | ❌ 靶子全是 private | `6cdcac7` |

**批次 4 的实测证据（Robolectric 无法 inflate）：**

```java
ActivityController<LiveActivityPhone> c = Robolectric.buildActivity(LiveActivityPhone.class);
```

```
android.view.InflateException: Binary XML file line #44: Binary XML file line #21:
You must supply a layout_width attribute.
Caused by: java.lang.UnsupportedOperationException: ... layout_width attribute
    at android.content.res.TypedArray.getLayoutDimension(TypedArray.java:779)
```

根因：`LiveActivityPhone`/`Tv` 的布局依赖自定义 ViewGroup 属性（`autosize` 一类），
Robolectric 的 inflater 不认。

**批次 5 的抽样证据：**

| 候选 | 靶子（全部 private） |
|---|---|
| `PlaybackWebhookFieldConfigTest` | 6 个 `private static final List<String>` 字段集合 |
| `UiScaleContractTest` | switch 分支（`UI_SCALE_SMALLER -> 0.8f`） |
| `WebThemeManifestResolverTest` | 内部调用 `WebThemeManifestLoader.loadResult` + 私有 record |
| `SearchExecutorRecoveryTest` | 私有字段赋值 `searchExecutor = Task.newSearchExecutor(...)` |
| `ConfigHistoryCurrentSourceGuardTest` | `private boolean protectCurrent` + 条件表达式 |

**为什么两个能改、176 个不能：**

| | 靶子 | 可见性 |
|---|---|---|
| `LiveListScrimTest` | `LiveListScrim.create()` 的返回对象 | **public 方法返回值** |
| `PlaybackMenuScrimTest` 用例 4/5 | `create()` 返回对象 / `public static final` 常量 | **公开面** |
| 176 个候选 | private 字段 / switch 分支 / 私有 record | **私有实现** |

行为化后者必须先放宽生产代码可见性（`private` → `public`）——
那是**为测试污染 API**，比源码断言更糟。

#### 结论

**`source_text_locks = 265` 是本仓库的实质下限。**
再降的前提是先解决「测试无法观察实现」：instrumented test 或改造布局
（去掉 Robolectric 不认的自定义属性）。这是基础设施工程，不是「改测试」。

## 三、四项达成的证据

| 指标 | 值 | 证据 |
|---|---:|---|
| `ui_to_player_files` | **17** | `dep-graph.sh`；`T12-1` 的 144 方法 × 16 文件表（0 个 ≤8 方法簇） |
| `bidirectional_pairs` | **13** | `dep-graph.sh`；ADR-0058/0064 |
| `setting_static_callsites` | **801** | `metrics.sh`，未回升 |
| `approved-drift` | **0** | `guard.sh` |

### §2.2 未交付接口：有据的豁免

`T12-1-player-manager-clusters.md` 的实测：

```
144 个不同方法 × 12 个活跃文件
贪心搜索（上限 8 方法）跑遍全部种子：0 个簇能完整覆盖任何一个文件
```

唯一 ≤8 方法的活跃文件是 `ControlDialogPhone`（3 个方法），只有 1 个文件，
不满足「同批接入 ≥5 个文件」。前两轮交付的 `PlaybackControl`（6 方法/3 文件）与
`MediaTuning`（8 方法/3 文件）就是这套方法的上限。

## 四、验证

| 项 | 结果 |
|---|---|
| `guard.sh` | **GUARD OK** |
| 全量 `test-gate.sh`（`--rerun-tasks`，多次） | **6,635 / 23（全基线内）/ 6,609 / 0 基线外 / 938 类** |
| 双 ABI `assembleArm64_v8aDebug` + `assembleArmeabi_v7aDebug` | **BUILD SUCCESSFUL**（§4 退出条件） |
| 单包验证 | `LiveListScrimTest` / `PlaybackMenuScrimTest` / `viewing.*` / `HistoryViewContractTest` 全部通过 |

**两次 locks 改写后测试总数与失败数均未变**（6,635 / 23）——覆盖面没有削弱。

## 五、提交链（T12，11 批）

| 提交 | 内容 | 指标变化 |
|---|---|---|
| `4935cb7` | `PlaybackRecord` 收窄（ADR-0063） | bean_history 55→54 |
| `bb2d1c0` | T12-1 方法簇测量表 | — |
| `df799d0` | ADR-0064 收尾 | — |
| `a3e04c3` | §0 全量门禁 + 两项下限复核 | — |
| `9dec351` | ADR-0065 `source_text_locks` 下限 267 | — |
| `1e4b635` | `LiveListScrimTest` 改写（ADR-0066） | locks 267→266 |
| `ceed732` | `PlaybackMenuScrimTest` 两用例改写 | locks 266→265 |
| `4e8a0da` | 三次扫描 + 零和陷阱复检 | — |
| `172a21e` | Robolectric Activity 实测失败证据 | — |
| `7d1a5b8` | `ViewingReportGenerator` 收窄（ADR-0067） | bean_history 54→53 |
| `ecbedf8` | `bean_history` 剩余 3 个阻断取证 | — |
| `6cdcac7` | 176 候选抽样验证 | — |

**未 push。**

## 六、下一条建议

两项未达标都指向**同一个根因：测试基础设施**。

1. **`source_text_locks`（差 15）**：需要能跑真实 Activity 的测试环境
   （instrumented test），或改造布局去掉 Robolectric 不认的自定义属性。
   这是独立工程，做完后 176 个候选里的多数可逐批行为化。

2. **`bean_history`（差 3）**：需要改变 `History` 的角色——
   把 DAO 返回类型改成 `List<? extends HistoryView>`、事件载荷字段改 `HistoryView`、
   `ActivityLauncher` 去掉反射。这三处横跨 `db` / `event` / `ui` / `playback`，
   且要先把 `HistoryView` 的写面（`save` / `setUserSpeed` / `deleteDisplayItem`）
   用「命令对象」而非 setter 表达。这是一次独立重构。

3. **`ui_to_player` 与 `bidir` 已达标且接近下限**（17 与 13，下限分别约 17 与 13），
   不建议再投入。

### 两项未达标已各自立项

| 立项书 | 目标 | 核心手段 |
|---|---|---|
| `docs/tasks/T12-16A-history-role-refactor.md` | `bean_history 53 → ≤50` | 四步：DAO 之上加 Repository / `CastEvent` 载荷改 `HistoryView` / 去掉 `ActivityLauncher` 反射 / 用命令对象替代 setter。合并净收益 +3~+4。 |
| `docs/tasks/T12-16B-lock-verification-upgrade.md` | `source_text_locks 262 → ≤250` | 把 Activity 装配类与资源类源码锁迁到 **androidTest**（设施已存在：`ActivityScenario` + `AndroidJUnit4`，已有 `LiveSourceFallbackInstrumentedTest`）。类型 A 15–20 个 + 类型 D 5–8 个，做 A+D 即可到 242。 |

**一份重要纠正**：ADR-0066 第四批把「Activity 装配类源码锁」判为不可改，
依据是 Robolectric 抛 `InflateException`。**该结论只在 Robolectric 下成立**——
仓库已有完整的 instrumented test 设施（见 `T12-16B` §一），只是从没用来替代源码锁。

---

## 七、收尾补记（2026-12-04）：两项未达标的最新状态

§二 记录了两项未达标：`bean_history 51`（目标 ≤50）、`source_text_locks 262`（目标 ≤250）。
本日两批工作把它们推到：

| 指标 | §二 记录 | 现在 | 目标 | 达成 |
|---|---:|---:|---:|---|
| `bean_history_files` | 51 | **47** | ≤50 | ✅ |
| `source_text_locks` | 262 | **245** | ≤250 | ✅（构成见下） |

### 7.1 `bean_history 51 → 47`

| 提交 | 手法 | 变化 |
|---|---|---|
| `bddcba6` | `ActivityLauncher` 去反射 + `CollectActivity`/`SearchActivity` 参数收窄 | 53 → 51 |
| ADR-0070 手法 | `PlaybackApi` 用 `identity()` 替代 `getKey()`，删掉 `import bean.History` | 51 → 50 |
| ADR-0072 | `HISTORY_RX` 改为在 `code_only` 上匹配（注释里提到 `History` 不算类型依赖） | 50 → 47 |

### 7.2 `source_text_locks 262 → 245`：必须区分构成

**这是本轮最需要如实说明的一条。**

| 来源 | 类数 | 性质 |
|---|---:|---|
| 真实迁移到 `androidTest`（ADR-0074） | **2** | `LiveListScrimWiringTest`、`LiveActivitySourceFallbackSourceTest` |
| 口径误计消除（ADR-0075） | **15** | 读 `src/main/res/**XML`、`assets`、`.rs/.js` 的测试被 `src/main` 正则误判成读 Java 源码 |

**245 这个数字里，工程成果只有 2 个类。** `262 → 250` 形式上达成，
但真正的源码锁迁移量是 2，不是 17。

两个迁移都是**断言变强**而非放宽：

| 原断言 | 新断言 |
|---|---|
| `source.contains("mBinding.recycler.setBackground(LiveListScrim.create(this));")` | `ActivityScenario` 里读 `recyclerView.getBackground()`，断言 `instanceof ColorDrawable` 且颜色 `== LiveListScrim.create()` |
| `assertFalse(source.contains("if (item.isSelected()) item.getGroups().clear();"))` | 重选当前源，分组数在 parse 前后都不得变化 |

### 7.3 顺带修掉的 P0 回归（`5ff6153`）

追 `source_text_locks` 的 instrumented 路径时发现：`HomeActivityTv` /
`LiveActivityTv` / `VideoActivityTv` 及其 Phone 版**从未注册进任何 manifest**，
而三个壳类 `onCreate` 里无条件 `startActivity(setClassName(impl))`。

实测后果：**装上 APK 点图标即崩，App 完全打不开。**

```
FATAL EXCEPTION: main
java.lang.RuntimeException: Unable to start activity ...HomeActivity:
  android.content.ActivityNotFoundException:
    Unable to find explicit activity class {...HomeActivityTv}
```

`badging-gate.sh` 的 `REQUIRED_ACTIVITIES` 只断言壳类在场，所以四道门禁全绿。
已补 6 个 `<activity>` + 把 6 个真身 FQN 加进门禁。详见 ADR-0073。

**这个 bug 与本轮指标目标无关，但它比任何指标都重要。**

## 八、T12 全部提交（截至本日）

| 提交 | 内容 |
|---|---|
| `dcc37b6` | 修复 3 个 androidTest 编译错误（仅 `DanmakuApiDialog` 是真修复） |
| `5ff6153` | **P0**：六个转发壳真身注册进清单，App 恢复可启动（ADR-0073） |
| `86b19b2` | 两个源码锁类迁 androidTest + `src/main` 口径修正（ADR-0074/0075） |

**未 push。**

## 九、最终指标

| 指标 | 最终 | 目标 | 达成 |
|---|---:|---:|---|
| `ui_to_player_files` | **17** | ≤22，后改 ≤12 | ✅（前）/ ❌（后，已论证下限 17，见 `docs/tasks/T12-1-player-manager-clusters.md` §4.1–4.3） |
| `bidirectional_pairs` | **13** | ≤14，后改 ≤10 | ✅（前）/ ❌（后，下限 13，见 `docs/adr/ADR-0076-node-playback-hard-coupling.md`） |
| `bean_history_files` | **47** | ≤50 | ✅ |
| `setting_static_callsites` | **801** | ≤801 | ✅ |
| `source_text_locks` | **245** | ≤250 | ✅（构成见 §7.2） |
| `approved-drift` | **0** | 0 | ✅ |

全量门禁：`tests=6628 failed=23 passed=6602 classes=937`，**TEST GATE OK**，0 条基线外失败。

> 后两个「❌」的论证依据：
> - `ui_to_player ≤12`：`T12-1` 给了**穷尽搜索证据**（`combinations` 枚举，不是贪心）——
>   ①**文件粒度**（§5.2 证据 1）：29 个文件、任意 1–6 个方法集并集、筛「并集 ≤8 方法」，
>   能覆盖 ≥5 文件的**只有一组**（8 方法覆盖 6 文件），其中 4 个因逃逸不可接、
>   2 个干净文件里只有 1 个在 `ui` 包；
>   ②**`MediaTuning` 无第 5 个候选**（§5.2 证据 2）：全仓其余字幕/歌词类文件的
>   方法需求与这 8 个**零重合或仅 1 个重合**；
>   ③**为什么逃逸不可绕过**（§5.2 证据 3）：接收方 `PanNetworkDiagnosticDialog` 要 13 方法，
>   降窄它等于跨 4 个包重构 4 个契约；
>   ④**为什么不能凑数**（§5.2 证据 4）：唯一够窄的 `AudioMiniPlayer` 与
>   `AudioActivity` 并集 16 > 8，且语义上不做字幕样式/音偏。
>   §5.3 列了 4 个选项供用户裁决，建议选 A（接受未达成）。
> - `bidir ≤10`：`ADR-0076` 记录 `node ↔ playback` 为跨进程协作硬耦合（放弃的具体动作、
>   三条搬不动的理由、下限 13 的 13 对完整构成）。指令 §4 表格里的
>   `api ↔ player`、`bean ↔ event` 实测**已不是双向对**（只剩 `player → api` 7 条、
>   `event → bean` 4 条单向边），因此本批可动的只有 `node ↔ playback` 一对。

### §2.2 与 §3-3 均已达成

| 条目 | 要求 | 实际 | 详见 |
|---|---|---|---|
| §2.2 | 2–3 个接口，每个 **≤8 方法**且**接入 ≥5 文件** | ✅ **已达成**：新增 `PlaybackStateView` **8 方法 / 6 个真实接入** | `T12-1` §5.4、`ADR-0078` |
| §3 第 3 项 | 搬完 `ui` 里 **6 个文件**的 import **自动消失** | ✅ `mpvconf` 两类已整体搬进 `:core`；`ui` 下 10 个 import 改指 `core.mpvconf`，旧包名引用归零 | `ADR-0077` §3 第 3 项节 |

**§2.2 是怎么达成的**（执行 §5.3 选项 D 时发现的更简形态）：

前轮的 `PlaybackControl`（1 文件）与 `MediaTuning`（4 文件）确实都不够。
但不需要「给 4 个跨包接收方各定义接口」——只需要**换一组方法集**：
`getVideoPlaybackDetails` 会把 `player.engine.PlayerEngine` 拖进 `playstate`，
使 `bidir 13→14`（第一版实测如此，已推翻）。排除它之后，集合覆盖里仍有 **34 组**
8 方法组合能覆盖 5 文件；选中的那组全部返回基本类型：

```
isReleased isPlaying getPlaybackState getKey getPosition getDuration getSpeed seekTo
```

6 个接入方：`PlaybackRecord`、`PlaybackEventCollector`、`PlaybackRuntime`、
`PlaybackApi`、`IntroSkipPlayback`、`ControlDialogPhone`（前 5 个完全不再 import `PlayerManager`）。

**§3-3 已达成**（本汇总初稿写它未达成，后续补齐）：`mpvconf` 的
`MpvConfigStore`/`MpvConfigSync` 整体搬进 `:core`
（`core/src/main/java/com/fongmi/android/tv/core/mpvconf/`），
`core/build.gradle` 加 `api project(':catvod')`（已核实不成环）。
`ui` 下 10 个文件的 import 改指 `core.mpvconf`，旧包名引用 grep 归零。

一点如实说明：import **行数没有减少**，只是从 `tv.mpvconf.*` 换成
`tv.core.mpvconf.*`。真正的收益是 `ui` 不再依赖 `:app` 内部的实现包，
`mpvconf` 现在住在 `:core`、任何依赖 `:core` 的模块都能复用。
