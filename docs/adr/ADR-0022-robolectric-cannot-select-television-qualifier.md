# ADR-0022：Robolectric 无法覆盖 `-television` 限定符资源

- **状态**：已决定（限制记录）
- **日期**：2026-11-29
- **批次**：T6-4.6-c6 收尾 · 批次 1b
- **相关**：ADR-0020（删 mode 维度时采用资源限定符）、ADR-0021（基线重冻）

> **编号说明**：收尾指令把「单包化后的测试基线重建」记为 ADR-0020，该编号已被
> `delete-mode-by-package-and-qualifier` 占用。本份限制记录先用 0022，
> 测试基线重建顺延为 ADR-0023。

## Context

c6 删除 `mode` 维度时，TV / 触屏的**资源**差异改为依靠 `-television` 限定符表达
（ADR-0020）：`layout-television/`、`values-television/`、`drawable-television/` 等
共 9 个目录、103 个文件。运行期 Android 按 `Configuration.uiMode &
UI_MODE_TYPE_MASK == UI_MODE_TYPE_TELEVISION` 选择它们，与 `DeviceModePolicy` 读的是
同一个信号，因此**产品侧行为正确**。

测试侧不行。收尾工作里 75 条 `InflateException` 全部指向这里，需要判定三条备选路径。
本 ADR 记录实测结果，因为指令要求「不行的方案必须在 ADR 里写明哪部分 UI 从此没有
inflate 覆盖」。

## 实测

### 1. Robolectric 完全不加载 `-television` 资源

探针（`TvQualifierProbeTest`，已删除）在 Robolectric 4.16 下直接查资源表：

```
PROBE resolveAttr ok=false value=n/a
PROBE style VideoActionButton id=0
```

`getIdentifier("VideoActionButton", "style", ...)` 返回 **0**——该样式只定义在
`values-television/styles.xml`，非 television 配置下的资源表里根本没有这个条目。
`?attr/webhtvColorOnWallpaper` 同样解析失败（`ok=false`），而它定义在
`values/webhtv_styles.xml` 的 `Theme.WebHTV` 里、由 `values-television/styles.xml`
的 `Theme.Base` 继承——链路在 base 主题处就断了。

### 2. 运行期改 `Configuration.uiMode` 无效

在同一探针里显式设置：

```java
config.uiMode = (config.uiMode & ~UI_MODE_TYPE_MASK) | UI_MODE_TYPE_TELEVISION;
resources.updateConfiguration(config, null);
```

之后 `getIdentifier("VideoActionButton","style")` 仍然返回 **0**。原因是 Robolectric
的资源表在测试启动时按 `@Config(qualifiers=...)` 一次性编译成 `RoutingMode.DEFAULT`
的骨架，运行期改 `Configuration` 只影响 `Resources` 的属性读值，不会让它重新选择
带 `-television` 的资源目录。

### 3. `@Config(qualifiers = "...-television")` 被解析器拒绝

此前已确认：`org.robolectric.res.Qualifiers.parse` 的白名单里没有 `television`
维度，`"w1280dp-h720dp-mdpi+television"` 与 `"...-television"` 两种写法都抛异常。
Robolectric 4.16 未支持 `UI_MODE_TYPE_TELEVISION` 作为限定符字符串。

### 4. 换限定符会改变真机行为

指令的备选方案 1 是「把 `-television` 换成 `-notouch` / `-sw600dp` / `-land`」。
逐项核对：

| 候选 | 会命中谁 | 结论 |
|---|---|---|
| `-notouch` | 所有无触摸屏的设备（含电视盒子、部分车机） | 与 `UI_MODE_TYPE_TELEVISION` **不等价**：一台带触摸屏的电视不会命中，一台无触摸的平板会命中 |
| `-sw600dp` | 所有 ≥600dp 的设备（含平板） | 平板会拿到电视布局，**宿主回归** |
| `-land` | 所有横屏设备（含手机横屏） | 手机横屏拿到电视布局，**宿主回归** |

`-television` 是唯一精确表达「电视设备」的限定符，换成任何一个都会同时误伤平板或
手机横屏。这不是测试适配问题，是**产品行为回归**，违反「零行为变化」纪律。

## Decision

**接受限制，不换限定符。** 具体取舍：

1. `-television` 资源目录保持不变。产品侧选择逻辑正确，不动。
2. **受影响的测试范围**：56 条 `InflateException`，分布在 5 个类：

   | 测试类 | 条数 | 被 inflate 的布局 | 是否有 inflate 覆盖 |
   |---|---:|---|---|
   | `VideoDanmakuOwnershipTest` | 36 | `activity_video_tv.xml`（经 `ActivityVideoTvBinding`） | **无** |
   | `TvSeekOwnershipIntegrationTest` | 14 | `view_control_seek` 家族 | **无** |
   | `PluginRowRenderTest` | 4 | `activity_detail_tv.xml` 等 | **无** |
   | `OriginPostMergeRegressionTest` | 1 | `activity_video_tv.xml` | **无** |
   | `TvAppSurfaceFocusRingDeviceTest` | 1 | 详情/播放宿主 | **无** |

   这些测试**不是**在测 inflate 本身，而是在测弹幕归属、进度归属、插件行挂载等
   运行期行为；inflate 只是它们的 setup。因此失去的是这些行为在 TV 布局上的验证，
   而不是布局本身的验证。
3. **不登记 `known_failures`**。指令明令禁止，且这些失败是环境限制而非产品缺陷。
   它们保持在红状态，作为「TV 布局在 Robolectric 下无法验证」的持续可见信号。
4. **不删测试**。删掉等于把 56 条真实行为覆盖换成假绿。

## Alternatives

- **换 `-notouch` / `-sw600dp` / `-land`**：否决，见实测 4，会改变真机资源选择。
- **改测试用 `Theme_MaterialComponents_DayNight_NoActionBar` 硬设主题**：试过，
  仍抛 `You must supply a layout_width attribute`——因为缺的是 `values-television/`
  里 `VideoActionButton` 等样式提供的 `layout_width`，与主题无关。
- **把缺失样式补进 `values/`**：试过，`VideoActionButton` / `ControlSheetButton` /
  `ControlSheetTitle` 三个补进 `values/styles.xml` 后仍失败（56 → 56），且使
  `totals.java_lines` 超出门禁 262 行。根因是整棵 `values-television/` 资源树，
  不是三个样式。
- **让测试断言 `DeviceModePolicy` 的选择结果而不 inflate**（指令方案 2）：只能验证
  「运行期会选 TV 分支」，验证不了 inflate 出来的 View 树。对这 56 条测的行为
  （弹幕归属、seek 归属）没有任何替代覆盖，属于把覆盖换成占位断言。
- **升级 Robolectric 到支持 `television` 限定符的版本**：需核实是否存在该版本。
  本任务范围内不宜升级测试框架（会牵动整棵测试树的兼容性），留作后续独立任务。

## Consequences

- **TV 专属布局在单元测试里没有 inflate 覆盖**，包括 `activity_video_tv.xml`、
  `activity_detail_tv.xml`、`view_control_seek` 家族、`view_widget_vod_tv.xml`。
  这些布局的可见性验证只能靠真机/模拟器（`android-emulator` 插件或手工）。
- 这 56 条测试持续红。它们不会进入 `known_failures`，因此 `test-gate` 在
  c6 收尾阶段不可能变绿——除非这些布局被重构为不依赖 `-television` 样式，
  或 Robolectric 支持该限定符。
- 记录一条**待办**：核实 Robolectric 是否有支持 `UI_MODE_TYPE_TELEVISION` 限定符的
  版本；若有，升级可一次性恢复这 56 条覆盖。

## Rollback

本 ADR 不改任何代码，仅记录限制。回滚无意义；若后续找到可行方案，新建 ADR 取代本份。

## 验证

```
python -I scripts/arch/triage_failures.py    # 56 条 Inflate，根因全部为 layout_width
```
