# 4.5 测试源集合并 第一批：3 对改名 + 58 个测试入 test

> 恢复锚点（Recovery anchor）

## 目标与验收

把不引用 flavour 专属类的测试从 `testLeanback` / `testMobile` 移入共享 `test`。
验收：`guard.sh` rc=0；`--self-test` rc=0；双变体 `test-gate` rc=0；双变体编译通过。

## 结果

| 源集 | 前 | 后 |
|---|---:|---:|
| `test` | 787 | **845** |
| `testLeanback` | 49 | 49 |
| `testMobile` | 109 | **51** |

- **移动 58 个**测试进 `test`（59 个候选，1 个退回）
- leanback 变体用例数 5,699 → **6,064**（+365，这 58 个现在两变体都跑）
- 双变体 `test-gate` 均绿，失败集与基线逐条相同

## 第一步：处置 3 对同名文件冲突

`testLeanback ∩ testMobile = 3`，两侧内容都不同，合并进同一个 `test` 目录会直接冲突。
按 §4.5.4「先改名分离」，把 **mobile 侧**改为 `*MobileTest`：

| 原 | 新 | leanback / mobile 行数 |
|---|---|---:|
| `ProductContractTest` | `ProductContractMobileTest` | 103 / 105 |
| `VideoActivityDetailShellSourceTest` | `VideoActivityDetailShellMobileSourceTest` | 167 / 91 |
| `SiteDialogThemeSourceTest` | `SiteDialogThemeMobileSourceTest` | 45 / 88 |

改名后 `testLeanback ∩ testMobile = 0`，且无跨源集引用（已 grep 确认）。

## 第二步：算出可移集合

对每个测试文件同时检查四项：

1. 显式 `import` 的类是否属于「只存在于 leanback 或 mobile」的集合（leanback 独有 129 个、
   mobile 独有若干）；
2. **同包免 import** 引用（`idents ∩ 本变体独有类名`）—— 这一项最容易漏，之前的失败都是它；
3. 是否引用 flavour 专属资源（`src/leanback/`、`src/mobile/` 路径）；
4. 是否含变体语义（`DeviceModePolicy`、`isPad`、`isMobile`）。

| 源集 | 总数 | 阻塞 | 语义敏感 | 可移 |
|---|---:|---:|---:|---:|
| `testMobile` | 109 | 45 | 5 | **59** |
| `testLeanback` | 49 | 27 | 9 | **13** |

第一批只做 `testMobile` 的 59 个。

## 第三步：移动与验证

59 个全部 `git mv` 成功（0 冲突）。双变体编译均通过。

**但 leanback 跑测试时冒出 1 个新失败**：

```
ProductContractMobileTest::deviceTypeIsOneOnTouchBuilds
  touch builds must keep the persisted deviceType=1   → 实际不是 1
```

`ProductContractMobileTest` 断言的正是 **mobile 契约**（`Product.getDeviceType() == 1`
只在触摸设备成立）。它属于「变体语义」这一类，只是我的语义正则没覆盖
（`Product.getDeviceType()` 不在 `DeviceModePolicy|isPad|isMobile` 里）。

已退回 `testMobile`。58 个保留。

## 一条修正后的判断

我此前用「42/109 阻塞」这个数字说过 4.5 无法推进。**那个数字是按「阻塞」算的，
没有区分「可移」与「语义敏感」**。实际 109 个里 59 个可移、仅 45 个真阻塞。
所以 4.5 能推进，只是推不到「完全合并」。

## 剩余

| 项 | 数量 |
|---|---|
| `testLeanback` 可移 | 13 |
| `testMobile` 可移（剩余，已移 58/59） | 0 |
| `testMobile` 阻塞 | 45 |
| `testLeanback` 阻塞 | 27 |
| `testMobile` 语义敏感 | 4（移走 1 个后） |
| `testLeanback` 语义敏感 | 9 |

**45 + 27 = 72 个真阻塞**，全部引用 flavour 独有的同名类（62 对），
解锁条件是 4.8/4.6 —— 与本轮 `T8` 实测的结论一致。

## 下一步（恰好一个）

把 `testLeanback` 的 13 个可移测试移入 `test`，同样双变体编译 + 测试后单独提交。

---

## 第二批（testLeanback 侧）尝试失败并回滚

第一批把 `testMobile` 的 59 个移完后，继续做 `testLeanback` 侧。**两次尝试都失败，已全部回滚。**

### 尝试一：12 个候选全部移入

按同一条四步口径（显式 import / 同包免 import / flavour 资源路径 / 变体语义）
算出 12 个可移。但用**两个变体真实 R.jar 的符号表**复核后发现其中 5 个引用了
leanback 专属资源（`R.drawable.selector_video_item`、`R.style.ThemeOverlay_WebHTV_GlassFocusRings`、
`R.string.home_keep` 等，共 24 个独占符号），只能移 7 个。

**口径遗漏**：我只查了 `src/leanback/` 这类**路径字符串**，没查 `R.*` 符号是否在两个变体都存在。

### 尝试二：7 个移入，3 个退回后仍有 4 个失败

7 个移入后双变体编译失败：

```
DanmakuApiOwnershipTest / OriginPostMergeRegressionTest / DanmakuSearchOrderTest
  → 程序包 com.fongmi.android.tv.ui.activity.VideoDanmakuOwnershipTest 不存在
```

这 3 个通过**全限定名继承** `VideoDanmakuOwnershipTest.SurfaceIsolation`，而该类留在
`testLeanback`。这是我的口径**第 4 次漏掉同一个维度**（测试之间的继承依赖）。

退回这 3 个后剩 4 个，编译通过，但 mobile 变体跑出 4 个新失败：

```
CacheSchedulerConvergenceTest::playbackResumedDuringCleanupIsNotPermanentProtection
PluginRowRenderTest::leanbackDetailLayoutAlsoHostsThePluginRow
ThemeDialogModeTest::saveDarkThenLightPersistsBothDirectionsAndReopensSelected
（+1）
```

这 4 个都是**行为测试**，在 leanback 下通过、mobile 下失败：缓存阈值差异、
断言 leanback 专属 layout 的 plugin row、主题持久化在 mobile 主题下的路径不同。
这类差异**静态分析看不出来**——与第一批 `ProductContractMobileTest` 同一类。

### 回滚

4 个全部退回 `testLeanback`。源集回到第一批之后的 **845 / 49 / 51**。

### 结论：4.5 的可移集合比静态分析给出的更小

| 源集 | 静态估算可移 | 实测可移 |
|---|---:|---:|
| `testMobile` | 59 | **58**（`ProductContractMobileTest` 退回） |
| `testLeanback` | 12–13 | **0**（7 个中 4 个行为失败，3 个编译失败） |

**`testLeanback` 侧在保留 flavor 维度的前提下没有可移测试。** 它的 49 个测试要么
引用 leanback 独有类（27 个）、要么语义敏感（9 个）、要么像上面这 7 个一样
「静态干净但两变体行为不同」。

### 教训（第 4 次记录同一个维度）

我的可移性判断口径已经四次漏掉同一类问题，每次都是「编译能过，跑测试才红」：

1. `ProductContractMobileTest` —— `Product.getDeviceType()` 的 mobile 契约；
2. 3 个继承 `VideoDanmakuOwnershipTest` 的测试 —— 测试间依赖；
3. `CacheSchedulerConvergenceTest` —— 缓存阈值按变体不同；
4. `PluginRowRenderTest` / `ThemeDialogModeTest` —— 断言 leanback 专属布局与主题路径。

**静态分析只能筛掉编译问题。判断「两变体行为是否一致」必须实测**，
而实测的成本是每批一轮双变体测试（约 5 分钟）。这意味着 4.5 的每个候选
都要付出这个成本，不能批量推进。

### 下一步（恰好一个）

`testLeanback` 侧停止（实测可移为 0）。若要继续推进 4.5，只能等 62 对同名类合入 `main`
（§4.8），那会同时消除 72 个真阻塞测试的依赖。这正是 `T8` 实测文档的结论。
