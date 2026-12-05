# ADR-0035：`:theme` 抽出的阻断是 79 处 app `R`，不是出边

- **状态**：已定稿
- **日期**：2026-12-01
- **批次**：T8-24（§6 第 7 行未完成的 `theme` 一半）
- **相关**：ADR-0020（删 mode 维度）、ADR-0031/0033（`:update`/`:gitcloud` 的 `:core` 契约手法）

> 状态说明：评估结论：本批不施工。

## Context

§6 第 7 行把 `theme`（5,571 行 / 29 文件）列入候选，并预判「需要先去环」。
本批实测其真实依赖，判断这个预判对不对。

## 实测一：出边只有 5 条，比预想的干净得多

```
theme → setting   4 处   Setting.getThemeMode() ×2、Setting.getWallColor()、
                          SettingSource.current().getInt(SettingKeys.THEME_COLOR)
theme → device    1 处   DeviceModePolicy.current().isTv()
theme → core      1 处   AppContext
theme → R         79 处  app R（见下）
```

**出边几乎全部集中在 `ThemeController` 一个文件里**（`ThemeProfileStore` 另有 2 处
`SettingSource`/`SettingKeys`）。按 ADR-0031/0033 已验证的手法，这 5 条可以反转：

- `Setting.getThemeMode()` / `getWallColor()` → 走已有的 `SettingSource` 接口
  （`SettingKeys.THEME_COLOR` 已经是这个路子）；
- `DeviceModePolicy` → `:core` 里已有，`:theme` 可以直接依赖 `:device`；
- `AppContext` → 已在 `:core`。

**预判「需要先去环」是错的：没有回边要断。**

## 实测二：真正的阻断是 79 处 app `R`

```
app R 引用按类型：string 52 / color 22 / dimen 3 / attr 2 / drawable 1
去重后唯一资源 id：71 个（string 48 / color 20 / drawable 1 / attr 1 / dimen 1）

按文件分布：
  ThemePreviewView.java        36
  ThemeController.java         21
  ThemePresets.java             9
  ThemeColorPickerDialog.java   7
  ThemeBinder.java              6
  UpdateVersionRowTheme.java    1
```

### 资源定义位置：70/71 都在 `app/src/main/res/values/`

这是好消息——没有散落在几十个 `values-*` qualifier 目录里。

### 但 21 个资源同时被 theme 之外的代码使用

| 资源 | 外部引用数 | 典型使用方 |
|---|---:|---|
| `webhtv_color_primary` | 22 | `LabActivity.java`、`dialog_card_stroke.xml` |
| `webhtv_color_on_surface_variant` | 21 | `dialog_checkbox_tint.xml` 等 |
| `webhtv_color_on_surface` | 14 | `tmdb_action_button_text.xml` 等 |
| `webhtv_color_primary_container` | 13 | `dialog_outlined_button_bg.xml` 等 |
| `webhtv_color_on_primary` | 11 | `dialog_primary_button_text.xml` 等 |
| `tv_item_focus_ring` | 9 | `VideoActivityTv.java`、`TmdbHeaderView.java` |
| `webhtv_color_on_primary_container` | 7 | `dialog_card_action_text.xml` 等 |
| `webhtv_color_outline` | 7 | `dialog_outlined_button_stroke.xml` 等 |
| `webhtv_color_on_secondary_container` | 6 | `dialog_tonal_button_text.xml` 等 |
| …另 12 个 | 1–3 | — |

`webhtv_color_*` 是**主题调色板的公共 token**，被全仓的 dialog/layout/selector 消费。
它们不是「theme 包的私有资源」，而是「theme 包产出的、别人用的调色板」。

## Decision

**本批不施工。** 理由：

1. 抽 `:theme` 需要把 71 个资源迁进 `theme/src/main/res/values/`，
   然后把 21 个公共 token 的**全部外部使用方**改成 `com.fongmi.android.tv.theme.R.*`
   ——涉及 `app/src/main/res/` 下的数十个 xml 与至少 2 个 java 文件。
2. 更麻烦的是**循环**：`theme.R` 里的 `webhtv_color_primary` 本身是
   `<color name="webhtv_color_primary">?attr/colorPrimary</color>` 这类**引用主题属性**的
   间接色。迁进 library 后，属性的解析顺序与作用域都要重新验证——这是会**改变
   运行期配色**的风险，不是「搬家」。
3. 与 ADR-0028 记录的第一轮教训一致：**R 与 databinding 只存在于定义它们的模块里**，
   跨模块搬运资源会让 `app.R` 分裂，中间态不可编译。

### 与 `gitcloud` / `update` 的差异

| 模块 | 出边 | R 依赖 | 能否单批抽 |
|---|---|---:|---|
| `:update` | 3 条，能力调用 | **0** | ✅ 可以（ADR-0031） |
| `:gitcloud` | 3 条，能力调用 | **0** | ✅ 可以（ADR-0033） |
| `:theme` | 5 条，能力调用 | **79 处 / 71 个资源** | ❌ 需要资源迁移专项 |

**判据很清晰：`R` 依赖为 0 的模块可以单批抽；有 R 依赖的不能。**

## 下一刀应该怎么切（若继续）

若坚持要抽 `:theme`，正确顺序是**两步，不是一个批次**：

1. **第一步：把 21 个公共 token 从 `values/` 里分离语义**。当前它们既是「theme 的输出」
   又是「全仓的输入」。应先确立 `:theme` 作为**调色板提供者**的契约
   （例如 `ThemeTokens` 常量 + 运行时解析），让消费方不再直接引用 `R.color.*`。
   这一步本身是主方案 §4.5 的工作量。
2. **第二步：把 theme 私有的 50 个资源 + 29 个类整体迁进 `:theme`**，
   公共 token 留在 `app` 并保持 `?attr/` 引用。

## Consequences

- §6 第 7 行的 `theme` 一半**不产出代码改动**。这是评估结论。
- `java_lines` 净变化 **0**。
- 明确了后续所有模块抽取的**判据**：先数 `R` 依赖，而不是先数出边。
  `T7-0 §4.2` 的「出边最少 → 最多」排序漏掉了这个维度——
  `theme` 出边只有 5 条却因为 79 处 R 而不可抽，比出边更多的包可能反而更可抽。
- 剩余候选（`ai` 739 行 / `theme` 5,571 行）的阻断都已具名记录，
  `app` 内可单批抽出的叶子模块**已经抽完**。

## 验证

```
find app/src/main/java/com/fongmi/android/tv/theme -name '*.java' | wc -l   # 29
grep -rh '^import com.fongmi' app/src/main/java/com/fongmi/android/tv/theme | sed ... | uniq -c
#   setting 4 / device 1 / core 1
# app R: 79 refs / 71 unique ids / 70 defined in app/src/main/res/values/
# 21 of them also referenced outside theme (webhtv_color_primary 22 refs, ...)
bash scripts/arch/guard.sh      # 绿（未改代码）
bash scripts/arch/test-gate.sh  # 6624 / 23 / 3 / 6598
```
