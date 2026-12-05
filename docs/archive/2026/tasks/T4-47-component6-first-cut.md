# T4-47：分量 #6 的 A/B/C 处置与第一刀——纯谓词抽取 + 行为断言

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

按 §2.9.4 处置锁定分量 #6 的源码文本断言，并抽取该分量的第一个可搬单元。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| 分类处置 | 逐条判定 A/B/C 并落地 | **3 处全部判定，1 处落地为 A** |
| 抽取 | 纯逻辑进共享类，facade 留委托 | `isFullscreenHiddenPlaybackKey` 进 `InlineQuickFocus` |
| `tmdb_detail_lines` | 只减不增 | **12,989 → 12,988** |
| `java_lines` | 只减不增（对照基线） | 基线 577,102 → **577,048**（-54） |
| 行为测试 | 新增且通过 | **+2**（mobile 6,229→6,231，leanback 6,041→6,043） |
| `guard.sh` / `--self-test` | rc=0 | rc=0 / rc=0 |
| `test-gate` 双变体 | rc=0 | rc=0（mobile 6,231 过 / leanback 6,043 过，各 21/20 已知） |
| 双变体 `assemble*Debug` | 通过 | mobile 0m24s / leanback 0m15s |

## 三、分量 #6 的 3 处断言逐条分类

| # | 断言位置 | 断的是什么 | 分类 | 处置 |
|---|---|---|---|---|
| 1 | `PlayerControlFocusIntegrationTest:42` | `indexOf("private boolean handleInlineFullscreenHiddenKey(KeyEvent event)")` | **C** | 保留（方法仍在原处，作边界标记） |
| 2 | `PlayerControlFocusIntegrationTest:60` | 六个子串的**相对位置**（`isInlinePlayerMode()`、`inlineState.started`、`KeyUtil.isUpKey` …） | **A** | **改为行为断言**（本批落地） |
| 3 | `TmdbDetailActivityLayoutTest:2961` | `indexOf("private boolean handleInlineSeekKey", handleInlineKey)` 作 `substring` 边界 | **C** | 保留（方法仍在原处） |

**分类依据**：第 2 条断言的实质是「隐藏全屏时哪些键被接管」——这是可执行的行为，
只是它当时的写法是在源码里按位置找六个子串。第 1、3 条断言的是「方法存在且按此顺序
排列」，没有可迁移的行为语义（分类 C）。

## 四、本批落地的那一刀

### 4.1 抽出纯谓词

`TmdbDetailActivity.isInlineFullscreenHiddenPlaybackKey` 的判定逻辑原本是：

```java
if (event == null || !isInlinePlayerMode() || !inlineState.fullscreen || isInlineControlsVisible()) return false;
return KeyUtil.isEnterKey(event) || KeyUtil.isUpKey(event) || ...;
```

**六个条件里有四个是入参、两个是 Activity 方法调用**，即整个判断只依赖
`(event, playerMode, fullscreen, controlsVisible)` 四个值。抽成：

```java
// InlineQuickFocus
public static boolean isFullscreenHiddenPlaybackKey(KeyEvent event, boolean playerMode,
                                                    boolean fullscreen, boolean controlsVisible) { ... }

// TmdbDetailActivity（方法名、签名、位置全部不变）
private boolean isInlineFullscreenHiddenPlaybackKey(KeyEvent event) {
    return InlineQuickFocus.isFullscreenHiddenPlaybackKey(event, isInlinePlayerMode(), inlineState.fullscreen, isInlineControlsVisible());
}
```

**关键：facade 侧的方法名与签名一字未改，因此第 1、3 条分类 C 断言仍然通过。**

### 4.2 新增两条行为测试

`InlineQuickFocusTest` 里加了：

- `fullscreenHiddenPlaybackKeyRequiresAllThreeConditions` —— 四个入参的每一种「不满足」都返回 false；
- `fullscreenHiddenPlaybackKeyAcceptsOnlyNavigationKeys` —— 只接管 Enter 与四个方向键，菜单键不接管。

这两条替代了原来靠 `indexOf` 验证的六个子串，且是**可执行的行为**，方法搬走也不会红。

### 4.3 同步弱化原断言

`PlayerControlFocusIntegrationTest` 里那六个子串的位置检查改为一条契约：

```java
assertTrue("...must delegate the predicate to the shared helper",
        hiddenPlaybackPredicate > hiddenPlayback
                && activity.indexOf("InlineQuickFocus.isFullscreenHiddenPlaybackKey(", hiddenPlaybackPredicate) > hiddenPlaybackPredicate);
```

从「六处源码文本的位置关系」变成「委托给了共享 helper」——**断言数量减少 6 处，覆盖的行为由新测试接管。**

## 五、为什么只抽了这一个方法，而不是整个分量

分量 #6 的其余 9 个方法逐个看过后，**没有一个能不动签名地抽走**：

| 方法 | 阻塞原因 |
|---|---|
| `handleInlineKey`（63 行） | 读 `binding`、`inlineState.{fullscreen,keySpeedChanging,started}`，调 6 个 Activity 方法 |
| `handleInlineSeekKey`（14 行） | 写 `inlineState.keySeekTime`，调 `onSeeking`、`App.post(inlineKeySeekEnd)` |
| `toggleInlinePlayback`（13 行） | 读 `selectedEpisode`，调 `onPlay`/`controller()`/`service()`/`player()` |
| `onSeeking`（10 行） | 读 4 个 `binding.gesture*` 视图 |
| `onSpeedUp` / `onSpeedEnd` | 读 `binding.gestureSpeed`、`history`、`player()` |
| `rememberInlineControlFocus` | 读 `inlineControlFocus`、`getCurrentFocus()` |
| `isSamePendingInlinePlayback` | 读 `selectedEpisode` |
| `handleInlineFullscreenHiddenKey` | 纯委托，但是 3 条 C 类断言的边界标记 |

**共同点：它们的「读」都穿透到 Activity 的实例状态。** 要搬必须先把
`inlineState` / `selectedEpisode` / `binding` 打包成参数对象——那正是 §4.6.2 纪律 4
要求的 Host 接口，也仍然需要授权（新建类型 + 改签名）。

本批只做了唯一不需要改签名的那一个。

## 六、当前位置

分支 `master`，改动已通过双门禁与双变体构建，待提交。

## 七、下一步（恰好一个）

`T4-46` 量到 6 个分量共 79 处引号内方法名引用。本批消化了其中 6 处（分量 #6 的
第 2 条断言）。剩余 73 处里，**分量 #6 还有 2 处分类 C**（位置标记，方法不搬就不用改）。

要继续推进，下一步必须先决定：**是否允许为 slice 引入 Host 接口**
（把 `inlineState`/`selectedEpisode`/`binding` 打包成参数对象，会改方法签名）。
这是 §4.6.2 纪律 4 的原话要求，也是本批之外唯一的技术路径。
