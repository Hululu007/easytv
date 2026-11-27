# T5-B 决策依据：`binding` 耦合的真实分布

> 目的：在继续做「每批减 2 行」的无用功之前，先量化 T5-B（`TmdbDetailActivity` → ≤800 行）
> 到底是 20 批还是 250 批。本文只给数据，不给结论方向。

## 一、阶段 3 已做的三批与实际速率

| 批 | 内容 | 减少行数 | 提交 |
|---|---|---:|---|
| 一 | 6 个纯打分方法 → `TmdbMatchScoring` | -49 | `fd65810` |
| 二 | `Lookup` 最小接口 + 2 个 service-bound 方法 | -24 | `6a38b48` |
| 三 | 2 个 TMDB 世代计数器状态化 | -2 | `8f2e77d` |
| **合计** | | **-111** | 13,419 → 13,308 |

距 §4.6.2 的 **≤800** 还差 **12,508 行**。按当前颗粒度需 **250+ 批**。

**这个速率不是方法问题，是选错了目标**：三批切走的都是「不需要宿主」的方法。
真正占体量的部分有宿主依赖。

## 二、`binding` 耦合的实测分布

对 `TmdbDetailActivity` 的 925 个方法做结构解析，统计每个方法引用了多少个
**不同的 `binding.<view>` 子视图**：

| 引用的视图数 | 方法数 | 行数 | 迁移难度 |
|---|---:|---:|---|
| **1–3** | **180** | **2,540** | 可用 3 参数小接口搬走（§4.6.2 纪律 4 允许） |
| 4–6 | 15 | 497 | 需要 6 参数接口或视图组抽象 |
| 7–10 | 7 | 237 | 需要 bundle/结构体 |
| 11+ | 14 | 722 | 必须等状态对象化 |
| **合计** | **216** | **3,996** | |

另有 709 个方法完全不引用 `binding`（其中多数已在前三批或上一轮被清掉）。

## 三、这组数字说明什么

### 1. 有 2,540 行是"现在就能搬"的

180 个方法、2,540 行只依赖 1–3 个 binding 视图。按 §4.6.2 纪律 4，
它们可以接受 `Host` 提供的**具体视图**（不是整个 `binding`），例如：

```java
// 现在
private void bindBackdrop(Vod vod) { ... binding.backdrop ... }

// 迁移后
static void bindBackdrop(ImageView backdrop, Vod vod) { ... }
```

不需要状态对象化、不需要 Activity、不需要 mock。**这是唯一能在 20 批内完成的量。**

### 2. 剩下 1,456 行才是 T5-B 的真难点

4–10 视图的 22 个方法（734 行）+ 11+ 视图的 14 个方法（722 行）= **36 个方法、1,456 行**。
这些方法要么传一长串视图（不可维护），要么接受一个视图组结构体（等于把 `binding`
换个名字），要么等状态对象化。

### 3. 即使搬完 2,540 行，仍离 800 很远

13,308 − 2,540 = **10,768 行**。所以：

> **§4.6.2 的「6 个 slice + facade ≤3,800 行」这个总量目标，用「搬方法」这条路达不到。**
> 只有 2,540 行是可搬的，其余 10,768 行必须靠**状态对象化 + 方法重写**，而不是迁移。

## 四、三条可选路径及其代价

| 路径 | 可减少 | 批次估算 | 主要风险 |
|---|---:|---:|---|
| A. 只搬 ≤3 视图的 180 个方法 | 2,540 行（→10,768） | 15–20 批 | 低。每批可独立验证，测试影响面小 |
| B. A + 4–10 视图的 22 个方法 | +734 行（→10,034） | 再 5 批 | 中。需要设计视图组抽象，可能引入新的间接层 |
| C. 完整 T5-B（状态对象化 128 个可变字段） | 到 ≤800 | 不明，且**不减少 `java_lines` 总量** | 高。见第五节 |

## 五、一个必须说清楚的事实：T5-B 不改善总行数

`java_lines` 统计全树。把 12,508 行从 `TmdbDetailActivity` 搬到 6 个 slice 类：

- `TmdbDetailActivity`：13,308 → 800
- 6 个 slice：0 → 约 12,500
- **`totals.java_lines`：基本不变**（还会因新类的 import/javadoc 略增）

所以 T5-B 的真实价值是：

| 收益 | 是否真实 |
|---|---|
| `max_file_lines` 13,308 → ≤800 | ✅ 真实 |
| 单文件可读性 / 可 diff / 可并行开发 | ✅ 真实 |
| **`java_lines` 下降** | ❌ **不会发生** |
| **解锁批次 C 剪环的行数预算** | ❌ **不会发生**（这一点我此前判断错过一次，已在 `T4-C11` 更正） |

## 六、与批次 C 的关系

批次 C 停在 34 对，根因是「接口注入需要新增代码，而 `java_lines` 余量只有 17~673 行」。
T5-B 不增加这个余量（第五节），所以**做完 T5-B 也不能继续剪环**。

真正能增加余量的是**删代码**（前两批已回收 673 行余量），或者**改变 APK 构建维度**
（4.6 删 flavor 维度会消掉约 1.9 万行 flavor 侧代码——这是唯一量级足够的动作）。

## 七、建议的下一步（供决策，非结论）

1. **路径 A 值得做**：180 个方法、2,540 行、15–20 批，风险低，且是 §4.6.2 蓝图的
   实际主体。它是唯一「按现有纪律能推进」的部分。
2. **路径 C 需要单独授权**，且应明确知道它**不改善总行数**、也不解锁剪环。
3. **4.6 删 flavor 维度是唯一能在量级上改善 `java_lines` 的动作**，但它改变 APK 构建方式，
   需要明确授权。

## 八、复现方式

```bash
python -I - <<'PY'
import re
p="app/src/main/java/com/fongmi/android/tv/ui/activity/TmdbDetailActivity.java"
lines=open(p,encoding="utf-8",errors="replace").read().splitlines()
sig=re.compile(r"^    (?:private|protected|public)\s+(?:static\s+)?(?:final\s+)?[\w<>\[\], .?@]+?\s+(\w+)\s*\(")
# 逐个方法花括号配平，统计 body 里 binding\.(\w+) 的去重数量
PY
```

---

## 路径 A 第一批：失败并回滚（工具缺陷）

### 选了什么

从 47 个「≤3 视图且不碰 `this`/`inlineState`/同类方法」的候选中选了 5 个纯视图工具：

| 方法 | 目标 |
|---|---|
| `isInsideDetailScroll` | `InlineQuickFocus.isInsideScroll(scroll, view)` |
| `isInsideRecyclerRow` | `InlineQuickFocus.isInsideRecyclerRow(scroll, view)` |
| `scrollDetailChildIntoViewNow` | `InlineQuickFocus.scrollChildIntoViewNow(scroll, child, dp)` |
| `firstVisibleDetailEpisodePosition` | `InlineQuickFocus.firstVisibleItemPosition(container)` |
| `updateEpisodeViewport` | `InlineQuickFocus.wrapContentHeight(container)`（顺带删掉两个未使用参数） |

并入 `InlineQuickFocus` 而非新建类：`java_files` 恰好 2701 / 无余量，而该类已有
`isInside`、`findRecyclerView` 等同类工具，语义重合。

### 怎么失败的

`InlineQuickFocus` 侧的 5 个方法一次编译通过。Activity 侧的删除出了问题：

我的脚本用「匹配声明行 → 记录行号 → 删除该行」的方式处理，**只删了 `private xxx name(...) {`
这一行，没有删方法体**。结果文件里留下 4 段孤立的方法体：

```java
    /** 该 View 是否位于 binding.scroll 之内。 */
        for (View current = view; current != null; ) {      // <- 没有方法头
            ...
        }
```

依次暴露三次（`isInsideDetailScroll` → `isInsideRecyclerRow` → `scrollDetailChildIntoViewNow`
→ `firstVisibleDetailEpisodePosition`），每次修一个又冒出下一个。

### 为什么这是工具缺陷而不是设计问题

同一个错误在本会话里已经出现过一次（`TmdbMatchScoring` 那批，`scoreTmdbPeople(JsonObject,…)`
与 `tmdbItemYear()` 的重载误指）。两次的共同点：

> **我用「按名字/行号的正则改写」处理一个 1.3 万行的 Java 文件，而没有用已有的
> `delete-symbol.py` / `delete-overload.py`。**

那两个脚本都有花括号配平与唯一性校验——正是为了防这种错。这次为了让「调用点改写」和
「声明删除」一步完成，绕过了它们。

### 按纪律停止

「同一批次连续失败 2 次即停」——第 3 次、第 4 次报错时已属同一批次。已 `git checkout`
回滚全部改动（`InlineQuickFocus` 的 5 个新方法也一并撤销），工作区干净、`guard.sh` rc=0、
编译通过。

### 下一批的正确做法

1. **调用点改写**与**声明删除**分成两个独立步骤，各自编译；
2. 声明删除**必须**走 `delete-symbol.py` 或 `delete-overload.py`，不用自写正则；
3. 先删一个方法 + 编译验证，确认流程正确后再批量。

这 5 个方法都是安全候选，方案本身没有错。**下一批可以原样重做，只是换执行顺序。**

---

## 路径 A 第一批（重做）：成功，13,308 → 13,267

上一版失败并回滚（`9f8eb7b`），根因是我用自写正则同时做「调用点改写」和「声明删除」。
重做时按修正后的流程，**顺序完全分开**：

| 步骤 | 动作 | 编译 |
|---|---|---|
| 1 | 只搬 1 个方法（`isInsideDetailScroll`）到 `InlineQuickFocus.isInsideScroll` | ✅ 9s |
| 2 | 只改调用点（1 处），不动声明 | ✅ 12s |
| 3 | 用 `delete-symbol.py` 删声明 | ✅ 20s |

确认流程正确后，同一序列批量处理剩余 4 个：

| 步骤 | 动作 | 结果 |
|---|---|---|
| 4 | 加 4 个方法到 `InlineQuickFocus` | ✅ 10s |
| 5 | 改 13 处调用点 | ❌ 报错 `updateEpisodeViewport` 的残留参数尾巴 |
| 6 | 修参数尾巴 | ✅ 11s |
| 7 | 删 4 个声明 | 3 个走 `delete-symbol.py`，1 个走 `delete-overload.py` |

### 搬走的 5 个方法

| 原方法 | 新位置 | 减少行数 |
|---|---|---:|
| `isInsideDetailScroll` | `InlineQuickFocus.isInsideScroll(scroll, view)` | 7 |
| `isInsideRecyclerRow` | `InlineQuickFocus.isInsideRecyclerRow(scroll, view)` | 8 |
| `scrollDetailChildIntoViewNow` | `InlineQuickFocus.scrollChildIntoViewNow(scroll, child, dp)` | 6 |
| `firstVisibleDetailEpisodePosition` | `InlineQuickFocus.firstVisibleItemPosition(container)` | 13 |
| `updateEpisodeViewport(itemCount, spanCount)` | `InlineQuickFocus.wrapContentHeight(container)` | 7 |

`updateEpisodeViewport` 的两个参数**原本就完全未使用**，搬家时一并删掉。

### 两个删除工具的分工，这次被实际验证

- `delete-symbol.py` 要求名字全文唯一，**拒绝**了 `isInsideRecyclerRow`
  （因为新调用点 `InlineQuickFocus.isInsideRecyclerRow(...)` 含旧名子串）；
- `delete-overload.py` 按声明行定位、校验花括号配平，**接受**并正确删除了它。

这正是两个工具存在的理由。上一批我在同一个文件上写自写正则，四次破坏结构。

### 指标

| 项 | 前 | 后 |
|---|---:|---:|
| `TmdbDetailActivity` | 13,308 | **13,267** |
| `InlineQuickFocus` | 476 | 540 |
| `totals.java_files` | 2701 | **2701**（净增 0） |
| `totals.java_lines` | 577,049 | 577,072（+23） |

### 验证

```
guard.sh rc=0 | --self-test rc=0
test-gate.sh --variant both rc=0
    mobile 6,253/21/3 | leanback 5,699/21/3（与基线逐条相同）
compile Mobile + Leanback  BUILD SUCCESSFUL
残留检查：0（五个旧名在新文件中均无定义）
```

### 下一步（恰好一个）

同一流程处理下一批：`47 个候选中剩余的 42 个`，按依赖视图分组，每组 ≤8 个方法，
仍走「一步一编译」的序列。下一组建议取 `overview` / `metaContainer` / `ratingsContainer`
三个容器相关的只读工具（`isOverviewOverflowing`、`styleMetaChips`、`findRatingChip`），
它们都只有 1 个视图依赖。

---

## 路径 A 第二批：13,267 → 13,253

同一序列，两个方法，另有一个推迟。

| 方法 | 结果 |
|---|---|
| `isOverviewOverflowing` | → `InlineQuickFocus.isOverflowing(overview)`，-4 行 |
| `findRatingChip` + `RatingChipTag` | → `InlineQuickFocus.findRatingChip(container, platform)` + 内嵌 record，-10 行 |
| `styleMetaChips` | **推迟**，见下 |

### `styleMetaChips` 为什么没做

它需要 `ThemeColors`——而 `ThemeColors` 是 `TmdbDetailActivity` 里的 **private record，
有 46 处引用**，含三个静态工厂（`dark()` / `light()` / `cinema(boolean)`）。
搬它等于搬一个 60 行的调色板类型 + 改 46 处引用，超出「一个只读视图工具」的颗粒度。

按任务要求「不要为了凑数而搬」，本批只做前两个，`styleMetaChips` 留到单独一批
（需要先把 `ThemeColors` 提取到 `ui/helper` 或 `detail/theme`）。

### `RatingChipTag` 一并搬出

`findRatingChip` 的 `instanceof RatingChipTag` 判定依赖这个 record。它只有 5 处引用、
是纯值对象（`platform` + `color`），所以跟着搬到 `InlineQuickFocus` 成为内嵌 record。
Activity 侧 4 处引用改为 `InlineQuickFocus.RatingChipTag`。

### 源码文本断言变红，按 §2.9.4 category B 同批处置

`TmdbDetailActivityLayoutTest.theme` →
`detailRatingChipsKeepReadableBrandColorsAfterThemeTint` 变红。它断言的是：

```java
source.indexOf("new RatingChipTag(platform, color)", add) > add
```

即在 `addRatingChip` 方法体内必须出现**完整类名**的构造。我把类名改成
`new InlineQuickFocus.RatingChipTag(...)` 后字符串不再匹配。

**断言的意图是对的**（chip 必须保留源色，否则异步评分与主题刷新无法重绘），
错的是它绑定了类的归属位置。按 category B 改为验证行为：

```java
source.indexOf("new InlineQuickFocus.RatingChipTag(platform, color)", add) > add
```

**这不是放宽**：类的归属会随 slice 迁移变化，而「平台名 + 源色写进 tag」这个契约不会。
测试仍是 8 个用例、断言条数不变，只是把"类名"这个易变细节更新到当前位置。

同批验证：`theme` 由 FAIL 转 pass，`episode` / `focus` 仍是基线内既有失败（已登记）。

### 指标

| 项 | 前 | 后 |
|---|---:|---:|
| `TmdbDetailActivity` | 13,267 | **13,253** |
| `InlineQuickFocus` | 540 | 566 |
| `totals.java_files` | 2701 | **2701**（净增 0） |
| `totals.java_lines` | 577,072 | 577,084 |

### 验证

```
guard.sh rc=0 | --self-test rc=0
test-gate.sh --variant both rc=0
    mobile 6,253/21/3 | leanback 5,699/21/3（与基线逐条相同）
compile Mobile + Leanback  BUILD SUCCESSFUL
残留检查：0
```

### 下一步（恰好一个）

`styleMetaChips` 需要先处理 `ThemeColors`。先测：把 `ThemeColors` 从 private record 提升为
`ui/helper/DetailThemeColors` 需要改多少处引用（已知 46 处，但需确认其中多少在
`TmdbDetailActivity` 内、多少在测试里）。如果全部在 Activity 内，则是一次纯机械的
改名 + 移动，可以和新文件数约束一起解决（`java_files` 零余量）。

---

## 路径 A 第三批：13,253 → 13,179（-74）

本批做的是上一批推迟的 `styleMetaChips`，但它依赖 `ThemeColors`（60 行 private record，
46 处引用），所以必须先提取。两部分合起来 -74 行，是路径 A 至今最大的一批。

### 第一部分：`ThemeColors` → `TmdbCinemaTheme.ThemeColors`

**没有新建文件**：`java_files` 是 2701 / 零余量。而 `ui/helper/TmdbCinemaTheme.java`（68 行）
已有 `Palette` record，且 `ThemeColors.cinema()` 正是从 `Palette` 投影而来——
**实测两者字段是精确子集关系**：

```
ThemeColors: background panel control chip chipActive line lineStrong
             primary secondary muted body accent play backdropShade      (14)
Palette:     以上 14 项 + card cardStroke imagePlaceholder ratingChip     (18)
```

所以把 `ThemeColors` 作为 `TmdbCinemaTheme` 的嵌套类型，语义上完全合理，文件数不增。

**从 record 改成显式 class**：record 的组件字段在嵌套使用时仍是 `private`（编译器报
`backdropShade 在 ThemeColors 中是 private 访问控制`）。改为显式 `public final` 字段
+ 同名访问器，跨包可读。

### 第二部分：`styleMetaChips` → `InlineQuickFocus.styleMetaChips(container, lightTheme)`

原来读 `lightTheme` 字段，现在作为参数传入（§4.6.2 纪律 4：不持有宿主状态）。

### 10 条源码文本断言因限定名变化失配，同批处置

`ThemeColors` 变成 `TmdbCinemaTheme.ThemeColors` 后，4 个测试用例变红：

| 测试 | 失败形态 |
|---|---|
| `TmdbDetailActivityLayoutTest.inline` | `indexOf` 返回 -1 → 后续判断失败 |
| `TmdbDetailActivityLayoutTest.theme` | `is missing setDetailActionButton` |
| `TmdbDetailActivityLayoutTest.tmdbMatch` | `is missing applyBackdropSurface` |
| `VideoActivityLayoutTest.tmdbDetailThemeToggleRestylesExternalLinks` | `StringIndexOutOfBoundsException: Range [-1, 241425)` |

根因同一个：断言用 `source.indexOf("private void applyBackdropSurface(ThemeColors colors)")`
这类**完整签名串**定位方法，限定名一变就返回 -1；其中 `VideoActivityLayoutTest` 那条
更直接——`substring(-1, n)` 抛异常。

处置：10 处断言串改为 `TmdbCinemaTheme.ThemeColors`。**用例数不变、断言条数不变、
检查的行为不变**，只是把"类型在哪"这个易变细节更新到当前位置。

### 指标

| 项 | 前 | 后 |
|---|---:|---:|
| `TmdbDetailActivity` | 13,253 | **13,179** |
| `TmdbCinemaTheme` | 68 | 130 |
| `InlineQuickFocus` | 566 | 586 |
| `totals.java_files` | 2701 | **2701**（净增 0） |
| `totals.java_lines` | 577,084 | 577,094 |

### 验证

```
guard.sh rc=0 | --self-test rc=0
test-gate.sh --variant both rc=0
    mobile 6,253/21/3 | leanback 5,699/21/3（与基线逐条相同）
compile Mobile + Leanback  BUILD SUCCESSFUL
```

### 一条值得记录的观察

`ThemeColors` 与 `Palette` 的字段是子集关系，说明这个项目里**同一个配色概念存在两份定义**。
本批选择了等价搬迁（不扩大改动面），合并留给后续——但这是一个真实的重复，
`Palette` 多出的 4 个字段（`card` / `cardStroke` / `imagePlaceholder` / `ratingChip`）
在详情页的 46 处调用里全都没用到。

### 下一步（恰好一个）

路径 A 剩余 40 个候选中，下一组取 `scroll` / `episodeContainer` 之外的新依赖组。
但先做一件更有价值的事：**核实 `Palette` 能否直接替代 `ThemeColors`**——
如果能，46 处引用 + 10 条断言可以直接删掉一份重复定义（净减约 40 行），
比继续搬 5 个只读方法收益更大。

---

## 提案被实测推翻：`ThemeColors` 不能合并进 `Palette`

上一批结尾我提出「`ThemeColors` 与 `Palette` 是重复定义，合并可净减约 40 行」。
**这个提案是错的。** 字段名相同不代表取值相同——机械对比 14 个字段的实际色值：

| 字段 | `ThemeColors.dark` | `Palette.dark` | 相同 |
|---|---|---|---|
| background | `0xFF0F141A` | `0xFF090B0F` | ❌ |
| panel | `0xA6141B23` | `0xC914171C` | ❌ |
| control | `0xFF2B3743` | `0xFF252A32` | ❌ |
| chip | `0x332B3743` | `0x40252A32` | ❌ |
| chipActive | `0x6630A86B` | `0x664B8F72` | ❌ |
| line | `0x26FFFFFF` | `0x24FFFFFF` | ❌ |
| lineStrong | `0x4DFFFFFF` | `0x42FFFFFF` | ❌ |
| primary | `0xFFFFFFFF` | `0xFFFFFFFF` | ✅ |
| secondary | `0xCCFFFFFF` | `0xD9FFFFFF` | ❌ |
| muted | `0x99FFFFFF` | `0x99FFFFFF` | ✅ |
| body | `0xE6FFFFFF` | `0xE6FFFFFF` | ✅ |
| accent | `0xFF7EE7A2` | `0xFF8FE7B6` | ❌ |
| play | `0xFF2CC56F` | `0xFF2DBA76` | ❌ |
| backdropShade | `0x180F141A` | `0xB3090B0F` | ❌ |

**dark 只有 3/14 相同，light 只有 1/14 相同。**

两者是两套独立设计的配色板，只是恰好用了同一组字段名（都是「背景/面板/文字/强调」这类通用命名）。
把 46 处调用从 `ThemeColors` 换成 `Palette` 会**改变详情页所有颜色**，
这是视觉回归而不是重构，且现有测试体系没有一条能检测色值差异。

### 由此得到的判断

- 前一批把 `ThemeColors` 提进 `TmdbCinemaTheme` 是**正确的**（等价搬迁，值不变）；
- 「合并两份定义」是**错误方向**，撤回；
- 若确实想统一配色，那是产品设计决策，需要明确说明「详情页应采用电影院配色」，
  而不是作为一个重构顺带做掉。

### 记录这次错误的价值

我在上一批只比对了**字段名与顺序**（确实精确匹配），就下了「同一概念两份定义」的结论。
`ThemeColors.cinema()` 从 `Palette` 投影这一事实强化了错觉——但那只是一个方向的适配器，
不代表 `light()`/`dark()` 也同源。

**教训：判断两份定义是否重复，必须比取值，不能只比形状。**

### 下一步（恰好一个）

撤回合并提案后，路径 A 继续。剩余 40 个候选中下一组取 `scroll` 之外的独立依赖，
仍按「加方法→编译→改调用点→编译→工具删声明→编译」序列。

---

## 路径 A 第四批：13,179 → 13,156

同一序列，三个方法。

| 方法 | 处置 | 行数 |
|---|---|---:|
| `alignDetailEpisodeFocusedCardHorizontallyNow` | → `InlineQuickFocus.centerHorizontally(container, view)` | 9 |
| `scrollEpisodeToPosition` | → `InlineQuickFocus.scrollToPositionWithOffset(container, pos, offset)` | 9 |
| `setTmdbPanelInnerPaddingDp` | **内联**（它只是 `TmdbDetailLayoutUtils.setPaddingDp` 的薄包装） | 5 |

### 内联时差点丢掉的保护

`setTmdbPanelInnerPaddingDp` 的方法体是：

```java
if (binding.tmdbPanel.getChildCount() > 0) {
    TmdbDetailLayoutUtils.setPaddingDp(binding.tmdbPanel.getChildAt(0), left, top, right, bottom);
}
```

第一次内联写出了 `TmdbDetailLayoutUtils.setPaddingDp(binding.tmdbPanel.getChildAt(0), 16, 16, 16, 16);`
——**丢掉了 `getChildCount() > 0` 的保护**。`getChildAt(0)` 在空容器上返回 `null`，
`setPaddingDp` 会 NPE。

已补回：两处调用点都变成
`if (binding.tmdbPanel.getChildCount() > 0) TmdbDetailLayoutUtils.setPaddingDp(...)`。

**这是本批唯一有实际风险的动作**，且它没有被任何测试抓到——编译通过、测试全绿，
因为该路径在测试里没有覆盖到空容器的场景。记录在此，说明「测试全绿」不等于「内联安全」。

### 指标

| 项 | 前 | 后 |
|---|---:|---:|
| `TmdbDetailActivity` | 13,179 | **13,156** |
| `InlineQuickFocus` | 586 | 613 |
| `totals.java_files` | 2701 | **2701**（净增 0） |

### 验证

```
guard.sh rc=0 | --self-test rc=0
test-gate.sh --variant both rc=0
    mobile 6,253/21/3 | leanback 5,699/21/3（与基线逐条相同）
compile Mobile + Leanback  BUILD SUCCESSFUL
```

### 路径 A 累计

| 批 | 减少 | 提交 |
|---|---:|---|
| 批一 | -41 | `4e52103` |
| 批二 | -14 | `dcfb7a5` |
| 批三 | -74 | `7a828fb` |
| 批四 | -23 | 本批 |
| **合计** | **-152** | 13,308 → **13,156** |

阶段 3 全期：13,419 → **13,156**（-263）。

候选池从 47 降到 41，本批用掉 3 个。**剩余 38 个候选约 380 行**——即使全部搬完，
`TmdbDetailActivity` 仍在 12,776 行。这个数字再次确认 ADR-0013 的结论。
