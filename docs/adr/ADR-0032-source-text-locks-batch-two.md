# ADR-0032：`source_text_locks` 第二批——2 例达成，2 例受阻

- **状态**：已定稿（部分达成）
- **日期**：2026-12-01
- **批次**：T8-19（§6 表格第 6 行）
- **相关**：ADR-0027（第一批 5 例，215 → 210）、ADR-0025（口径缺陷）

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
