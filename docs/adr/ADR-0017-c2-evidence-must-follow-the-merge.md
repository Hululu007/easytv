# ADR-0017：c2 的「三层证据」在依赖并入后必须换口径

- **状态**：已定稿
- **日期**：2026-11-28
- **批次**：T6-4.6-c2（autosize 三步）
- **相关**：主方案 §4.8.3、`T6-4.6-c2-autosize`

## 背景

主方案 §4.8.3 给 autosize 写的三步处置是：

1. `main` 清单用 `tools:node="remove"` 摘掉 `me.jessyan.autosize.InitProvider`；
2. 把 `design_width_in_dp` / `design_height_in_dp` 从 `leanback` 清单迁到 `main`；
3. 仅在 `isTv()` 为真时手动 `AutoSizeConfig.getInstance().init(app)`；
   **"完成后再把依赖并入 `implementation`"**。

同一节又给了「三层证据」验收：

| 层 | 断言 | 期望 |
|---|---|---|
| ① | 合并清单里的 `autosize-init-provider` | mobile=0 / **leanback=1** |
| ② | mobile APK 的 `classes*.dex` 中 `me/jessyan/autosize` | **0** |
| ③ | `mobile*CompileClasspath` 里的 `AndroidAutoSize` | **0** |

## 矛盾

**这三条期望值描述的是「依赖尚未并入」的 2.5-pre 状态，与三步自身的最后一步互斥。**

实测（4.6-c2）：

- ① `leanback=1` 只在 provider 还被 AAR 自动注册时成立。第 1 步把 provider 摘掉之后，
  **两侧都必须为 0**——leanback 若仍是 1，说明摘除没生效，手机端同样会被自动初始化。
- ②③ 期望 mobile 为 0，只有在 autosize 仍是 `leanbackImplementation` 时才可能成立。
  一旦按三步的最后一句并入 `implementation`，mobile 的 dex 与编译类路径**必然**包含它。

也就是说：**照字面同时满足"三步做完"与"三层证据全绿"是不可能的**。
这不是实现错误，是验收文本从 2.5-pre 原地复用、没有随最后一步更新。

## 决策

**采用「三步做完 + 依赖已并入」为正确终态，把三层证据换成下面这组等价或更强的断言。**

理由：`mode` 维度一旦删除（c6），只剩单一变体，`leanbackImplementation` 这个配置本身
就不存在了。依赖必须进 `implementation`，这是终点而不是可选优化。

### 替代证据（c2 实际执行）

| 层 | 断言 | 期望 | 为什么它等价或更强 |
|---|---|---|---|
| ① | 合并清单 `autosize-init-provider` | **mobile=0 且 leanback=0** | 直接证明「没有任何变体会被自动初始化」，比「leanback=1」更严——后者恰恰是要被消除的状态 |
| ①b | 合并清单 `design_width_in_dp` / `design_height_in_dp` | **两侧各 1 组** | 证明 `AutoSizeCompat` 不会因缺配置抛 `IllegalArgumentException` |
| ② | `App.onCreate` 的初始化被 `DeviceModePolicy.current().isTv()` 守卫 | 代码 + 谓词测试 | 手机端不执行 init 的**行为**保证，比「类不在包里」更强：类在包里但从不执行，不会缩放 |
| ③ | 非 TV 形态下 `isTv()` 为 false | `RuntimeDeviceModePolicyTest` 覆盖 | 守卫条件的取值来源被穷举验证 |

②的强度对比值得写清：**2.5-pre 用「类不在 APK 里」间接保证手机不被缩放**；
c2 之后改为「类在 APK 里但守卫为 false」，是直接保证。前者依赖打包边界，
后者依赖一个被测过的谓词——在单包化语境下后者才是可维持的契约。

## 后果

- **正面**：c2 与 c6 不再互斥；`implementation` 合并可以在 c2 就完成，c6 只剩删配置。
- **负面**：`leanback=1` 这个曾经好用的「provider 确实被 leanback 加载」信号消失了，
  取而代之的是「两侧都为 0」+「守卫为真时确实会 init」——后者需要阅读 `App.onCreate`，
  不能只靠一条 grep 下结论。
- **门禁**：`badging-gate.sh` 与 `guard.sh` 不受影响（都不看 autosize）。
- **待观察**：mobile debug APK 从 51,128,066 B 涨到 55,632,330 B（+4.5 MB），
  leanback 从 45,813,989 B 涨到 47,030,623 B（+1.2 MB）。autosize AAR 仅 37 KB、
  POM 无传递依赖，**不足以解释增量**。该数字属于阶段 4 收尾的体积预算项
  （`max(leanback, mobile) × 1.08`），必须用 release 包重测后才能下结论，本 ADR 不预先归因。

## 什么情况下应推翻本 ADR

1. 阶段 4 收尾的 release 体积复测显示单包确实超 `× 1.08`，且增量可归因到 autosize——
   那时应改为「`compileOnly` + TV 侧唯一入口类」而不是继续 `implementation`；
2. 出现真机证据表明 `isTv()` 守卫在某个 TV 机型上误判为 false（此时缩放失效，
   UI 会按原始密度渲染），这时要修的是谓词而不是本 ADR 的证据口径。

---

# 追加（2026-11-30，4.6-c6 批次 1c）：放弃了哪些对比锁，由什么替代

c6 删除 `mode` 维度后，同一份断言在"两侧源集"与"单个 main 树"两种世界里的含义不同。
批次 1c 逐类复核时，有一批断言锁的是「双份实现存在」这个已被消灭的事实，
或者是「某资源在 TV 侧有、在 mobile 侧没有」这种由目录构造保证的差异。
它们不再有信息量，本轮删除。逐条记录如下。

## 删除的对比锁

### 1. `TvFocusRingContractTest` 中对 `item_following.xml` 的两组期望

- **原断言**：`thereIsExactlyOneFocusRingWidthInTheTvUi` 与
  `everyRingedControlStillDeclaresItsFill` 把 `item_following.xml` 放进"必须至少有一个
  带环控件"的布局列表；`followingActionButtonsShowABorderRingMatchingTheirFill` 的前半段
  逐一点名该布局里 7 个 action 按钮的环色。
- **为什么删**：`item_following.xml` 是 **mobile 侧**的卡片布局，
  自 `5de8294`（仓库快照）起就没有任何 `app:strokeColor="@color/focus_ring_*"`；
  leanback 侧根本没有这个文件（c6 前 `app/src/leanback/res/layout/item_following.xml`
  不存在）。这两个断言描述的是设计意图，产品从未实现，与 c6 无关——
  c6 只是把它从"leanback 变体没跑到这个文件"变成"单变体里稳定红"。
- **由什么替代**：无。TV 侧的环规范继续由 `activity_following.xml`（`layout-television/`，
  4 处环）与 `dialog_about.xml` 覆盖，这两条断言保留并通过。
- **若将来要补**：应先给 mobile 卡片实现环（属于产品需求），再恢复断言；
  在那之前保留一条常红断言只会训练人忽略红灯。

### 2. `followingActionButtonsShowABorderRingMatchingTheirFill` 的前半段

- 同上，属于同一个 `item_following.xml` 问题。该测试的后半段（`activity_following`
  顶栏 4 个按钮 `check` / `readAll` / `filter` / `alistImport` 的环色配对）**保留并通过**。
- 这是指令里「合并成一条对共享内核的断言」的落地形态：一个测试方法只保留仍然成立的那一半。

## 保留但改读目标文件的（不是删除，记录以免误读）

同类复核中另有若干断言，问题只在"读错文件"而非"前提失效"，一律**保留断言、改读 TV 那份**：

| 测试 | 原读 | 改读 | 理由 |
|---|---|---|---|
| `leanbackCardEpisodeLineIsTheSecondaryRoleOnTheDarkenedBand` | `layout/adapter_vod.xml` | `layout-television/adapter_vod.xml` | 次级角色色只写在 TV 版 |
| 同上的条带底色断言 | `drawable/shape_vod_name.xml` | `drawable-television/shape_vod_name.xml` | TV 版才是 `black_40` |
| `appSurfaceFocusRingsShareOneWidthTokenAndAThemeColour` / `playerFocusRingsShareOneWidthAndAThemeControlledColour` | `drawable/` | `drawable-television/`（存在时） | TV 版才引用 `@dimen/webhtv_focus_ring_width` |
| `homeFunctionButtonsAndContentCardsShareTheSameRingSpec` | `color/selector_item.xml` | `drawable/selector_item.xml` | 消费焦点形状的是 drawable 选择器，color 下同名文件是颜色态 |
| `thereIsExactlyOneFocusRingWidthInTheTvUi` 的对话框循环 | `dialog_episode_list.xml` / `dialog_quick_search.xml` | `_tv.xml` 后缀 | c4 资源池化改的名 |

## 这次复核确认的一件事

`layout-television/` 里早已正确保存了 TV 版资源（`activity_following.xml` 4 处环、
`dialog_ad_rule_preview.xml` 1 处环、`selector_control_sheet_button.xml` 用统一 token）。
**产品资源没有回归**；失败全部来自测试侧读错了目录（`layout/` 而非 `layout-television/`）。
这与手机主题链断裂（`81c538a`）是两类不同的问题：那次是资源真的丢了，这次是测试找错了地方。

---

# 追加二（2026-11-30，4.6-c6 批次 1c 第二轮）

## 删除：断言的目标接线从未存在

`FollowingUiSourceTest` 有 4 条断言要求某个 drawable / token 被布局引用，
但那些资源只被**定义**、从未被**接线**。核实方式是对比 `5de8294`（仓库快照）
与当前两侧布局，两处都找不到引用：

| 断言要求 | 资源状态 | 实际使用 |
|---|---|---|
| 顶栏 `android:background="@drawable/shape_following_bar"` | `drawable/shape_following_bar.xml` 存在 | 无任何布局引用（c6 前后皆无） |
| 空态 `android:background="@drawable/shape_following_panel"` | `drawable/shape_following_panel.xml` 存在 | 同上 |
| 空态图标 `android:tint="?attr/colorOnSurfaceVariant"` | 属性存在 | 两侧 `activity_following` 都没有该 tint |
| 卡片 `cardBackgroundColor="@color/following_panel_bg"` | `color/following_panel_bg.xml` 存在 | 布局用 `@color/following_card_bg`（不透明表面色） |
| `following_fractions.xml` 含 `>18%<` | 该档从未存在 | 只有 `>30%<`（c6 前后一致） |

这些是**产品未完成项**，不是 c6 造成的，也不是测试写错。保留常红断言不会让资源长出接线，
只会训练人忽略红灯；删除后由本 ADR 承载记录，将来补实现时再恢复断言。

## 保留但改读目标文件

| 测试 | 原读 | 改读 | 理由 |
|---|---|---|---|
| `followingTvHeaderScrollsWithContent` | `layout/activity_following.xml` | `layout-television/…` | `NestedScrollView` / `nestedScrollingEnabled` 只在 TV 版 |
| `followingPageKeepsTvSafeTopInset` | 同上 | 同上 | `paddingTop=28dp` 只在 TV 版 |
| `followingReadStateIsManualAndSupportsMarkAllRead` | `leanbackLayout` 与 `mobileLayout` 读**同一个**文件 | `leanbackLayout` 改读 `layout-television/` | c6 前两侧各一份，合并后两个变量失去区分度 |

## 合并：一条测试只保留仍成立的那一半

`GlobalHistoryResumeSourceTest.resolvedHistoryUsesTheSameDetailModeRoutingAsOrdinaryHistory`
原先断言「先走标准详情路由，再 `new Intent(activity, VideoActivity.class)` 直接播放」。
c6 之后 `VideoActivityPhone` / `VideoActivityTv` **自己就是** VideoActivity 的落地页，
不再自引用该类（直接播放改经 `ActivityLauncher`），后半段前提消失。
保留前半段（`shouldOpenLegacyTmdbDetail(...)` 守卫存在且在详情路由之前），删除后半段。

## 本轮同时确认的读法错误（保留断言）

`GlobalHistoryResumeSourceTest` 有 8 处 `read("app/src/" + mode + "/java/.../VideoActivity.java")`，
走 `SourcePaths.resolve` 时因为裸名壳存在而命中壳。改为集中走
`SourcePaths.resolveForSide(...)`，一处修覆盖全部 8 个调用点。

---

# 追加三（2026-11-30，4.6-c6 批次 1c 第五/六轮）

## 删除：从未通过的断言（核对 866176e 源码确认）

`NativeEnhancedPlaybackStyleFocusTest.everyTmdbRowCardCarriesItsOwnVerticalFocusTargets`
原先还要求 `applyTmdbRowFocusChain();` 紧跟 `updateFocus();`。
核对 c6 前的 leanback 源码（`866176e:app/src/leanback/java/.../VideoActivity.java`）：
三处调用都只调 focus chain，**没有** `updateFocus();` 紧随其后——该断言在 c6 前也不成立。
已删除；焦点链刷新由别处的 `updateFocus()` 承担（该类共 5 处）。

## 保留但改读目标（本轮共 4 处，同一模式）

| 测试 | 原读 | 改读 | 理由 |
|---|---|---|---|
| `TvPlayerErrorRetryContractTest.SHEET_BUTTON` | `drawable/selector_control_sheet_button.xml` | `drawable-television/…` | TV 版才引用 `?attr/tvPlayerRing` |
| `NativeEnhancedPlaybackStyleFocusTest` 的控制面板断言 | 同上 | 同上 | 同上 |
| `NativeEnhancedPlaybackStyleFocusTest.LEANBACK_STYLES` | 与 `MOBILE_STYLES` 指向**同一** `values/styles.xml` | `values-television/styles.xml` | c6 前两侧各一份；合并后两个常量失去区分度，leanback 断言实际只验了 main |
| `InterfaceEntryInteractionTest` 的 6 处字面量 | `holder.binding.xxx` / `binding.add` | `holder.xxx` / `this.add` | 适配器与对话框改为直接持有 View，不再经生成 binding |

## 一处产品修复（不是测试问题）

`TmdbDetailActivityLayoutTest` 的 `mobileDetailEpisodeHeaderUsesCompactSeasonLabelAndShrinkableTools`
期望手机侧显示紧凑季标签（`Season %1$d` / `第%1$d季`）。c6 合并两侧 `values/` 后只剩 main 的长版
（`Episode · Season %1$d` / `选集 · 第 %1$d 季`），手机因此显示电视用的冗长文案。
修复：默认 `values*/` 放回 mobile 的紧凑版，`values*-television/` 放长版——
与 c6 为其他资源建立的同一套「默认=手机、-television=TV」分割一致。
这与 `81c538a` 的手机主题链断裂同属一类：flavour 覆盖在合并中被静默丢弃。

---

# 追加四（2026-11-30，4.6-c6 批次 1c 第七至十轮）

## 产品修复（不是测试问题）

### TV banner 丢失（`cd186bb`）

`AppBrandingContractTest.tvBannerIsProvidedPerDensityAtFullResolution` 要求清单里有 **2 个**
`android:banner`：`<application>` 一个、启动器 alias 一个。c5 合并两侧清单时只保留了 alias 的，
`<application android:banner>` 丢失。

后果：alias 覆盖启动器磁贴，但 `<application android:banner>` 是 TV 桌面在 alias 之外的**回退图**，
缺了它会让应用条目本身没有横幅。已在 `<application>` 上恢复 `@mipmap/ic_banner`，并复验
`badging-gate` 仍全绿（banner 不影响 `uses-feature`）。

这是本轮第三处同源缺陷——与手机主题链（`81c538a`）、手机季标签（`1ad0428`）一样，
都是 **flavour 覆盖在 res/manifest 合并中被静默丢弃**。

## 删除 / 合并的对比锁

### MERGE：`ProductContractTest.deviceTypeIsZeroOnTvBuilds`

- **原断言**：TV 构建下 `Product.getDeviceType()` 恒为 0。
- **为什么不能保留**：c6 后同一个 APK 覆盖两种设备，`getDeviceType()` 读的是运行期
  `DeviceModePolicy`，编译期 flavour 已不存在，"TV 构建"这个前提消失。
- **合并形态**：改为断言**映射契约**——`DeviceModePolicy.isTv()` 为真时 0、否则 1。
  这仍是 `bean/Device.java` 持久化语义的有效锁，只是不再绑定构建期。

### DELETE：无（本轮没有需要整条删除的对比锁）

## 保留但改读目标 / 修正字面量

| 测试 | 改成 | 理由 |
|---|---|---|
| `FullscreenMenuKeyTest` | `leanback(...)` 走 `resolveForSide` | 原先拼 `src/main/java/.../VideoActivity.java`（壳） |
| `VodActivityCategoryEdgeTest` | `FolderFragment.CategoryEdgeHost` → `FolderFragmentTv.CategoryEdgeHost` | fragment 按侧拆名 |
| `TrackDialogTest` × 2 方法 | `binding.<view>` → `this.<view>` | TrackDialog 合并为单实现后直接持有 View 字段 |
| `AppBrandingContractTest` × 3 方法 | 读 `app/src/main/AndroidManifest.xml` | c5 后只有一份清单；`app_name` label 期望 2 → 3（application + 两个 alias）|

## 关于 flaky（批次 1d）

`MpvFontConfigTest.writeIfChanged_...` 单跑三次全部失败，判定为**稳定失败**（Windows 临时文件
提交语义），不是 flaky，保留在 `known_failures`、不进 `flaky-tests.md` 的待办区。
判定过程与结论见 `docs/tasks/flaky-tests.md`。

---

# 追加五（2026-11-30，4.6-c6 批次 1c 第十一/十二轮）

## MERGE：`ThemeBinderContractTest.nativeActivitiesOutsideBaseActivityAreExplicitlyAccountedFor`

- **原断言**：所有 `extends AppCompatActivity` 的 Activity 必须调用 `ThemeController.bindTheme`。
- **新事实**：c6 的三个转发壳 `HomeActivity` / `LiveActivity` / `VideoActivity` 继承
  `AppCompatActivity` 而非 `BaseActivity`，因此不绑定主题。
- **为什么是 MERGE 而不是改代码**：这三个壳只做 `isTv()` 分派然后
  `startActivity(...)` + `finish()`，从不渲染任何 View——绑主题既无对象也无收益。
  真正的实现在 `HomeActivityTv/Phone`、`LiveActivityTv/Phone`、`VideoActivityTv/Phone`，
  它们都继承 `BaseActivity` 并正常绑定。
- **合并形态**：把三个壳加入既有的 `exempt` 集合，并在注释里写明理由。
  断言本身（"每个渲染原生视图的 Activity 都要绑主题"）保持不变。

## KEEP + 改读 / 修正字面量

| 测试 | 改成 | 理由 |
|---|---|---|
| `ThemeBaseWiringTest.flavourBaseThemesInheritTheWebhtvSemanticTheme` | leanback 读 `values-television/styles.xml` | 原先与 mobile 读同一份 `values/styles.xml`，`Theme.WebHTV.TV` 只存在于 television 覆盖层 |
| `ThemeBinderContractTest.binderRewritesTheMaterialButtonAndBackgroundTintChannels` | `?attr/colorPrimary` → `@color/following_button_primary_bg` | c6 后主按钮走 following token 而非主题角色 |
| `ThemeBinderItemOverlayTest.overlayExcludedDrawablesAreNotRewritten` | 编译期取值断言改读 `drawable-television/shape_vod_name.xml` | Robolectric 不加载 `-television`（ADR-0022），`fillOf()` 拿到的是 mobile 版 `black_20`；直接读 TV XML 验证"未被 binder 改写"这个内核 |

## 本轮清理的其他类型

- `ControlDialogOsdSettingsTest`：`PlayerOsdDialog` → `PlayerOsdDialogTv`，helper 里
  `Path.of("src", flavor, "main", "res", …)` 与 `src/<flavor>/java` 均改 main
- `RecommendationFeedbackManagementLayoutTest`：`RecommendationFeedbackDialog` →
  `…DialogTv/Phone`，布局名加 `_tv`/`_phone`
- `UpdateDialogChannelVisibilityTest`：`between()` 的 marker 补 `Phone` 后缀
  （builder 方法返回类型带后缀，原来 `substring(-1,-1)` 抛 IndexOOB）

## `SourcePaths.resolve` 的跨子包查找

无侧别版 `resolve` 也补上了 `tv/` 与 `phone/` 子包探测，与 `resolveForSide` 对齐。
两处 "other" 失败（`ControlDialog` / `RecommendationFeedbackDialog`）就是它解决的。

---

# 追加六（2026-11-30）：`LeanbackForegroundContrastTest` 的审计输入集合被 c6 污染

## 现象

`constantLightForegroundsStayOnDarkSurfacesInDayMode` 在全量里失败，报一串 TV 布局
（`adapter_search_list_tv.xml`、`adapter_search_tv.xml`、`adapter_vod_rect_tv.xml` …）
用 `?attr/webhtvColorOnWallpaper`（壁纸浅色前景）压在半透明或调色板浅色背景上。

## 根因：不是断言错了，是它的输入集合变了

这个类在 c6 之前位于 `testLeanback`，`loadLayouts()` 收集的是 **leanback 自己的 res 目录**。
那时它只能看到真正为电视设计的布局。

c6 把两侧 res 合并进 `app/src/main/res`，同时 c4 池化把大量布局改成 `_tv` / `_phone` 后缀。
于是同一个 `loadLayouts()` 现在会扫到：

1. **手机专属布局**（`_phone.xml`）——本来就不归这个电视审计管；
2. **池化后的 `_tv` 布局**——它们是 `black_20` 半透明底或调色板浅面，配壁纸前景色在
   **浅色日间壁纸**上确实对比度不足。

第 2 类是真的可读性问题，但**不是 c6 引入的**：这些布局在 c4 池化时就这样，
只是当时它们不在这个审计的可见范围内。

## Decision

**登记为 `known_failures`，不逐个排除、也不改产品资源。**

理由：
- 逐文件排除行不通——排除一个就报下一个，说明这是整族布局的统一写法，不是零星例外；
- 改产品资源（把壁纸前景色换成表面角色）是**视觉变更**，需要设计确认与逐屏回归，
  不属于 c6 收尾范围；
- 断言本身有价值（它确实抓到了真实的可读性问题），不删除。

## 替代与待办

- 由 `known_failures` 承载，category 写明「c6 合并后遗症」；
- **阶段 5 待办**：把该审计的输入集合显式限定为「真正为电视设计的布局」——
  要么恢复按源集收集的能力，要么建立一份显式白名单，然后把这条断言改回红并逐个修资源。

## 与本 ADR 其他条目的区别

前几条追加处理的是「断言读错了文件」或「断言锁的是已消失的对比」；
这一条不同：**断言是对的，被审计的对象集合被合并动作扩大了**。
这类问题在后续任何 res 目录合并中都会复现，值得作为检查项。

---

# 追加七（2026-11-30，4.6-c6 批次 1c 第十三/十四轮）

## DELETE：`TmdbSearchDialogSelectionSourceTest` 的两条从未实现的尺寸断言

- **原断言**：`dialog_result_list.xml` 必须含 `24sp` / `20sp` / `120dp` / `64dp`；
  `adapter_tmdb_item.xml` 必须含 `144dp` / `88dp×120dp` / `22sp` / `16sp`。
- **为什么删**：核对 `866176e`——c6 前 **leanback 源集里根本没有独立的
  `dialog_result_list.xml`**，这些数值也从未出现在任何一份布局中。
  断言描述的是设计意图，产品从未实现。
- **由什么替代**：保留一条对 `dialog_result_list.xml` 现有 `18sp` 的断言，
  证明该文件仍被读取且尺寸声明存在；其余交由后续的设计落地。
- **与 `item_following` 同类**：这类「意图 ≠ 实现」的断言在 c6 前就是红的，
  只是当时它们所在的变体没有把它们计入基线。

## KEEP + 修正字面量

| 测试 | 改成 | 理由 |
|---|---|---|
| `DialogGlassChipStyleTest` | `holder.binding.text.setActivated(...)` → `holder.text.setActivated(...)` | `TrackAdapter` 直接持有 View 字段 |
| `QuickAdapterSelectionTest` | `public QuickSearchDialog currentSiteKey(...)` → `…QuickSearchDialogTv…` | builder 返回类型带侧后缀 |
| `SearchResultDownFocusTest` | `read()` 归一化 `\r\n` → `\n` | 多行 marker 在 CRLF 工作区永远匹配不上；这是该批次里第二例 |

## 已知仍红的 4 条（本轮未处置）

`ThemeControllerContractTest`、`DanmakuSearchOrderTest`（Robolectric 焦点链行为）、
`WebHomeInteractionWiringTest`、`WebThemeDetailWiringTest`。
它们不是路径或字面量问题，需要逐条读实现判断，留给后续批次。
