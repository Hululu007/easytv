# ADR-0074：源码锁的 instrumented 迁移 —— 实测可迁移面与新的下限

- **状态**：已定稿
- **日期**：2026-12-04
- **批次**：T12-16B 类型 A 首批
- **前置**：ADR-0073（真身注册进清单）、T12-16B §十一

## Context

`source_text_locks 262 → ≤250` 缺 12 个。此前 5 批全部失败，T12-16B 提出两条路：
类型 A（Activity 装配锁迁到 androidTest）、类型 D（资源类）。
类型 A 的硬前置是「Activity 能被 instrumented 拉起」——`ADR-0073` 已解除。

本 ADR 记录首批迁移的实测结果、可信的分类数据，以及**修正后的下限判断**。

## 做了什么

### 1. `LiveListScrimWiringTest`（8 用例）→ `LiveListScrimInstrumentedTest`

原类里 4 个用例断言的是 Java 源码文本，靶子全是**公开面**：

| 原断言 | 新断言 |
|---|---|
| `validator.contains("MIN_LIVE_LIST_SCRIM_OPACITY = 0.20f")` | `assertEquals(0.20f, ThemeProfileValidator.MIN_LIVE_LIST_SCRIM_OPACITY, 0f)` |
| `controller.contains("public static Float configuredLiveListScrimOpacity(boolean light)")` | 真调用：`assertNull(ThemeController.configuredLiveListScrimOpacity(false))` |
| `profile.contains("public Float liveListScrimOpacity;")` | 反射读 `SlotSet.class.getField("liveListScrimOpacity")`，断言新实例为 `null` |
| `editor.contains("LIVE_LIST_SCRIM_OPACITY")` + preview 的 switch 分支文本 | `ThemeEditor.Slot.valueOf("LIVE_LIST_SCRIM_OPACITY").isColor() == false` |

另 2 个用例（TV/手机宿主各自给抽屉画 scrim）改为 `ActivityScenario` 里读
`recyclerView.getBackground()` 断言 `instanceof ColorDrawable` 且颜色与
`LiveListScrim.create()` 逐值相等——**这是源码锁完全观察不到的东西**。

剩下 4 个用例（静态 drawable 回退、三语文案）的靶子确实只有 XML 文本，
原样保留在 instrumented 类里（那里不计入 `source_text_locks`）。

**实测：6/6 通过，`source_text_locks 262 → 261`。**

### 2. `LiveActivitySourceFallbackSourceTest`（5 用例）→ 并入 `LiveSourceFallbackInstrumentedTest`

原类 5 条断言里有 2 条已由既有 instrumented 用例覆盖（源切换会话门闸、
无效源只推进到下一个有效源）。补 1 条行为等价物：

| 原断言 | 新断言 |
|---|---|
| `assertFalse(source.contains("if (item.isSelected()) item.getGroups().clear();"))` | 重新选中已渲染的源，分组数在 parse 前后都不得变化 |

其余 2 条是「某个赋值字面量在文件里出现 2 次」「某个字段必须声明为 private」
——纯内部结构，没有行为等价物，随类删除。

**实测：3/3 通过，`source_text_locks 261 → 260`。**

## 一个必须记录的发现：可迁移面比 T12-16B 估计的小得多

T12-16B 类型 A 估的是「15–20 个」。本次对 261 个锁类做了全量分类：

| 断言形态 | 类数 | 能否行为化 |
|---|---:|---|
| `public-const`（断言公开常量/枚举/公开方法） | 15 | 部分——但多数与私有逻辑同文件，删不掉 |
| `enum-ish`（断言枚举值字面量） | 38 | 同上 |
| `call-seq`（断言方法内调用序列） | 72 | ❌ 只有源码能观察顺序 |
| `private-field`（断言私有字段声明/赋值） | 43 | ❌ 需要放宽生产代码可见性才能测 |
| `other` | 93 | 逐类不同，多数同上 |

**关键约束：`source_text_locks` 按「类」计数，不按「用例」。**
一个类里只要还有**一个**用例读 `.java`，它整体仍计入。
所以「把一个类的 4 个用例改成行为断言、留 1 个」= 指标不变。

这就是 5 批尝试全部失败的结构性原因，也解释了为什么能迁移的只有
`LiveListScrimWiringTest`（整个类可以搬走）和
`LiveActivitySourceFallbackSourceTest`（整个类可以删除）。

## Decision

**本轮真实迁移 2 个类（262 → 260），不作进一步逐类迁移。**

理由不是「做不动」，而是**收益与风险不再匹配**：

- 剩下的 Activity 装配锁类（35 个纯 Java 装配）大多靶向 `TmdbDetailActivity` /
  `VideoActivityTv`，拉起它们需要完整配置源、TMDB 凭据、可播放媒体。
  为 1 个类引入一套端到端夹具，是把测试基础设施的成本转嫁到指标上。
- 真正能零成本的只剩「公开常量」那 15 个，其中多数与私有逻辑同文件、删不掉。
- 已经到手的 2 个是**方法论上正确的迁移**：新断言比旧断言更强
  （运行时颜色 vs 源码里有没有那行字），不是为指标而删测试。

> **后续（同日，ADR-0075）**：继续排查候选时发现 `SOURCE_TEXT_JAVA_SRC_RX` 的
> `src/main` 分支把 17 个**读 res/assets/非 Java 文件**的测试也计进了源码锁。
> 修正口径后指标落到 **245**。因此本文件说的「260 是下限」只在**旧口径**下成立；
> 真实的工程成果仍是本节这 2 个类，另外 15 个是口径误计的消除。见 ADR-0075。

## Consequences

| 指标 | 本批前 | 本批后 |
|---|---:|---:|
| `source_text_locks` | 262 | **260** |
| `source_text_lock_cases` | 1888 | 1872 |
| 其余四项 | 不变 | 不变 |

`source_text_lock_lines` 下降约 100 行，来自两个类的删除。

### 正向

- `LiveListScrimWiringTest` 的 6 个断言从「文件里有这行字」升级为
  「运行时背景是不是一块纯黑」——覆盖面**增强**了。
- `LiveSourceFallbackInstrumentedTest` 新增「重选当前源不清空分组」，
  这是原源码锁想守但守不住的东西（`contains` 只能证明那行否定语句不在，
  不能证明清空逻辑没换个写法复活）。
- `androidTest` 源集从「可编译但不可运行」变成**真正在 CI 可跑的两套契约**
  （ADR-0073 是前置）。

### 代价

- `androidTest` 需要设备/模拟器才能跑，本地单测循环之外多一层。
  但原来的 `LiveSourceFallback` 用例本来就只能 instrumented 跑，不是新增负担。

### 未解决

要真正到 250，需要的是**测试基础设施工程**，不是改测试：

1. 给 `TmdbDetailActivity` / `VideoActivityTv` 做一套可在 instrumented 里
   启动的夹具（免网络配置源 + 本地媒体 + TMDB 存根）。做完后 35 个纯装配
   锁类里的多数可迁移。
2. 或引入自定义 lint 规则替代「读源码文本」这个模式本身——那不是靠删测试类
   降指标，而是让这类断言从源头不再被写出来。

两条都在本 ADR 之外。

## Rollback

两个类的改动可独立 revert：
- `LiveListScrimWiringTest` 删除 + `LiveListScrimInstrumentedTest` 新增
- `LiveActivitySourceFallbackSourceTest` 删除 + `LiveSourceFallbackInstrumentedTest` 扩用例

revert 后两处都会回到源码文本断言，指标回到 262。

## 相关

- `docs/tasks/T12-16B-lock-verification-upgrade.md` §十一
- `docs/adr/ADR-0073-activity-impl-manifest-registration.md`
- `docs/adr/ADR-0038`（`source_text_locks` 的口径来源）
