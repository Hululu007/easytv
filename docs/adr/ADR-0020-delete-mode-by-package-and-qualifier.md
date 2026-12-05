# ADR-0020：删 `mode` 维度的可行路径——Java 包级共存 + 资源限定符，不做类改名

- **状态**：已定稿
- **日期**：2026-11-28
- **批次**：T6-4.6-c6（删除 `mode` 维度）
- **相关**：ADR-0016、ADR-0018、ADR-0019

## 背景

c4 的前两批（`ADR-0018`/`ADR-0019`）已证实：按「逐对改名共存」推进 c4 到 `dup_files = 0`
需要处理 53 个同名类、164 个同名资源、以及 `VideoActivity` 这类 1.3 万行的巨型分叉。
这条路在批次纪律下不可分批完成。

本轮做了一次之前没做过的整体测量，结论改变了问题本身的形状。

## 关键测量

### 1. 两侧 Java 之间**零**交叉 import

```
leanback files importing mobile-only classes: 0
mobile files importing leanback-only classes: 0
```

两侧源集是**完全解耦**的两套代码：239 个文件（leanback 119 + mobile 106 + 14 已在 main），
没有任何一方依赖另一方的类。这条之前没测，是因为探针一直在查「迁入 main 后会不会
缺依赖」，而不是「两侧本来就互不依赖」。

### 2. 资源冲突的真实分布

| 类型 | 两侧同名 | leanback 独占 | mobile 独占 |
|---|---:|---:|---:|
| drawable | **76** | 80 | 71 |
| layout | **79** | 39 | 42 |
| color | 7 | 10 | 16 |
| menu | 0 | 0 | 7 |
| anim / mipmap | 0 | 1 / 1 | 0 |
| values | 2 | 0 | 2 |
| **合计** | **164** | 131 | 138 |

与 `main` 三方同名的只有 6 个（`selector_stroke`、`ic_action_choose`、`ic_action_refresh`、
`activity_following`、`strings`、`styles`）。

## 决策

**不做类改名。删 `mode` 维度后，让两侧代码在 `main` 里以「不同包路径」共存，
资源用 Android 原生限定符分流。**

具体三条：

### ① Java：按包路径隔离，不合并、不改名

两侧 239 个文件直接迁入 `main`，但**保留各自原有的包名差异**——实测它们的同名类
（53 对）之所以同名，是因为都叫 `com.fongmi.android.tv.ui.activity.VideoActivity`，
这在同一个源集里必然冲突。

因此改用**子包隔离**：

```
app/src/main/java/com/fongmi/android/tv/tv/...      // 原 leanback 的 119 个文件
app/src/main/java/com/fongmi/android/tv/phone/...   // 原 mobile 的 106 个文件
```

这需要一次全量 import 重写（`com.fongmi.android.tv.ui.activity.VideoActivity`
→ `com.fongmi.android.tv.tv.ui.activity.VideoActivity`），但**不需要改任何类体**。
入口按 `DeviceModePolicy` 分派（c1 已就绪）。

### ② 资源：`-television` / `-notouch` 限定符 + 名字前缀

- **79 个同名 layout**：mobile 版留 `res/layout/`，leanback 版进 `res/layout-television/`。
  已实测这条路径对 binding 有效（同 id 集合 → 生成字段相同 → 同一份 Java 可用）。
- **76 个同名 drawable**：同样用 `-television`（drawable 支持 uiMode 限定符）。
- **131 + 138 个独占资源**：名字不冲突的直接进 `main/res/`；与 `main` 已有名字冲突的
  只有 6 个，逐个加前缀解决。

### ③ 为什么这比改名共存省

| 方案 | Java 改动 | 资源改动 | 引用点改动 |
|---|---:|---:|---:|
| 逐对改名共存（ADR-0018/0019） | 53 对类改名 + 全部调用点 | 32 个 layout 拆名 | **273 + 全部 binding** |
| 包级共存 + 限定符（本 ADR） | 0 处类体，只重写 import | 164 个资源移动 | **0 处 `R.*` 与 binding 引用** |

`R.*` 与 binding 引用的名字**完全不变**，这是本方案最大的收益：
所有源码文本断言（218 个 `*SourceTest`、1,537 个用例）都不需要改路径。

## 后果

- **正面**：删 `mode` 维度不再依赖「c4 逐对收敛完成」。c4 的 53 对类可以留在原地
  （甚至不再需要推进），`dup_files` 在删掉两个 flavor 源集后自然归零。
- **负面**：包路径会带上 `tv` / `phone` 两层，与现有 `com.fongmi.android.tv.*` 形成
  `tv.tv` / `tv.phone` 的别扭嵌套。替代方案是用 `feature.tv` / `feature.phone`，
  代价是同样要全量重写 import。
- **门禁影响**：`max_direct_classes` 会重新分布（`ui/dialog` 原本 160 个直接类，
  拆进两个包后各约 80），不会恶化；`large_files` 的路径键需要全量更新。
- **未解决**：这次迁移的 import 重写量约 239 个文件 × 平均 8 个 import ≈ 2,000 处，
  且必须一次性完成（中间态无法编译）。

## 什么情况下应推翻本 ADR

1. 实测 `-television` 对 76 个 drawable 中的多数不适用（例如它们被 `@drawable/x`
  在另一份 drawable 里引用，而那种引用不带限定符）——那时需要重新评估；
2. 用户认为包路径嵌套不可接受；
3. 发现两侧 Java 之间存在**间接**耦合（通过反射、资源名约定或 `Class.forName`），
   本 ADR 的「零交叉 import」结论就不足以支撑隔离。
