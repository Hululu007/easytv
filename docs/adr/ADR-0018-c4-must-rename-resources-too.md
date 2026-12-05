# ADR-0018：c4 的「改名共存」必须连资源一起改名，规模是 180 个文件不是「13 个」

- **状态**：已定稿
- **日期**：2026-11-28
- **批次**：T6-4.6-c4（dup 收敛 B/C 桶）
- **相关**：ADR-0016（dup_files 只能靠删 mode 归零）、`T6-4.6-c4-rename-coexist`

## 背景

4.6-c 指令给 c4 的定义是：

> 45 对 Jaccard < 0.70 是两套已分叉的实现，硬合并 = 45 个高风险重写。
> 改为**改名共存**：两侧类体原样迁入 `main`，改名为 `XxxTv` / `XxxPhone`；
> 用选择点收口；每 6–8 对一批提交。

并给出退出标准：`flavor.dup_files` 降到 0、`java_files` 不变（是搬迁不是新建）。

## 实测

### 1. 61 对，不是 45 对；且只有 61 对能靠 Java 改名解决

`dup-scan` 当前口径（`jaccard-L3-v1`）读数为 **61**，分桶 0.95-1.0:1 / 0.85-0.90:5 /
0.70-0.85:10 / 0.50-0.70:8 / <0.50:37。指令里的「45 对 B/C」对应 `<0.70` 桶的 37 对加
`0.50-0.70` 的一部分，**与当前读数差 16 对**（ADR-0016 之后又合并/调整过文件）。

按超类型分类（实测）：

| 种类 | 对数 |
|---|---:|
| Holder / Adapter | 23 |
| 普通类（Dialog、Util、Theme） | 23 |
| Activity | 8 |
| Fragment | 7 |
| **合计** | **61** |

### 2. 两侧源集共 241 个 Java 文件，并集 180 个

`leanback` 127 + `mobile` 114 = 241，其中 61 个同名 → 并集 **180**。
「Java 文件数不变」这个预期只在**删掉两个 flavor 源集**时才成立；
如果沿用「迁入 main 再改名」，`main` 会增加 180 个文件（其中 61 对新名字 + 119 个单侧文件），
同时删掉 241 个——净 **-61**。这与指令的「不变」不同，但方向是对的（减少）。

### 3. 决定性约束：79 个 layout 在两侧同名，32 个的 id 集合不同

Android 的 `res/layout/` **不允许同名文件共存**。删掉 `mode` 维度后：

- **47 个** layout 两侧 id 集合完全相同 → 可以直接保留一份（内容差异只有样式/焦点属性）；
- **32 个** id 集合不同 → **必须改名**为 `*_tv` / `*_phone` 两份，
  否则只能二选一，而选错就是运行时 NPE（`PassDialog` 的 `positive` 就是这条）。

这 32 个 name 上的引用点：`XBinding` 238 处、`R.layout.X` 3 处、XML `@layout/X` 32 处，
合计 **273 处**。它们分布在 61 对里的 24 对类中。

### 4. 因此「改名共存」的正确范围是

**不是 45 个类改名，而是：**

| 工作 | 数量 | 说明 |
|---|---:|---|
| Java 文件迁入 main + 改名 | 180 | 61 对拆成 `*Tv`/`*Phone`，119 个单侧文件直接进 main |
| 32 个 layout 改名成两份 | 64 个文件 | `foo.xml` → `foo_tv.xml` + `foo_phone.xml` |
| 引用点更新 | 273 | 上述 32 个 name 的 binding / R.layout / @layout |
| 选择点收口 | ~24 处 | 24 对类需要 `pick(tv, phone)` 或显式工厂 |

## 决策

**接受 ADR-0016 与指令的共同前提（c4 是删 mode 的必经之路），但把执行单位从「6–8 对一批」
改成「按依赖闭包分批」，并且先做资源改名、再做 Java 改名。**

理由：资源是 Java 的编译期依赖。先改 Java 会得到「类已改名但引用的 layout 还叫旧名」的
中间态，那个状态**编译不过**（binding 类名由 layout 名派生），没有可提交的粒度。
先改资源（`foo` → `foo_tv`/`foo_phone`）可以保持两侧各自编译，只是两侧都指向新名字。

## 追加实测（同批发现的两类新阻塞，ADR 初稿未覆盖）

初稿只比对了 layout 的 **id 集合**。实际搬第一片之后撞到两类探针漏掉的阻塞：

### 5. 迁入 `main` 的类引用了仍留在 flavour 的类

`VodListHolder` / `VodRectHolder` 迁 `main` 后编译失败：
leanback 侧 `import com.fongmi.android.tv.ui.presenter.VodPresenter`，而 `presenter`
包是 leanback 独占的。探针只查了「main 是否引用它」，没查「它是否引用 flavour 里的类」。
→ 这类必须先等被引用的 flavor 类一起迁走，不能单独搬。

### 6. 同名 layout 的**根 view 类型**两侧不同，改名也解决不了

这是最关键的一条。`res/layout/foo.xml` 的根标签决定 `FooBinding.getRoot()` 的**静态返回类型**：

```
adapter_channel.xml (leanback)  <com.fongmi.android.tv.ui.custom.CustomLeftRightLayout  → setRightListener()
adapter_channel.xml (mobile)    <androidx.appcompat.widget.LinearLayoutCompat        → 无此方法
```

把两份都改名成 `adapter_channel_tv.xml` / `adapter_channel_phone.xml` 之后，
`ChannelAdapterTv` 仍然能用 `setRightListener`，编译是通的——**但前提是那份 layout 也一起改名**。
初稿把「id 相同」误当成「一份文件能服务两侧」，实测不成立：

| 类别 | 数量 |
|---|---:|
| 两侧同名 layout | 79 |
| id 集合相同 | 47 |
| id 集合相同**且**根类型相同（真能合成一份） | **37** |
| id 集合相同但根类型不同 | 10 |
| id 集合不同 | 32 |

### 7. 受这两条影响，c4 的可执行切片是 27 对

`main` 零引用 + 无 XML FQCN 引用 + 无跨 flavour import + 引用的 layout 两侧 id 与根类型都一致
——四条同时成立的只有 **27 对**（含已完成的 3 对）。其余 34 对都必须先做 layout 改名，
其中还包括 `VideoActivity`（13,246 / 11,948 行）这类巨型文件。

## 追加实测二：27 对里还要再过三道资源闸，真实可做约 4–6 对

第二片试图一次搬 5 个 Adapter（`CollectAdapter` / `ConfigAdapter` / `GroupAdapter` /
`ParseAdapter` / `SearchAdapter`），**5 个里 3 个撞资源闸，逐个回滚**。新增三类：

### 8. 引用了只在一侧存在的 layout

`ParseAdapter` 的两份都引用 `AdapterParseDarkBinding` / `AdapterParseLightBinding`，
而 `adapter_parse_dark.xml` / `adapter_parse_light.xml` **只在 mobile**。
搬进 `main` 后 leanback 变体找不到这两个 binding 类。
→ 判据必须从「两侧同名 layout 的 id/根类型」扩展到「**被引用的每个 layout 是否在两侧都存在**」。

### 9. 引用了只在一侧存在的颜色/样式资源

`GroupAdapter` 的 mobile 副本用 `R.color.selector_live_text`，该色值只在 mobile。
初稿的探针只统计了 `R.layout` / `Binding`，漏了 `R.color` / `R.drawable` / `R.dimen` / `R.string`。

### 10. 引用了只在一侧存在的 layout（`adapter_collect.xml`）

`CollectAdapter` 的 leanback 副本用 `AdapterCollectBinding`，而 `adapter_collect.xml`
**只在 mobile**。与第 8 条同源，但方向上相反（这次缺的是 leanback 侧）。

### 11. 修正后的判据与真实余量

一个 dup 对能安全「改名共存」的完整条件：

1. `main` 零引用；
2. 无 XML 以全限定类名引用；
3. 两侧副本都不 import 只存在于某侧 flavour 的类；
4. 两侧副本引用的**全部** `R.*` 资源（layout / color / drawable / dimen / string / style）
   与 binding 类，在**两侧 flavour 资源并集**里都存在；
5. 所有同名 layout 的 id 集合**与**根 view 类型一致。

按 1–5 全查，27 对里只剩 **4–6 对**能直接搬。其余都必须先做第 c4-b 步的资源改名
（把一侧独有资源也搬进 `main`，或把 layout 拆成 `*_tv`/`*_phone`）。

**这不是失败信号，是规模的正确读数**：c4 的主体工作从来不是「61 个类改名」，
而是先把 79 个同名 layout 与两侧独占资源收敛到 `main`，让两侧类可以在同一个源集里编译。

### 分批（每批都以「双变体 assemble 通过」为退出条件）

| 批 | 内容 | 前置 |
|---|---|---|
| c4-a | 47 个 id 集合相同的 layout：删 flavor 副本，保留一份到 main | 需逐对确认样式差异可合并 |
| c4-b | 32 个 id 不同的 layout 改名成 `*_tv`/`*_phone`，两侧各自引用新名 | 273 处引用 |
| c4-c | 61 对 Java 改名 + 迁 main，删两个 flavor 源集的全部 Java | c4-a/b 完成 |
| c4-d | 119 个单侧 Java 文件迁 main | 随 c4-c |

## 后果

- **正面**：c4 的规模第一次被量化。`dup_files → 0` 在技术上可达，路径明确。
- **负面**：这是本阶段最大的一块工作，**远超 6–8 对一批的预估**。
  61 对类 + 64 个 layout 文件 + 273 处引用，且每一批都必须双变体编译通过。
- **风险**：`VideoActivity` 是 13,246 / 11,948 行的两个独立实现，改名后两侧都留在
  `main`，`max_file_lines`（14,365）不受影响，但 `large_files` 名单会新增两个条目——
  这两个文件原本就在 `large_files` 里（按路径），改名后**路径变了**，
  `debt-baseline.json` 的 `large_files` 键必须同批更新，否则门禁判红。
- **门禁**：`flavor.dup_files` 在 c4 完成后归零，`debt-baseline.json` 需把
  `dup_files_max` 与 `dup_files` 列表清空（只减不增规则允许）。

## 什么情况下应推翻本 ADR

1. 47 个「id 相同」的 layout 实测存在无法合并的样式语义（如 TV 焦点态与手机触摸态
   必须同时存在）——那时它们也要进 `*_tv`/`*_phone` 分支，资源工作从 32 涨到 79；
2. c4-c 实测发现 `VideoActivity` 这类大文件改名后触发了 `large_files` 之外的其它门禁
   （如 `max_direct_classes` 从 `player/exo` 的 90 变成 `ui/activity` 更大），
   需要重新评估是否应该先做别的收敛。
