# ADR-0082：样式资源在 base 配置缺失导致手机形态布局膨胀崩溃

- **状态**：已定稿
- **日期**：2026-12-05
- **批次**：T13-3-style-base-parity
- **相关**：ADR-0081（同批次发现的 ExtraTranslation 同源缺陷）、ADR-0020（删除 mode 维度）

## Context

手机（Redmi Note 12 Turbo / Android 13）点进任意详情页，应用崩溃并跳到
`CrashActivity`，日志（从崩溃页给出的 `http://<device>:9978/debug/logs` 取得）：

```
E AndroidRuntime: FATAL EXCEPTION: main
E AndroidRuntime: Process: com.hjdhnx.android.easytv, PID: 10587
E AndroidRuntime: java.lang.RuntimeException: Unable to start activity
    ComponentInfo{com.hjdhnx.android.easytv/com.fongmi.android.tv.ui.activity.VideoActivityPhone}:
    android.view.InflateException: Binary XML file line #410 in ...:layout/activity_video_phone
E AndroidRuntime: Caused by: java.lang.UnsupportedOperationException:
    Binary XML file line #410: You must supply a layout_width attribute.
E AndroidRuntime:   at android.content.res.TypedArray.getLayoutDimension
E AndroidRuntime:   at android.view.ViewGroup$LayoutParams.setBaseAttributes
E AndroidRuntime:   at android.view.ViewGroup$MarginLayoutParams.<init>
E AndroidRuntime:   at android.widget.LinearLayout$LayoutParams.<init>
E AndroidRuntime:   at androidx.appcompat.widget.LinearLayoutCompat.generateLayoutParams
E AndroidRuntime:   at android.view.LayoutInflater.rInflate
E AndroidRuntime:   at android.view.LayoutInflater.parseInclude
E AndroidRuntime:   at com.fongmi.android.tv.databinding.ActivityVideoPhoneBinding.inflate
E AndroidRuntime:   at com.fongmi.android.tv.ui.activity.VideoActivityPhone.getBinding
E AndroidRuntime:   at com.fongmi.android.tv.ui.base.BaseActivity.onCreate
```

### 根因

`activity_video_phone.xml:410` 附近是一排音频操作按钮：

```xml
<com.google.android.material.textview.MaterialTextView
    android:id="@+id/audioCastAction"
    style="@style/VideoActionButton"
    android:layout_marginEnd="4dp"
    android:text="@string/play_cast"
    app:drawableTopCompat="@drawable/ic_control_cast_shadow" />
```

**没有写 `android:layout_width` / `android:layout_height`**，靠 style 提供。
而 `VideoActionButton` 当时**只定义在 `app/src/main/res/values-television/styles.xml`**。
手机走默认配置，解析不到这个 style，于是自身无尺寸 → 父容器 `LinearLayoutCompat`
生成 `LayoutParams` 时抛 `UnsupportedOperationException`。

同一根因下还有 3 个 style，全部只在 `values-television` 定义：

| style | 受影响节点数（都在 `LinearLayout*` 父容器下且自身不写尺寸） | 典型位置 |
|---|---:|---|
| `ControlSheetButton` | 101 | `dialog_control_phone.xml`、`adapter_live_phone.xml` |
| `VideoActionButton` | 50 | `activity_video_phone.xml`（音频操作按钮行） |
| `ControlSheetTitle` | 24 | 各 `dialog_control_*.xml` 标题 |
| `Widget.WebHTV.TvGroupHeader` | 4 | `activity_setting.xml:15` |
| **合计** | **179** | |

另外 `Control` style 在 base 里存在但**只有 3 项**（`clickable`/`focusable`/`textColor`），
缺两个尺寸；television 版有。它被 145 个节点引用，是同一类问题的第 5 处。

### 为什么这么久没被发现

1. **c6 单包化（ADR-0020）把 leanback/mobile 两个源集合并成 `main`**，
   `values-television` 从「电视 flavor 的专用资源」变成了「运行期按 UI mode 选择的
   限定符目录」。合并时这些 style 只留在了 television 一侧，base 没补。
2. **`-PfastRelease=true` 跳过 lint 与 R8**（`app/build.gradle:151-153`），
   而完整 R8 构建直到 ADR-0081 才第一次跑通。lint 的
   `MissingDefaultResource` 只认「同名的 layout/values 文件」，不检查
   「layout 引用的 style 是否存在于默认 values」——这类缺失在编译期完全静默。
3. **布局膨胀只在真机运行期发生**。JVM 单测（Robolectric）不 inflate
   `VideoActivityPhone` 的真实布局，`guard.sh` 与 `test-gate` 全绿。
4. 电视设备（`television` 配置）解析得到完整 style，**只在手机上崩**——
   而手机形态在这次发版验收之前从未被真机验证过（见 ADR-0081 Context）。

## Decision

1. **把所有只在 `values-television` 定义的、被 base 布局引用的 style 补进
   `app/src/main/res/values/styles.xml`**，值与 television 版保持一致：

   | style | 补充内容 |
   |---|---|
   | `Control` | 追加 `layout_width=wrap_content`、`layout_height=wrap_content` |
   | `ControlSheetTitle` | 整份定义（原仅 television 有） |
   | `ControlSheetButton` | 整份定义 |
   | `VideoActionButton` | 整份定义 |
   | `Widget.WebHTV.TvGroupHeader` | 整份定义 |

   `values-television/styles.xml` 的同名定义**保持不动**，继续覆盖（它还带
   电视专有的 `focusableInTouchMode`、`nextFocusDown`、`selector_chip` 背景等）。

2. **不在各布局里逐个补 `layout_width`**。179 个节点逐个改是 179 处噪声，
   而且下次新增同类按钮还会漏；补 style 是 1 处根因修复。

3. **不删 `values-television` 的副本**。两形态度量应一致但电视需要额外的焦点
   行为；删掉 television 版会让电视端失去 `nextFocusDown` 等遥控器导航配置。

## Alternatives

- **A：给 179 个布局节点逐个写 `android:layout_width="0dp"`。** 否决。
  改动 179 处、跨十几个文件，且每个节点的正确值可能不同（`0dp` 配 weight、
  `wrap_content`、`48dp`…）。补 style 让所有节点继续共享同一组语义。

- **B：删掉 `values-television` 的副本，只保留 base。** 否决。
  television 版含 `android:nextFocusDown="@id/timeBar"`、`focusableInTouchMode`、
  `@drawable/selector_chip` 背景等电视专有项，删掉会破坏遥控器导航。

- **C：在 `app/build.gradle` 里开启 `lint { disable 'MissingDefaultResource' }`。**
  否决。lint 抓不到这类 style 真空，disable 只会让 ADR-0081 已经修好的
  `layout-land/activity_live` 那类问题一起失守。

- **D：写一个 lint 自定义规则在编译期拦住「layout 引用了默认配置不存在的 style」。**
  正确方向，但超出本次发版验收范围（本任务规则是「不改架构」）。
  已记为后续项，见 Consequences。

## Consequences

- **手机形态详情页可正常进入**（验证见下）。同一根因的 179 个节点一次性修好，
  包括播放控制面板、直播列表 adapter、设置页分组标题——这些此前在手机上都会崩。
- 两种形态的 style 现在**显式成对**：base 提供尺寸与通用外观，television 覆盖
  电视专有行为。谁缺了哪一项，在两个文件之间可以直接 diff 出来。
- 风险：television 版与 base 版现在有重复的 6 项（尺寸 + 文本颜色/大小）。
  后续改样式需要同时看两处。这是限定符覆盖模型的固有成本，可接受；
  若要消除，得把公共项抽到一个 `ControlBase` style 再让两者 `parent` 它。
- **遗留缺口**：这类「layout 引用的 style 在默认配置缺失」的问题没有编译期门禁。
  本次用一次性脚本扫描确认清零（`LinearLayout*` 父容器 + 自身无尺寸 + style 在
  base 不存在或 ndim 不全 = 0 命中），但脚本不是门禁。建议后续加
  自定义 lint 规则；在那之前，**任何新增 `style="@style/X"` 的节点都必须同时
  确认 X 在 `values/` 下有定义**。

## Rollback

`git revert` 本 ADR 的提交即可：删掉 base `values/styles.xml` 里新增的 4 个 style
与 `Control` 的 2 项尺寸。回滚后手机点进详情页会立刻恢复
`UnsupportedOperationException: You must supply a layout_width attribute` 崩溃。

## 验证

```bash
# 1. 静态：扫描「LinearLayout* 子节点用 style 但 base 没有尺寸」= 0
#    （脚本见本 ADR 提交信息；核心判据见 Decision §1 的表格）

# 2. 完整 R8 构建必须成功
bash gradlew :app:assembleArm64_v8aRelease

# 3. 手机安装后点进任意详情页 —— 这是唯一能证明修复有效的检查
adb shell am start -W -n com.hjdhnx.android.easytv/.../HomeActivityCurrent
adb shell input tap <首页第一部剧的坐标>
adb shell dumpsys activity activities | grep -m1 topResumedActivity
#   期望：VideoActivityPhone 或详情页，而不是 CrashActivity
adb logcat -d | grep -E "You must supply a layout_width|InflateException"

# 4. 电视形态回归（television 覆盖仍生效）
#    DBBox5C 上重复第 3 步，确认仍正常
```
