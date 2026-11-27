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
