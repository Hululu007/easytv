# ADR-0041：`:theme` 的 `app R` 解耦 —— 三方案对比后**放弃抽取**

- **状态**：已放弃
- **日期**：2026-12-01
- **批次**：T9-5（批次 7）
- **相关**：ADR-0035（首次记录 `app R` 阻断）、ADR-0040（`:tts` 抽取，对照组）、`T9-summary` §七

> 状态说明：裁决：放弃 `:theme` 的 `app R` 解耦抽取。

## Context

批次 7 的任务是「`:theme` 的 `app R` 解耦（79 处）——先出 ADR 定方案
（资源下沉 / R 转发 / 改注解），再动」。指令同时写明：

> `:theme` 的 R 解耦如果方案不明确，**允许放弃**：11 个模块已经接近「≥12」，
> 硬抽一个 5,571 行的模块、只为了多一个数字，不如把它记进 ADR 说明放弃理由。

ADR-0035 只记了一句「`:theme` 的抽取阻断是 79 处 app R」，没有量化构成。
本 ADR 先把规模测准，再逐一评估三个方案。

## 一、实测：真实规模比 79 处更复杂

### 1.1 「79 处 / 127 处 / 80 处」三个数字的辨析

`git grep -o "\bR\.\w\+\.\w\+"` 会把 **`android.R.attr.*`** 也算进来，
而 `android.R` 是 Android 框架属性，与 `app R` 无关。按 import 精确区分后：

| 口径 | 次数 | 说明 |
|---|---:|---|
| `R.*` 字面（含 `android.R`） | **127** | 未区分的粗口径 |
| **`android.R.*`**（框架，**不是** app R） | **42** | `state_focused` / `state_enabled` / `state_pressed` 等状态机属性 |
| **`R.*`（app 自有，需解耦）** | **80** | 本 ADR 要处理的真实规模（ADR-0035 记的「79 处」与此相符） |
| 唯一 app 资源数 | **71** | 80 次引用里 9 次重复 |

`android.R.attr.state_*` 那 42 处**不需要任何解耦**——它们本来就来自框架。

### 1.2 80 次 app R 引用的分布

| 文件 | 引用次数 | 有 `import com.fongmi.android.tv.R;` |
|---|---:|---|
| `ThemePreviewView.java` | 36 | ✅ |
| `ThemeController.java` | 21 | ✅ |
| `ThemePresets.java` | 9 | ✅ |
| `ThemeColorPickerDialog.java` | 7 | ✅ |
| `ThemeBinder.java` | 6 | ✅ |
| `UpdateVersionRowTheme.java` | 1 | ✅ |
| **合计** | **80** | 6 / 29 个文件 |

**只有 6 个文件（29 个中的 21%）触碰 app R**，其余 23 个文件零 R 引用。

### 1.3 71 个唯一资源的构成

| 类型 | 唯一数 | 具体内容 |
|---|---:|---|
| `string` | **48** | 全部 `theme_editor_*`（编辑器标签、预设名、槽位名） |
| `color` | **20** | 全部 `webhtv_color_*`（设计令牌色）+ `tv_item_focus_ring` |
| `attr` | **1** | `tvFocusRing`（本应用自定义 attr） |
| `dimen` | **1** | `webhtv_focus_ring_width` |
| `drawable` | **1** | `selector_item` |

### 1.4 决定性的共享度测量

| 资源 | 被 theme 外 Java 引用 | 被 XML 引用 |
|---|---:|---:|
| `webhtv_color_primary` | 2 个文件 | **26 个 XML** |
| `selector_item` | 1 个文件 | **23 个 XML** |
| `tv_item_focus_ring` | 5 个文件 | **6 个 XML** |
| `theme_editor_slot_primary` | 1 个文件 | — |
| `webhtv_color_surface` | 1 个文件 | — |

**这些资源是 app 全局的设计令牌与选择器，不是 theme 包的私有资产。**
`webhtv_tokens.xml` / `attrs.xml` / `colors.xml` / `styles.xml` 是它们的定义处，
而 `values-television/styles.xml` 里还引用 `?attr/tvFocusRing`。

### 1.5 其余出边

```
theme -> core.AppContext       1 处
theme -> device.DeviceModePolicy  1 处
theme -> setting.Setting       3 处（getThemeMode ×2、getWallColor ×1）
theme -> setting.SettingSource 2 处（getInt(THEME_COLOR)）
theme -> setting.SettingKeys   2 处
```

databinding / ViewBinding：**0**。
被引用面：`ui` 97 处 + `lab` 9 + 其余 7 个包各 1 处。

## 二、三个方案的实测评估

### 方案 A：资源下沉（把 71 个资源搬进 `:theme` 模块的 `res/`）

**否决。三条独立理由：**

1. **资源被 app 全局共享。** `webhtv_color_primary` 被 26 个 XML 引用、
   `selector_item` 被 23 个 XML 引用。搬进 `:theme` 后，app 侧那 49 处 XML
   必须改成跨模块引用——而 XML 里引用另一模块的资源需要 `@theme:color/...`
   形式，**49 处 XML 全部要改**，且 `values-television/styles.xml` 里的
   `?attr/tvFocusRing` 需要重新解析。
2. **`webhtv_color_*` 是设计令牌，不是 theme 私有。** 它们的定义在
   `values/webhtv_tokens.xml` 与 `values-night/webhtv_tokens.xml`，
   被 `lab`（`lab_colors.xml`）、播放器、设置页共同消费。
   把令牌下沉到 theme 等于**反转设计层级**：theme 应该是令牌的消费者，不是所有者。
3. **48 个 `string` 是编辑器 UI 文案**，下沉后 `values-zh-rCN` / `values-zh-rTW`
   两份翻译也要跟着搬，翻译维护点从 1 处变 2 处。

**成本**：49+ 处 XML 改动 + 令牌所有权反转 + 3 套 values 目录搬迁。
**收益**：`main_java_lines` −5,570（但只有 6 个文件的 R 引用真正被解决）。

### 方案 B：R 转发（在 `:theme` 里放一个 `R` 门面，转发到 app 的 R）

**否决。这是最坏的一个方案，会制造结构性死锁。**

1. **`:theme` 无法「转发」一个它编译期拿不到的 R。** `app` 的 `R` 类在
   `:app` 模块里生成；`:theme` 是 `:app` 的上游依赖，**编译顺序上根本看不到它**。
   要让它看到，只有两条路：
   - `:theme` 依赖 `:app` → **循环依赖**，Gradle 直接拒绝；
   - 把 `R` 的定义挪到 `:core` → 那等于把全部资源下沉到 `:core`，
     比方案 A 的代价还大，且 `:core` 会变成资源垃圾桶。
2. **就算能转发，它也不减任何行。** 门面文件本身是新增代码，
   6 个文件的 `R.xxx` 变成 `ThemeR.xxx`，行数持平，还多一层间接。

**成本**：循环依赖（不可行）或全量资源下沉（比 A 更大）。
**收益**：0 行。

### 方案 C：改注解（用 `@ColorRes` / `@StringRes` 常量替代 `R.xxx`）

**否决。它解决的不是同一个问题。**

1. **注解只是 lint 提示，不是值。** `@StringRes int id` 仍然是 `int`，
   值从哪来？还是得从 `R` 拿。这与方案 B 的困境相同：`:theme` 编译期没有 `R`。
2. **`ThemeColorIndex` 的 `color` 引用是运行时查表**（把 `R.color.webhtv_color_primary`
   的 ARGB 值读出来做对比度计算）。改成注解常量必须**硬编码色值**，
   而色值有 light/dark 两套（`values` / `values-night`），硬编码等于
   放弃主题切换——这是行为改变，不是解耦。
3. **`?attr/tvFocusRing` 是主题属性引用**，只能在资源系统里解析，
   注解常量无法表达。

**成本**：把 20 个动态色值硬编码 → **破坏 day/night 切换**。
**收益**：负（引入行为缺陷）。

## 三、裁决：**放弃抽取 `:theme`**

| 方案 | 可行性 | 成本 | `main_java_lines` 收益 | 裁决 |
|---|---|---|---:|---|
| A 资源下沉 | 技术上可行 | 49+ XML + 令牌所有权反转 + 3 套 values | −5,570 | ❌ 否决 |
| B R 转发 | **不可行**（循环依赖） | 循环依赖或全量下沉 | 0 | ❌ 否决 |
| C 改注解 | 技术上不可行（无值来源） | 破坏 day/night | 负 | ❌ 否决 |

**放弃理由（一句话）**：`:theme` 的 71 个资源是 **app 全局设计令牌**，
被 49+ 处 XML 与 7 个包共享；把它抽成模块要求先反转「theme 消费令牌」
这一设计层级，代价远超它换来的 −5,570 行，而指令 §7 已明示允许放弃。

### 放弃后 `:theme` 的处置

- **保持现状**：`theme` 留在 `app` 桶内，`main_java_lines` 不含它的 −5,570。
- **`theme` 的行数护栏继续生效**：`large_files` 里 `theme` 相关大文件**只减不增**。
- **`settings.gradle` 保持 12 个模块**（`:tts` 已达标，指令 §7 的「≥12」已满足）。
- **将来若重启**：前置条件是先把 `webhtv_tokens.xml` 提升为独立 `:design-tokens` 模块
  （让 `theme` / `lab` / `player` 都依赖它），再由 `:theme` 依赖 `:design-tokens`。
  那是另一项工程，不在阶段 5。

## Alternatives

- **A′：只下沉 6 个文件里 app R 引用最少的那个（`UpdateVersionRowTheme`，1 处）。**
  否决：1 处引用换不到任何模块边界，纯粹是噪音。
- **B′：把 `theme` 拆成两个包——`theme/tokens`（无 R）与 `theme/ui`（有 R），
  只抽前者。** 这是唯一技术上有意义的变体。但实测 `theme` 的 23 个零 R 文件
  与 6 个有 R 文件深度交织（`ThemeController` 同时用 `SettingSource` 与 `R.color`），
  拆包会制造新的 `ui -> tokens` 与 `tokens -> ui` 双向边。
  **且拆包不改总行数**（ADR-0039 已实测「搬走 ≠ 减行」）。

## Consequences

- **批次 7 记为「评估后放弃」**，不是「跳过」。三方案各有实测否决依据。
- `:theme` 的 5,570 行**不计入** `main_java_lines` 的回收预算。
  `T9-summary` §八列的两条路线（继续抽模块 / 状态对象化）不受影响。
- ADR-0035 的「79 处阻断」被本 ADR 修正为 **80 处 app R + 42 处 android.R**，
  且补上了「只有 6/29 个文件触碰 R」与「资源被 app 全局共享」这两个此前未知的事实。
- 若将来有人再次提出抽 `:theme`，必须先回答：**`webhtv_color_*` 这 20 个设计令牌
  的所有权归谁？** 答不出就不该开工。

## Rollback

本文只记录评估与裁决，不改任何代码、资源、依赖或门禁数字。无需回滚。

## 验证

```bash
# 精确区分 app R 与 android.R（本 ADR 的核心测量）
python -I scripts/arch/theme-app-r.py
# files scanned:                    29
# android.R.* (framework, excluded): 42
# app R.* (needs decoupling):        80
# unique app resources: attr 1 / color 20 / dimen 1 / drawable 1 / string 48 = 71
# 只有 6 / 29 个文件 import com.fongmi.android.tv.R

# 资源共享度
git grep -l "R\.\w*\.webhtv_color_primary\b" -- 'app/src/main/java' | grep -v /theme/ | wc -l   # 2
grep -rl "@color/webhtv_color_primary" app/src/main/res | wc -l                                   # 26
grep -rl "@drawable/selector_item" app/src/main/res | wc -l                                       # 23

bash scripts/arch/guard.sh    # 本批不改代码，GUARD OK 且指标逐位不变
```

`scripts/arch/theme-app-r.py` 是本 ADR 新增的可复现工具：它按
「`R` 前面没有 `android.` / `androidx.` 前缀」区分 app 自有资源与框架属性，
并逐文件标注是否有 `import com.fongmi.android.tv.R;`（没有该 import 的
裸 `R.` 需人工核实，不能静默计入）。
