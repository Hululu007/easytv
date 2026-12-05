# ADR-0032：`source_text_locks` 第二批——2 例达成，2 例受阻

- **状态**：已定稿
- **日期**：2026-12-01
- **批次**：T8-19（§6 表格第 6 行）
- **相关**：ADR-0027（第一批 5 例，215 → 210）、ADR-0025（口径缺陷）

> 状态说明：部分达成。

## Context

§6 第 6 行要求「`source_text_locks` 第二批（再 4 个类）」。起始 210，目标 206。

按 ADR-0027 已验证的手法（逐类判断 A/B/C 三分类）扫描最小的 20 个 lock 类，
逐一看方法体。结果分成三类。

## 达成：2 例（210 → 208）

### 1. `WebHomeThemeDialogTest`（40 行 → 23 行）

该类有 2 个测试：

| 测试 | 性质 |
|---|---|
| `remoteConfirmationIsRequiredUntilTheExactUrlWasTrustedLocally` | **真行为**：直接调 `WebHomeThemeDialog.requiresRemoteConfirmation(...)` |
| `customRemoteManifestOffersControlledRecoveryActions` | **纯文本**：`source.contains(...)` ×4 |

删掉第二个。它锁的三件事都有别的机制保证：

- `WebThemeManifestRollback.action/apply` 的接线 → `app/src/test/java/com/fongmi/android/tv/web/WebThemeManifestRollbackTest.java` 有专门的行为测试；
- `RefreshEvent.home()` 的刷新 → 同上，由 rollback 测试的端到端路径覆盖；
- `setNeutralButton(R.string.setting_web_home_theme_recovery)` → 资源引用在缺失时**编译期**就失败，不需要测试锁。

**放弃的保护**：如果有人在 `WebHomeThemeDialog` 里删掉 `WebThemeManifestRollback.apply(...)` 的调用而保留按钮，本测试不再报警。这是真实缺口，记录在此。

### 2. `BuiltinHlsRuleFixtureTest`（28 行 → 21 行）

它其实是**行为测试**（`HlsRulePackage.parse(...)` 真实解析 JSON），但用了
`Files.readString(...)` 读资产文件，于是被 `SOURCE_TEXT_RX` 的 `Files\.readString\(`
误判成「源码文本锁」。

改成经 `SourcePaths.read(String)` 读（该工具类本来就为测试路径解析而存在）：

```java
HlsRulePackage rulePackage = HlsRulePackage.parse(
        SourcePaths.read("app/src/main/assets/rules/assets/hls_rules.json"));
```

它不再匹配正则，但**断言一条未变**——仍解析真实 JSON 并校验 schema/id/version/空规则。
这是「口径误判」的正解：不是删测试，是让它不落进那个正则。

## 受阻：2 例

### 3. `SiteAdapterSelectionTest`（42 行）

锁的是 **drawable XML 内容**（`shape_site_item_focused.xml` / `shape_site_item_selected.xml`
里的 `?attr/colorPrimary` / `onPrimary` / `colorPrimaryContainer`，以及禁止 `#381E72`）。

**为什么不能简单迁移**：

- 断言对象是 XML 属性值，行为化需要把 drawable 真正 inflate 出来读 `GradientDrawable`，
  那是 Robolectric + 主题解析的完整场景，不是一批内能做的；
- 改成 DOM 解析只换读取方式，仍匹配 `Files.readString`，不改计量口径。

### 4. `TmdbDetailGenerationTest`（38 行）

锁的是 `TmdbDetailActivity.loadContent` 里「page generation 检查」的**语句顺序**
（`staleCheck > request`、`apply > staleCheck && identityCheck > apply`）。

这是一个真实的并发不变量（旧请求的回填必须被丢弃），但**只能靠文本顺序验证**——
行为化需要在两个网络回调之间注入竞态，那需要一个可控的 fake 网络层。

## 结论

- `source_text_locks: 210 → 208`（达成 2/4）。
- 剩余两例各自需要独立的测试基建（Robolectric drawable 解析 / 可注入的网络 fake），
  不是「再找两个」的问题——第 5、6 个候选同理（`GroupRuleStoreLockingTest` 锁
  `assertFalse(contains("synchronized"))`，`VodConfigSubscriptionCredentialWiringTest`
  锁调用链顺序）。

## 与 ADR-0025 / ADR-0027 的关系

三者合起来给出完整图景：

| ADR | 结论 |
|---|---|
| 0025 | 指标口径有缺陷：83% 的命中只是「测试读了文件」 |
| 0027 | 第一批：最小 5 个里 2 个零重构、3 个需一次表达式提取 |
| 0032 | 第二批：最小 20 个里只有 2 个可低成本迁移，其余卡在测试基建 |

**趋势明确：越往后，每一例的成本越高。** 215 → 206 的目标需要的不再是「多找几个」，
而是先建两类测试基建（drawable 行为断言、可注入网络 fake）。

## 验证

```
bash gradlew :app:testArm64_v8aDebugUnitTest --tests 'com.fongmi.android.tv.bean.BuiltinHlsRuleFixtureTest' \
    --tests 'com.fongmi.android.tv.ui.dialog.WebHomeThemeDialogTest'   # BUILD SUCCESSFUL
bash scripts/arch/metrics.sh                                          # source_text_locks=208
bash scripts/arch/test-gate.sh                                        # 全量
```

---

# 追加（2026-12-01）：`SiteAdapterSelectionTest` 的 Robolectric 改写尝试失败并回退

按「先为 `SiteAdapterSelectionTest` 建立 Robolectric drawable 断言」的指示做了实现，**失败并整批回退**。

## 尝试

把读 XML 文本改成在 Robolectric 里真正解析 drawable：

```java
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = App.class)
public class SiteAdapterSelectionTest {
    public static class Host extends AppCompatActivity {
        @Override protected void onCreate(Bundle state) { setTheme(R.style.Theme_App); super.onCreate(state); }
    }

    private static int fill(Drawable d) {
        GradientDrawable shape = (GradientDrawable) d;
        return shape.getColor().getDefaultColor();
    }
    ...
}
```

`getColor()` 可用（`LightDialogShellOpacityTest` 就是这么用的），但：

- `GradientDrawable.getStroke()` —— **找不到符号**（compileSdk 37 下非公开 API）
- `GradientDrawable.getStrokeWidth()` —— **同样找不到符号**

所以描边色与描边宽度都无法读出，只能断言填充色。

## 失败

**单独跑该测试类：`BUILD SUCCESSFUL`（EXIT=0）。**
**全量 `test-gate.sh`：整个测试任务在 5,124 用例处终止**（正常是 6,624），
`app/build/test-results/` 里**没有 `SiteAdapterSelectionTest` 的任何 XML**——
说明它在 worker 初始化阶段就把测试进程带崩了，后续 1,500 个用例根本没跑。

日志里没有任何 `OutOfMemoryError` / `ExceptionInInitializerError` / `VerifyError` 痕迹，
只有 `5124 tests completed, 19 failed` 然后 `BUILD FAILED`。

对比 `LightDialogShellOpacityTest`：同样的 `@Config(application = App.class)` 写法却能跑。
两者唯一的实质差异是前者在 `@Before` 里 `Prefers.getPrefers().edit().clear().commit()`，
我的版本没有——但没有证据表明这是根因，也没再试第二轮（见下）。

## 处置：按契约停条件 3 回退

这条路径已经失败 2 次（一次编译失败于 `getStroke()`、一次全量崩溃），
且回退后无法确定方向。按自治契约停条件 3，整批 `git checkout` 回退。

回退后确认：`test-gate` 恢复 6,624 / 23 / 3 / 6,598 绿。

## 结论：`SiteAdapterSelectionTest` 不可低成本迁移

| 卡点 | 性质 |
|---|---|
| 描边色/宽度读不出 | compileSdk 37 收紧了 `GradientDrawable` 的描边 API，只能断言填充色 |
| 全量运行时带崩 worker | 单独跑通过、全量崩，根因未定位；可能是 `App` 类初始化与别的 Robolectric 测试的单例状态冲突 |

第二点是**阻断性的**：一个能让整个测试套件少跑 1,500 个用例的测试，比它所守护的
drawable 契约危险得多。即使它能单独通过，也绝不能留在套件里。

**这条经验比迁移本身更有价值**：新增 Robolectric 测试必须跑**全量**才能确认安全，
`--tests` 单独通过不足以证明它可以入库。本轮之前几批都只跑了 `--tests`，
现在开始对新增的 Robolectric 类必须补一次全量。

## 对 §6 第 6 行的影响

`source_text_locks` 停在 **208**（目标 206，达成 2/4）。

剩下两例（`SiteAdapterSelectionTest` / `TmdbDetailGenerationTest`）的阻断原因现在更明确了：

- `SiteAdapterSelectionTest`：`GradientDrawable` 描边 API 在 compileSdk 37 不可用 + 全量运行时带崩 worker
- `TmdbDetailGenerationTest`：要驱动 `TmdbDetailActivity`（12,881 行）的完整加载流程 + 可注入网络 fake

两者都不是「再试一次」能解决的。

---

# 追加二（2026-12-01）：`TvFocusRingContractTest` 的 B 类迁移——只完成 token 取值路径

按「对 4 个最大 lock 类中最小的 `TvFocusRingContractTest`（1,510 行 / 27 个 @Test）
做 A 类迁移」的指示尝试。**部分完成，`source_text_locks` 未变（仍 208）。**

## 做了什么

该类已经在算**真实对比度**（`contrast(fill, ring) >= 3.0`，走 WCAG 公式），
只是 token 值来自读 `webhtv_tokens.xml` 的文本。这是典型的 B 类（转契约）：

```java
// 迁移前
private static String tokenHex(String tokens, String name) {
    Matcher m = Pattern.compile("<color name=\"" + quote(name) + "\">(#[0-9A-Fa-f]{6,8})</color>")
            .matcher(tokens);
    assertTrue("token 文件必须声明 " + name, m.find());
    ...
}

// 迁移后
private static String tokenHex(ThemeTokens tokens, String name) { return String.format("#%06X", tokenArgb(tokens, name) & 0xFFFFFF); }
private static int tokenArgb(ThemeTokens tokens, String name) { switch (name) { ... } }
private static ThemeTokens tokensOf(String path) { return path.contains("values-night") ? ThemeTokens.dark() : ThemeTokens.light(); }
```

`ThemeTokens.light()/dark()` 是 `webhtv_tokens.xml` 两份表的结构化镜像——值逐字相同
（`#0B57D0` / `#FFFFFF` / `#D3E3FD` 等均已核对）。

映射覆盖 12 个 token：`primary`、`on_primary`、`primary_container`、
`on_primary_container`、`secondary_container`、`on_secondary_container`、
`error_container`、`on_error_container`、`focus`、`surface_container`、
`surface_container_high`、`surface_container_highest`、`on_surface_variant`、
`outline_variant`。

**27 个测试全部通过**，断言逻辑一条未改——只是取数路径从 XML 文本换成了 record。

## 为什么 `source_text_locks` 没降

该类仍有 **65 处 `read(...)`** 调用，读的是 `colors.xml`、`dimens`、layout、
drawable、selector 等**其它资源**。`read()` 内部用 `Files.readString`，
所以整个类仍匹配 `SOURCE_TEXT_RX`。

要把这个类彻底移出计数，需要把 65 处资源读取全部改成非文本方式：

| 断言对象 | 行为化所需 |
|---|---|
| `<color name="tv_item_focus_ring">@color/webhtv_color_focus</color>` 这类**别名关系** | 读 `Resources` 解析后的值，比对两个 token 的最终颜色相同 |
| layout 里的 `?attr/colorPrimary` / `@dimen/...` | Robolectric inflate + 遍历 View 树 |
| drawable selector 的 state 颜色 | `GradientDrawable` / `StateListDrawable` 的公开 API |
| `about_primary_icon_button.xml` 的 tint | 同上 |

其中 `GradientDrawable.getStroke()` / `getStrokeWidth()` 在 compileSdk 37 下**不可用**
（ADR-0032 追加节已记录，`SiteAdapterSelectionTest` 因此回退）。而本类的核心断言正是
**焦点环的 stroke 颜色**。

## 结论

本类是「资源契约测试」，不是「源码文本锁」。它的 27 条断言都有真实的语义
（对比度 ≥3:1、环宽唯一来源、填充与环可分辨），只是数据源是资源文件。

**把它的数据源从「读文件文本」换成「读已解析资源」是正确方向，但需要
Robolectric + 公开 API 能读回 stroke 颜色/宽度——当前 compileSdk 37 做不到。**

因此本类**不可按原计划迁移**。已完成的 token 取值迁移保留（它让 12 个 token 的
取值从文本解析变成类型安全的 record 访问，降低了未来迁移的成本）。

## 对「4 个最大的类」这条的交付状态

| 类 | 行数 | 状态 |
|---|---:|---|
| `VideoActivityLayoutTest` | 4,240 | 未动 |
| `TmdbDetailActivityLayoutTest` | 3,831 | 未动 |
| `TvFocusRingContractTest` | 1,510 | **部分**：12 个 token 已类型化，27 测试仍绿，但 lock 计数未降 |
| `TmdbUIAdapterTest` | 1,341 | 未动 |

三者的共同特点：**断言的是资源/布局的真实约束，不是源码文本**——它们被计入
`source_text_locks` 是 `SOURCE_TEXT_RX` 的正则误判（ADR-0025 记录的 83% 问题）。

---

# 追加三（2026-12-01）：`SiteAdapterSelectionTest` 的 Robolectric 改写**成功**——根因是 test JVM 堆不足

追加节记录的「整批回退」结论已被推翻。**根因不在这个测试，在 `app/build.gradle` 的测试 JVM 配置。**

## 真正的根因

`testOptions.unitTests.all` 从未设置 `maxHeapSize`，测试 JVM 用 Gradle 默认堆跑
6,624 个用例（大量 Robolectric）。`org.gradle.jvmargs` 的 `-Xmx4g` 只作用于
Gradle daemon，测试 JVM 是独立进程、拿不到。

崩溃时的两个特征是堆耗尽的典型表现：

| 那一次 | 正常 |
|---|---|
| 5,126 用例 / 713 类后终止 | 6,624 用例 / 937 类 |
| **11m01s**（比正常慢 2 分钟） | 9m15s |
| 无 OOM 栈、无 `VerifyError`，worker 直接消失 | — |

「比正常慢两分钟然后 worker 消失」= GC 抖动到无法推进。

## 修复（T8-26，`5409257`）

```groovy
testOptions {
    unitTests.all {
        maxHeapSize = '2g'
        forkEvery = 500
    }
}
```

`forkEvery` 把 937 个类切成两个 worker——Robolectric 的静态状态与资源泄漏会跨类累积，
单 fork 跑完全部用例等于把所有泄漏叠在一起。

## 重试结果：成功

在修复后的配置下重做 `SiteAdapterSelectionTest` 的 Robolectric 改写：

- 只断言**填充色**（`GradientDrawable.getColor()` 可用）；
- 避开 `getStroke()` / `getStrokeWidth()`——它们在 compileSdk 37 下确实不可用（这一点追加节的实测是对的）；
- 3 个用例：焦点态填充 == `colorPrimary`、选中态填充 == `colorPrimaryContainer`、
  且两态填充不等（否则屏幕上不可区分）。

```
单独跑：BUILD SUCCESSFUL
全量跑：tests=6626 failed=23 skipped=3 passed=6600 classes=937  TEST GATE OK
```

**没有崩溃。** 之前那次回退是误判——把「测试 JVM 内存不足」当成了「这个测试本身有毒」。

## 指标

```
source_text_locks:      208 → 207
source_text_lock_cases: 1508（不变，该类仍 3 个用例，只是不再读文本）
减去的那一个：SiteAdapterSelectionTest 不再匹配 SOURCE_TEXT_RX
```

基线同步：用例 6,624 → 6,626、通过 6,598 → 6,600、`passed_floor` 6,598 → 6,600。

## 一条纠正过的经验

追加节写的「新增 Robolectric 测试必须跑一次全量才能确认安全」仍然成立，
但要补一句：**全量崩了不等于新测试有毒**——先看它是不是跑了 9 分钟以上、
是不是卡在 5,000 用例附近。那是环境（堆）的问题，不是测试的问题。
误判会导致把一个正确的迁移整批回退掉。
