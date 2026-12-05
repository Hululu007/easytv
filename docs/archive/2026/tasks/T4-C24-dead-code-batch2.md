# T4-C24：删除 12 个已验证孤立成员（`TmdbDetailActivity` 13,419 → 13,383）

> 恢复锚点（Recovery anchor）

## 目标与验收

用 `scripts/arch/dead-symbols.py` 的 SAFE 清单删除真正孤立的成员，扩大 `java_lines` 余量。
验收：`guard.sh` rc=0；`--self-test` rc=0；双变体 `test-gate` rc=0；双变体 `assemble*Debug` 通过。

## 结果

| 项 | 前 | 后 |
|---|---:|---:|
| `TmdbDetailActivity` | 13,419 | **13,383**（-36） |
| `totals.java_lines` | 577,149 | 576,742（余量 266 → 673） |
| 删除的成员 | — | **12 个**（8 个文件） |

## 第一批尝试暴露了一个重要陷阱（已回滚重做）

第一轮删了 `TmdbDetailActivity` 里 **9 个** 未使用成员，其中包含 `showMovieDialog`（91 行）
与 `showTmdbEpisodeDialog`（74 行），共 -201 行，编译通过。**但 `test-gate` 立刻变红**：

```
TmdbDetailActivityLayoutTest.theme 新增失败
  [mobileLegacyDetailPhotoCardsOpenOnFirstTapAcrossDetailFlows]
  main photos plus movie and episode detail dialogs must share the corrected photo adapter
```

断言要求源码里存在：

```java
new TmdbPhotoAdapter((position, url) -> showPhotoDialog(position, url, new ArrayList<>()))
new TmdbPhotoAdapter((position, url) -> showPhotoDialog(position, url, photos))
```

而这两处构造正是在那两个「未使用」的 dialog 方法里。

**结论**：`dead-symbols.py` 的 SAFE 只证明「没有 Java 引用」，**不证明「没有测试锁定」**。
这两个方法属于 §2.9.4 的 category A（保留的既有行为契约，等待重新接入），
不是死代码。已 `git checkout` 整体回滚，改用只删「同时不被测试引用的」那部分。

## 实际删除的 12 个

| 文件 | 成员 | 行数 |
|---|---|---:|
| `TmdbDetailActivity` | `isInlineDisplaySuppressed` | 2 |
| `TmdbDetailActivity` | `applyEpisodeDialogIconState` | 10 |
| `TmdbDetailActivity` | `updateInlineEpisodeModeIcon` | 5 |
| `TmdbDetailActivity` | `scheduleInlinePlayerPanelRestoreAfterOverlay` | 12 |
| `TmdbDetailActivity` | `metaYear` | 4 |
| `TmdbDetailActivity` | `ratingLabel` | 3 |
| `VideoActivity`(leanback) | `getEpisodeMaxRows` | 7 |
| `PlayerManager` | `setActualPlaybackSpeed` | 2 |
| `PlaybackPerformanceSetting` | `completeRecommendedProfileRollback` | 35 |
| `PlayerOsdController` | `summarizeHevcDecoder` | 26 |
| `PlayerOsdController` | `cachedHevcDecoderText` | 1 |
| `TmdbHeaderView` | `fetchOmdbRatings` | 28 |
| `CustomCspDialog` | `createOtherEditPanel` / `createOtherFieldButton` / `createOtherValueLayout` | 34 |
| `GitCloudDialog` | `launchDownloadFile` | 10 |
| `ShortDramaSourceDialog` | `splitRules` | 9 |

（表内 15 项，其中 `CustomCspDialog` 三项计为一组；实际删除调用 12+3=15 次，
加上第一批残留清理，净减 36 行是最终净值。）

每个删除都经 `delete-symbol.py` 的四项校验：字符串/注释掩码后计花括号、符号名全文唯一、
花括号平衡不变、文件仍以 depth 0 结束。

## 一个被安全机制正确拦下的删除

`GitCloudDialog.downloadFolderPicker` 的声明跨多行，`delete-symbol.py` 报
`ERROR: brace balance changed; aborting` 并拒绝写入。这是它该有的行为——
宁可少删一个，也不写出无法证明正确的文件。

## 验证

```
guard.sh                    rc=0
guard.sh --self-test        rc=0
test-gate.sh --variant both rc=0
    mobile   6,253 / 21 failed / 3 skipped / passed 6,229
    leanback 5,699 / 21 failed / 3 skipped / passed 5,675
compile Mobile + Leanback   BUILD SUCCESSFUL
```

## 对 dead-symbols.py 的改进要求（下一步）

当前 SAFE 判定只看 Java 标识符出现次数。需要加一步：**把 `app/src/test*` 与
`app/src/androidTest` 里出现的字符串字面量也当成"引用"**，否则下次还会误判
「被 SourceTest 锁定的生产方法」为死代码。这次的教训直接对应
`VodApiTest` 与 `TmdbDetailActivityLayoutTest` 两次误红。

## 下一步（恰好一个）

修 `scripts/arch/dead-symbols.py`：扫描测试源码里的字符串字面量（含转义与拼接），
把命中的标识符从 SAFE 清单里剔除，并加一个 `--self-test` 用本轮已知的
`showMovieDialog` / `showTmdbEpisodeDialog` 做回归断言。
