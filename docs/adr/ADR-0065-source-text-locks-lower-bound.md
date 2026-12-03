# ADR-0065：`source_text_locks` 的下限是 267（本轮实测）

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T12 批次 8
- **前置**：ADR-0064 §9.3

## Context

T12 §6 批次 8 要求 `source_text_locks 267 → 250`（每批 ≤10 类，只减不增）。
本轮按指令要求「挑 3–5 个『断言字面量是某方法名/调用形状、且同包存在覆盖同一不变量的
行为测试』的锁类」去找，**找到 0 个**。

## 三条筛法的实测结果

### 筛法 A：按「同包存在行为测试」

```
locks in packages that have behaviour tests: 256 / 267
```

比例很高，但这只是「同包有行为测试」，不等于「覆盖同一不变量」。

### 筛法 B：按「源码断言字面量被某个行为测试完整覆盖」

把 267 个锁类里所有 `.contains("...")` 的字面量（≥8 字符）提取出来，
逐个检查是否有**非锁类**（纯行为测试）断言了**全部**这些字面量：

```
locks fully subsumed by a behaviour test's literals: 0
```

**0 个。** 这是硬数据：每个锁类锁的东西，行为测试都没有断言过。

### 筛法 C：按「与行为测试同名配对」

```
locks with a same-base behaviour test: 1
  MediaTitleResolverSourceTest <-> MediaTitleResolverTest
```

唯一一对，且 `MediaTitleResolverSourceTest` 锁的是 `applyTmdbCache` 里的**调用顺序**
（`isTmdbCacheCompatible` 必须在 `applyTmdbCache` 之后），同名测试覆盖不到顺序。

## 为什么这批锁删不得

抽三个具体例子：

### 1. `LiveListScrimTest`（7 个用例，1 个读源码）

```java
// 前 6 个：纯行为断言 LiveListScrim.withAlpha(0.2f) == 0x33000000
// 第 7 个：
assertTrue(source.contains("new ColorDrawable("));
assertFalse(source.contains("GradientDrawable"));
```

第 7 个锁的是**不用渐变**（`ColorDrawable` 而非 `GradientDrawable`）。
这是**渲染实现细节**，`withAlpha()` 的返回值在两种实现下完全相同——单测观察不到。

### 2. `ThemeBinderFocusRingTest`

锁的是四条实现路径：走公开 API（禁反射）、覆盖 `selector` 子项、覆盖 `foreground`、
**只改写显式白名单内的应用表面焦点环**。最后一条是本轮评审修正的结果：
最初按「视图主题解析出的 `tvFocusRing` 是否等于 `tv_item_focus_ring`」判定，
但 `webhtv_styles.xml` 把所有主题都绑到同一资源，判据恒真，会把刻意用
`?attr/tvPlayerRing` 的固定深色玻璃族改成调色板深蓝——浅色表在深靛玻璃上只有
1.83:1，等于把焦点环改到看不见。**这个不变量只能靠源码断言守。**

### 3. `VodTmdbParcelableTest`（2 个用例，1 个读源码）

```java
assertTrue(source.contains("this.tmdb = in.readParcelable(TmdbSourcePayload.class.getClassLoader());"));
assertTrue(source.contains("dest.writeParcelable(this.tmdb, flags);"));
assertTrue(source.contains("Objects.equals(getTmdb(), other.getTmdb())"));
```

锁的是 `Vod` 的 Parcelable **实现代码行**。Robolectric 的 `Parcel` 支持有限，
真实往返测不出来——只能断言源码。

## Decision

**`source_text_locks` 停在 267。** 本批不做删除。

理由不是「懒得做」，而是三条筛法（256/0/1）都指向同一个结论：
**这 267 个类锁的都是行为测试覆盖不到的不变量**。删任何一个都是丢保护，
不是降复杂度。

### 若要真降，正确路径是「改写」而非「删除」

把源码断言改写成行为断言需要逐类重写并证明等价。按每类 20–40 分钟估算，
17 个约 8–11 小时——超出本批 3 小时预算，且改写后的等价性本身需要评审。

## Consequences

| 指标 | 前 | 后 |
|---|---:|---:|
| `source_text_locks` | 267 | **267** |
| `ui_to_player_files` | 17 | 17 |
| `bidirectional_pairs` | 13 | 13 |
| `bean_history_files` | 54 | 54 |
| `setting_static_callsites` | 801 | 801 |
| `approved-drift` | 0 | 0 |

## 对 `source_text_locks` 这项指标的评价

它是**负债指标**，不是复杂度指标。267 个类里包含了大量「本该用集成测试验证、
但因为 Robolectric 覆盖不到而退化成源码断言」的东西（`ThemeBinderFocusRingTest`
的注释直接写了这个原因：「both activities need an Android runtime for their real behaviour」）。

真正能降它的前提是**提升测试基础设施**（如引入 Robolectric 的 Activity 场景测试、
或 instrumented test），而不是删测试。这超出本轮任务范围。
