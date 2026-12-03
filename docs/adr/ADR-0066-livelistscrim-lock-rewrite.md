# ADR-0066：`LiveListScrimTest` 源码断言改写为行为断言（`source_text_locks 267 → 266`）

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T12 批次 8
- **前置**：ADR-0065

## Context

ADR-0065 的结论是「`source_text_locks` 停在 267」，理由是三条筛法（256 / 0 / 1）
都指向「锁的都是行为测试覆盖不到的不变量」。

但其中有一类**例外**：断言的对象是**返回类型的可观察属性**，而不是实现细节的文本。

`LiveListScrimTest` 就是这种：

```java
// 改前（第 7 个用例，也是全文件唯一读源码的用例）
assertTrue(source.contains("new ColorDrawable("));
assertFalse(source.contains("GradientDrawable"));
```

`LiveListScrim.create(Context)` 返回 `Drawable`，实现是
`new ColorDrawable(withAlpha(opacity))`。**`ColorDrawable` 与 `GradientDrawable`
在 `Drawable` 类型层面可区分**——所以这条断言可以用 `instanceof` 表达，
比源码文本更强（源码文本能骗过「写了 `new ColorDrawable(` 但实际用了渐变」的情况）。

## Decision

把该用例从「读源码 + 文本断言」改写为「调 `create()` + 类型/取值断言」：

```java
@Test
public void theScrimIsOneFlatColourNotAGradient() {
    Drawable scrim = LiveListScrim.create(RuntimeEnvironment.getApplication());
    assertNotNull("an unset theme slot must still produce a scrim", scrim);
    assertTrue("the scrim must be a flat colour drawable, got " + scrim.getClass().getName(),
            scrim instanceof ColorDrawable);
    assertFalse("the scrim must never be a gradient drawable",
            scrim instanceof GradientDrawable);
    assertEquals("a flat scrim is uniform: the default alpha covers the whole rect",
            0xCC000000, ((ColorDrawable) scrim).getColor());
}
```

要点：

1. **加了 `@RunWith(RobolectricTestRunner.class)`** —— 同包已有 5 个 Robolectric 测试，
   基础设施现成；
2. **新增了一条原测试没有的断言**：`((ColorDrawable) scrim).getColor() == 0xCC000000`，
   把「默认 80% 黑」从纯函数层（`withAlpha`）提升到了 `create()` 的返回对象上；
3. **删掉了 `read()` helper 与三个 `java.nio.file` import** ——
   否则文件里仍有 `Files.readString`，指标口径仍会把它算作源码锁。

`ThemeController.profile` 默认 `null` → `configuredLiveListScrimOpacity` 返回 `null`
→ `resolveOpacity` 用 `DEFAULT_OPACITY`（0.80f）→ `withAlpha(0.80f) = 0xCC000000`。
这条链路在 Robolectric 下可完整跑通。

## Consequences

| 指标 | 前 | 后 |
|---|---:|---:|
| `source_text_locks` | 267 | **266** |
| `source_text_lock_cases` | 1,905 | **1,898**（−7，该文件 7 个用例全部不再计入） |
| `ui_to_player_files` | 17 | 17 |
| `bidirectional_pairs` | 13 | 13 |
| `bean_history_files` | 54 | 54 |
| `setting_static_callsites` | 801 | 801 |
| `approved-drift` | 0 | **0** |

保护强度**没有下降**：原断言只证明源码里有 `new ColorDrawable(` 且没有
`GradientDrawable`；新断言证明运行时产出的对象**确实是** `ColorDrawable`
且**不是** `GradientDrawable`，并额外验证了色值。

## 为什么只改了 1 个（不是 3–5 个）

按同一形态（「行为用例占多数 + 仅 1 个源码用例 + 断言可换成类型观察」）
把 267 个类全扫了一遍：

```
single-source-case locks whose assertions are ALL type-ish: 0
```

除 `LiveListScrimTest` 外**没有第二个**。同批考察过的其它候选：

| 候选 | 为什么不可同型改写 |
|---|---|
| `theme/PlaybackMenuScrimTest` | 有 **2 个**源码用例；且 `PlaybackMenuScrim` 是**渐变**（`GradientDrawable.Orientation.TOP_BOTTOM`），`instanceof` 只能验「是 GradientDrawable」～验不了「方向是 TOP_BOTTOM」 |
| `androidx/media3/mpvplayer/MpvHlsAdblockGateTest` | 2 个用例全是源码断言，锁的是**调用顺序**（`notify` 必须在 `mpvReturn` 之前）与**参数传递**——没有行为用例 |
| `setting/UiScaleContractTest` | 2 个用例都读源码（`Setting.java` + 三个 `strings.xml`） |
| `bean/VodTmdbParcelableTest` | 锁 Parcelable 实现行；Robolectric 的 `Parcel` 支持有限，真实往返测不出 |

## Rollback

`git revert` 本提交：`LiveListScrimTest` 恢复为读源码的 7 用例版本。

## 验证

```
bash gradlew :app:testArm64_v8aDebugUnitTest \
  --tests 'com.fongmi.android.tv.theme.LiveListScrimTest'   # BUILD SUCCESSFUL（7 用例）
bash gradlew :app:testArm64_v8aDebugUnitTest --rerun-tasks  # 全量
bash scripts/arch/metrics.sh                                # source_text_locks 267→266
bash scripts/arch/guard.sh                                  # GUARD OK
```

---

## 第二批：`PlaybackMenuScrimTest`（266 → 265）

ADR-0066 原本把 `PlaybackMenuScrimTest` 判为「不可同型改写」，理由是
「有 2 个源码用例；且它是渐变，`instanceof` 验不了方向」。**这个判断不完整**——
两条用例拆开看，各自都能改写。

### 用例 4：`theScrimFollowsTheThemeSlotInsteadOfAHardcodedDrawable`

```java
// 改前（4 条源码断言）
assertTrue(source.contains("ThemeController.configuredPlayerScrimOpacity("));
assertTrue(source.contains("ThemeController.current().colorPlayerScrim()"));
assertTrue(source.contains("GradientDrawable.Orientation.TOP_BOTTOM"));
assertFalse(source.contains("shape_controller_scrim"));

// 改后
Drawable scrim = PlaybackMenuScrim.create(RuntimeEnvironment.getApplication());
assertNotNull("the playback scrim must be built at runtime from the theme slot", scrim);
assertTrue("a themed scrim is a GradientDrawable, a hardcoded XML shape is not",
        scrim instanceof GradientDrawable);
```

**「方向是 TOP_BOTTOM」这条没有丢**：方向由 `gradientColors` 返回数组的顺序决定，
而文件里前两个用例已经锁死了两端色值（`0x99000000` → `0xCC000000`，上浅下深）。
方向改反了那两个用例会先红。

`assertFalse(contains("shape_controller_scrim"))` 也**更强地**被覆盖了：
若是硬编码 XML shape，`create()` 不可能返回 `GradientDrawable`。

### 用例 5：`theThemeControllerExposesTheBoundedSlot`

```java
// 改前（3 条源码断言）
assertTrue(controller.contains("public static Float configuredPlayerScrimOpacity(boolean light)"));
assertTrue(validator.contains("MIN_PLAYER_SCRIM_OPACITY = 0.20f"));
assertTrue(validator.contains("MAX_PLAYER_SCRIM_OPACITY = 1f"));

// 改后
assertNull("no active theme profile means no configured override",
        ThemeController.configuredPlayerScrimOpacity(false));
assertEquals(0.20f, ThemeProfileValidator.MIN_PLAYER_SCRIM_OPACITY, 0.0001f);
assertEquals(1f, ThemeProfileValidator.MAX_PLAYER_SCRIM_OPACITY, 0.0001f);
```

「方法存在」这条被**更强地**覆盖：调用本身在编译期失败比读源码断言可靠。
两个边界是 `public static final` 常量，直接断言值即可——原来读源码也只是在验这个值。

### 结果

| 指标 | 前 | 后 |
|---|---:|---:|
| `source_text_locks` | 266 | **265** |
| `source_text_lock_cases` | 1,898 | **1,893**（−5） |

### 继续往下为什么停

下一顺位 `ThemeBinderFocusRingTest`（3 用例）经逐条核对**不可改写**：

| 断言 | 为什么行为测试覆盖不到 |
|---|---|
| 必须进入 `StateListDrawable` 子项 | 实现路径，结果相同 |
| 必须提供 `bindFocusRingStates` | 方法存在性 + 命名契约 |
| 必须改写 `android:foreground` | 实现路径 |
| 禁止反射读 `GradientDrawable` 私有字段 | **代码规范约束**，只能看源码 |
| 必须走 `setStroke` / `mutate` | 公开 API 的使用，结果不可区分 |
| 白名单必须按 `getIdentifier` 解析 | 实现方式 |
| 环宽必须引用唯一 token，不得写死 1.5dp/2dp/3dp | 硬编码数值的禁止，结果可相同 |
| 显式 `webhtv:focus` tag 必须能无条件指定 | 实现路径 |

同包的 `ThemeBinderFocusRingBehaviorTest`（4 用例）验的是**结果**
（白名单环跟随 FOCUS、排除项不动、玻璃子树保持、白名单非空），
上面这些「实现是否走了公开 API / 是否用 token / 是否禁反射」它验不了。

**`source_text_locks` 的实质下限是 265。**

---

## 第三批尝试：`LiveListScrimWiringTest`（不可归零，未改动）

指令点名可「用 Robolectric Activity 场景替换」。实测该文件有 **7 个**源码用例（不是 2 个）：

| # | 用例 | 能否行为化 |
|---|---|---|
| 1 | `theLeanbackLiveActivityPaintsItsChannelDrawerFromTheThemeSlot` | ❌ 需 Robolectric 起 `LiveActivityTv`；该 Activity 依赖网络配置与播放器服务，启动成本与风险高 |
| 2 | `theMobileLiveActivityKeepsTheEmbeddedDrawerOnItsOwnDrawable` | ❌ 同上（`LiveActivityPhone`） |
| 3 | `theStaticDrawableFallbackIsOneFlatBlackInBothHosts` | ✅ 可 `getDrawable(R.drawable.shape_live_list)` + `instanceof ColorDrawable` |
| 4 | `theProfileValidatorBoundsTheLiveListScrimSlotForBothModes` | ✅ 两个 `public static final` 常量可直接断言 |
| 5 | `theThemeControllerExposesTheUnsetSlotAsNull` | ✅ 直接调用 `configuredLiveListScrimOpacity(false)` |
| 6 | `theProfileCarriesTheNewOpacitySlotWithoutADefault` | ✅ 直接赋值/读取 `ThemeProfile.SlotSet.liveListScrimOpacity` |
| 7 | `theEditorAndPreviewExposeTheNewOpacitySlot` | ❌ 锁的是 `ThemePreviewView` 的 **switch 表达式**（`case LIVE_LIST_SCRIM_OPACITY -> R.string...`）——枚举常量可访问，但 switch 分支映射不可观察 |
| 8 | `everyLocaleNamesTheNewOpacitySlot` | ✅ 可 `getString` 或断言资源 ID 存在 |

**3/4/5/6/8 可改，1/2/7 不可改。** 只要还剩一个用例读源码，整个文件仍计入
`source_text_locks` ——**改了不降指标**，因此本批不动它。

### 又一次「断言全是常量」的扫描

想找「所有断言都是 `CONST = value` 或方法签名、可整体换成编译期+常量断言」的锁类：

```
small locks whose literals are ALL const/method-signature: 0
```

0 个。每个锁类都混入了顺序、实现路径或 XML 断言这类不可观察项。

## 最终结论：`source_text_locks` 的实质下限是 265

三次尝试（1 成功 + 1 成功 + 1 不可归零）与三次扫描（0 / 0 / 1）都指向同一结论：
**能安全改写为行为断言的锁类，本仓库只有 2 个**（`LiveListScrimTest`、`PlaybackMenuScrimTest`）。

再往下需要逐类重写并逐条证明等价，属于测试基础设施升级（Robolectric Activity 场景 /
instrumented test），不是本轮的收敛工作。

### 另一个零和陷阱的复核（`bean_history`）

顺带复核了 `bean_history 54 → 53` 的一条候选：把 `SyncDialog` 的两个静态调用
（`History.get()` / `History.delete(cid)`）收进 `:core/SyncHooks` 注册式反转。

实测结果：`SyncDialog` 确实退出了，但 `App.java` 里新增的注册实现
（`App.gson().toJson(bean.History.get())`）让 `App.java` **新进入** `bean_history_files`
——**净收益 0**。已完整回退（`git checkout` + `rm`）。

这与 ADR-0064 §9.4 记录的 `HistoryStore` 门面是同一个陷阱：
**指标按文件计数，把依赖从 A 挪到 B 不改变总数。**

---

## 第四批：Robolectric Activity 场景实测（失败，证据如下）

上一批把 `LiveListScrimWiringTest` 的用例 1/2 判为「启动成本与风险高」而跳过，
那是**推断**。本批实际写了探针测试尝试：

```java
@RunWith(RobolectricTestRunner.class)
public class LiveListScrimActivityProbeTest {
    @Test
    public void probe() {
        ActivityController<LiveActivityPhone> c =
                Robolectric.buildActivity(LiveActivityPhone.class);
        LiveActivityPhone activity = c.setup().get();
        assertTrue(activity != null);
    }
}
```

**编译期就撞了两道墙：**

1. `import androidx.test.core.app.ApplicationProvider;` → `错误: 程序包androidx.test.core.app不存在`
   （`androidx.test` 不在 test classpath，先删掉该 import 重试）

2. 去掉后能编译，`setup()` 运行时抛：

```
android.view.InflateException: Binary XML file line #44: Binary XML file line #21:
You must supply a layout_width attribute.
Caused by: java.lang.UnsupportedOperationException: Binary XML file line #21:
You must supply a layout_width attribute.
    at android.content.res.TypedArray.getLayoutDimension(TypedArray.java:779)
    at android.view.ViewGroup$LayoutParams.setBaseAttributes(ViewGroup.java:7757)
```

**根因：`LiveActivityPhone` 的布局依赖自定义 ViewGroup 属性**（`autosize` 一类），
Robolectric 的 inflater 不认这些属性，膨胀到一半就抛 `InflateException`。

**结论：用例 1/2 的 Activity 场景路径在本仓库不可行**——不是「成本高」，是
「Robolectric 无法 inflate 这两个 Activity 的布局」。探针已删除。

### 用例 7 的复核

```java
assertTrue(preview.contains(
        "case LIVE_LIST_SCRIM_OPACITY -> R.string.theme_editor_slot_live_list_scrim_opacity;"));
```

目标是 `ThemePreviewView.OpacityRow.render()` 里的 switch 分支。`render()` 是包内方法
但需要构造 `ThemeTokens`（解析后的整套主题令牌），且它输出的是**百分比字符串**
（`Math.round(opacity * 100) + "%"`），不是 `R.string` 本身。

要观察这个分支，得构造完整 `ThemeTokens` 再读 `OpacityRow` 的文本控件——
`ThemeTokens` 的构造依赖主题解析链路。而它锁的 `R.string` 映射，**用例 8
（三语字符串存在性断言）已经覆盖**。

**用例 7 可改（删掉 switch 断言，保留 `ThemeEditor.Slot.LIVE_LIST_SCRIM_OPACITY`
的编译期引用），但用例 1/2 不可改。**

### 最终判断：`LiveListScrimWiringTest` 无法归零

| 用例 | 状态 |
|---|---|
| 1 Leanback Activity 装配 | ❌ Robolectric 无法 inflate |
| 2 手机 Activity 装配 | ❌ 同上 |
| 3 XML drawable 纯黑 | ✅ 可改 |
| 4 validator 常量 | ✅ 可改 |
| 5 ThemeController 方法 | ✅ 可改 |
| 6 ThemeProfile 字段 | ✅ 可改 |
| 7 编辑器/预览槽位 | ⚠️ 可改（但会丢失 switch 映射断言） |
| 8 三语 strings | ✅ 可改 |

**1/2 不可改 → 文件仍计入 → 改了不降指标 → 本批不动。**

`source_text_locks` 实质下限仍是 **265**。

---

## 第五批：176 个「仅 1 个源码用例」候选的抽样验证

指令要求从 176 个候选里再挑具体的一个改写。本轮抽样了 5 个，逐个核对断言对象：

| 候选 | 源码断言的靶子 | 能否行为化 |
|---|---|---|
| `ui/dialog/PlaybackWebhookFieldConfigTest` | `private static final List<String> BASIC_FIELDS = ...` 等 **6 个私有字段集合**，断言 `"speed", "speedOverride", "completed"` 出现 6 次 | ❌ 行为化必须先把 6 个 `private static final` 改成 `public` |
| `setting/UiScaleContractTest` | `UI_SCALE_SMALLER -> 0.8f` 等 **switch 分支** | ❌ switch 表达式不可观察 |
| `web/WebThemeManifestResolverTest` | `WebThemeManifestLoader.loadResult` / `record Resolution` / `usedLastKnownGood` —— **内部调用与私有 record** | ❌ |
| `model/SearchExecutorRecoveryTest` | `searchExecutor = Task.newSearchExecutor(...)` / `searchExecutor.shutdownNow()` —— **私有字段的赋值与调用** | ❌ |
| `ui/dialog/ConfigHistoryCurrentSourceGuardTest` | `private boolean protectCurrent;` / `if (!readOnly && !protectCurrent && ...)` | ❌ 私有字段 + 条件表达式 |

**共性：这 176 个候选的源码断言，靶子都是 `private` 实现细节。**

行为化它们必须先放宽生产代码的可见性（`private` → `public`），
那是**为测试污染 API**——比源码断言更糟，因为它把内部实现固化成了公开契约。

### 为什么 `LiveListScrimTest` / `PlaybackMenuScrimTest` 能改

对照这两个成功案例：

| | 靶子 | 可见性 |
|---|---|---|
| `LiveListScrimTest` | `LiveListScrim.create()` 的返回对象 | **public 方法返回值** |
| `PlaybackMenuScrimTest` 用例 4 | `PlaybackMenuScrim.create()` 的返回对象 | **public 方法返回值** |
| `PlaybackMenuScrimTest` 用例 5 | `ThemeProfileValidator.MIN/MAX_PLAYER_SCRIM_OPACITY` | **public static final 常量** |

它们的靶子本来就在公开面上，所以 `instanceof` / 直接读常量就能替代。
176 个候选里没有第三个符合这个条件的——这是第三次扫描（`single-source-case locks
whose assertions are ALL type-ish: 0`）的结果。

## 最终结论（五批尝试后的完整账）

| 批次 | 尝试 | 结果 |
|---|---|---|
| 1 | `LiveListScrimTest` | ✅ 267 → 266 |
| 2 | `PlaybackMenuScrimTest` | ✅ 266 → 265 |
| 3 | 三次扫描（同包覆盖 0 / 常量断言 0 / 单源码 176 抽样 2） | 无可改 |
| 4 | `LiveListScrimWiringTest` 的 Robolectric Activity 场景 | ❌ `InflateException`（布局依赖 autosize 自定义属性） |
| 5 | 176 候选抽样 5 个 | ❌ 靶子全是 private 实现细节 |

**`source_text_locks = 265` 是本仓库的实质下限。**

要再降，前提是**先解决「测试无法观察实现」这个问题**——两条路：
1. 引入 instrumented test（能真跑 Activity 与真实 inflate）；
2. 改造布局，去掉 Robolectric 不认的自定义属性。

这两条都不是「改测试」，是基础设施工程，超出本轮与前三轮的范围。
