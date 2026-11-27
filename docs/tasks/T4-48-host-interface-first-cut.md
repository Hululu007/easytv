# T4-48：Host 接口第一刀——`rememberFocus` 抽成纯函数

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标与授权依据

阶段 3 卡在「slice 方法都读 Activity 实例状态，搬家必须改签名」。本批按
**§4.6.2 纪律 4** 的原话落地第一刀：

> **禁止 slice 持有 `Activity`**：构造参数必须是最小接口
> （如 `Host` 提供 `Context`、`Lifecycle`、快照状态回调），不是 `TmdbDetailActivity`。

**这不是新的产品决策**：纪律 4 已经写在方案里；小节六也明确「源码文本断言误红按分类处置」。
本批做的就是把纪律 4 用在最小的一处。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| Host 接口第一刀 | 一个方法从读 Activity 状态改为读参数 | **`rememberInlineControlFocus`** |
| `tmdb_detail_lines` | 只减不增 | **12,988 → 12,987** |
| `java_lines` | 只减不增（对照基线） | 基线 577,102 → **577,088**（-14） |
| 行为测试 | 新增且通过 | **+1**（mobile 6,231→6,232，leanback 6,043→6,044） |
| `guard.sh` / `--self-test` | rc=0 | rc=0 / rc=0 |
| `test-gate` 双变体 | rc=0 | rc=0（mobile 6,232 过 / leanback 6,044 过） |
| 双变体 `assemble*Debug` | 通过 | mobile 0m23s / leanback 0m15s |

## 三、本批的改动

### 3.1 抽出的纯函数

```java
// InlineQuickFocus
public static View rememberFocus(View container, View current, View previous) {
    if (container == null || current == null) return previous;
    return isInside(container, current) ? current : previous;
}
```

### 3.2 facade 只剩一行

```java
// 原：读 getCurrentFocus() 与 inlineControlsView()，做两步判断，写字段
private void rememberInlineControlFocus() {
    View focus = getCurrentFocus();
    if (focus != null && InlineQuickFocus.isInside((ViewGroup) inlineControlsView(), focus)) inlineControlFocus = focus;
}

// 现：只负责"取哪个容器"，判断与写入归工具类
private void rememberInlineControlFocus() {
    inlineControlFocus = InlineQuickFocus.rememberFocus(inlineControlsView(), getCurrentFocus(), inlineControlFocus);
}
```

**为什么这是 Host 接口的形状**：Activity 仍然知道「手机用 `detailControlHost`、
电视用 `playerControls`」（那是它的事实），但**判断逻辑与写入**不再在它身上。
后续把整个 inline 分量搬走时，slice 需要的就是这样一个 `rememberFocus(container, …)`
签名，而不是一个 `Activity` 引用。

### 3.3 新增行为测试

`InlineQuickFocusTest.rememberFocusKeepsPreviousOutsideTheControlBar` 覆盖三个分支：
容器缺失、焦点在容器内、焦点在容器外。

**`rememberInlineControlFocus` 零测试引用**（`T4-46` 已核），所以这次抽取
不触发任何源码文本断言——这是本轮第一次在**不改动任何测试**的前提下改变方法签名。

## 四、分量 #6 的处置进度

| 方法 | 状态 |
|---|---|
| `isInlineFullscreenHiddenPlaybackKey` | ✅ `T4-47` 抽出纯谓词，facade 委托 |
| `rememberInlineControlFocus` | ✅ 本批抽出纯函数，facade 委托（**签名已变**） |
| `isSamePendingInlinePlayback` | 待定：5 处引用里 4 处是内容断言（`indexOf` + `toggleBody.contains`） |
| `handleInlineFullscreenHiddenKey` | 纯委托，但是 3 条 C 类断言的**边界标记** |
| `handleInlineKey`（63 行） | 待 Host：读 `binding` + 3 个 `inlineState` 字段 |
| `handleInlineSeekKey` | 待 Host：写 `inlineState.keySeekTime`、`App.post(inlineKeySeekEnd)` |
| `toggleInlinePlayback` | 待 Host：读 `selectedEpisode`、调 `controller()/service()/player()` |
| `onSeeking` / `onSpeedUp` / `onSpeedEnd` | 待 Host：读 `binding.gesture*` 四视图 |

**已完成 2/10，且都建立了可复用的模式**：
1. 纯逻辑 → 纯静态函数（`T4-47`）；
2. 需要 Activity 状态 → 状态作为参数传入，Activity 只选来源（本批）。

## 五、后续 Host 接口的形态（已可推导）

剩下 6 个方法的依赖可以归成两类参数：

| 类别 | 内容 | 如何传 |
|---|---|---|
| **状态快照** | `inlineState.{fullscreen,keySeekTime,gestureSpeed,playbackPending,started,keySpeedChanging}`、`selectedEpisode` | 一个 `InlineSnapshot` 值对象（只读视图） |
| **能力回调** | `controller()`、`service()`、`player()`、`hideInlineControls()`、`setInlineSpeed()`、`App.post` | 一个 `InlineHost` 接口（Activity 实现） |

这两者合起来正是 §4.6.2 纪律 4 说的「最小接口」。

## 六、当前位置

分支 `master`，改动已通过双门禁与双变体构建，待提交。

## 七、下一步（恰好一个）

按本批确立的模式做 `isSamePendingInlinePlayback`：它是纯判断
（`inlineState.playbackPending && selectedEpisode != null && selectedEpisode.equals(episode)`），
可以抽成 `InlineQuickFocus`（或 `InlinePlaybackState`）里的静态函数。

但它有 4 处内容断言锁着 `toggleBody.contains("if (isSamePendingInlinePlayback(selectedEpisode)) return;")`，
需要同批把其中可迁的部分改成行为断言——这是本批模式的第三次应用。
