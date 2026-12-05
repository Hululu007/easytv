# T4-55：`InlineSnapshot` 的实测边界——只读 `inlineState` 的方法只有 **1 个**（1 行）

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

按 §4.6.2 纪律 4 的授权，定义 `InlineSnapshot` 承载 `inlineState` 只读字段，
把分量 #1 中**只读 `inlineState`** 的方法整体搬出 `TmdbDetailActivity`。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| 符合条件的方法 | 全部搬出 | **只有 1 个，1 行** |
| `tmdb_detail_lines` | 实质下降 | **未变（12,947）** |
| `java_lines` | 只减不增 | 试做后 **+4，已回滚** |
| `guard.sh` / `--self-test` | rc=0 | rc=0 / rc=0 |

## 三、筛选结果：只有 1 个方法真正只读 `inlineState`

条件：零方法调用 + 只触及 `inlineState` + 不写它。

| 方法 | 行数 | 触及字段 | 是否只读 `inlineState` |
|---|---:|---|---|
| `isInlinePlayerCurrentMediaReady` | 3 | `playerMediaReady` | ✅ **是** |
| `isAutoPlayMode` | 3 | 无 | ❌ 读 `getIntent()` |
| `hasInlineVideoSize` | 3 | 无 | ❌ 读 `service()`/`player()` |
| `focusStroke` | 3 | 无 | ❌ 传 `this` 给 `ThemeController` |
| `focusRingWidthPx` | 3 | 无 | ❌ 读 `getResources()` |

**合计 15 行，真正符合的只有 1 个、1 行有效载荷**（`return inlineState.playerMediaReady;`）。

## 四、试做的结果：净增 4 行

按计划做：

```java
// InlinePlaybackState —— 只读访问器
public boolean mediaReady() {
    return playerMediaReady;
}

// TmdbDetailActivity —— 一行委托
private boolean isInlinePlayerCurrentMediaReady() {
    return inlineState.mediaReady();
}
```

实测：

```
java_lines  577,101 → 577,106   (+4)
tmdb_detail_lines  12,947 → 12,947  (未变)
```

**新增 3 行访问器 + 1 行委托替换 1 行字段读取 = 净增 4 行，零收益。**

已回滚（`git checkout` 两个文件），指标恢复 577,101 / 12,947。

## 五、这印证并细化了 `T4-50` 的判据

`T4-50` 的判据是「搬走行数 > 适配器行数」。本批是它的**下界情形**：

| 情形 | 搬走 | 适配器 | 结果 |
|---|---:|---:|---|
| `toggleInlinePlayback`（T4-50） | 13 | 20（匿名类） | 净增 14，回滚 |
| **`isInlinePlayerCurrentMediaReady`（本批）** | **1** | **4** | **净增 4，回滚** |
| 4 个纯解析方法（T4-52） | 37 | 24 | 净减 13，可做 |

**新增的量化边界**：一个方法的「有效载荷」必须大于「访问器 + 委托」的开销。
对 1 行的字段读取，任何抽象都是亏损；对 10 行以上的纯逻辑，抽象才开始回本。

## 六、为什么「只读 `inlineState`」这个集合这么小

`inlineState` 有 49 个字段（`InlinePlaybackState` 153 行），但**读它的方法几乎都同时
读别的**。分量 #1 里 `inlineState` 被引用 18 次，但没有一个方法是「只读它、不干别的」。

原因：`inlineState` 里的字段是**播放状态机变量**（`fullscreen`/`started`/`playbackPending`/
`keySeekTime`），任何有意义的判断都要与 `binding`、`player()`、`isInlinePlayerMode()`
联合使用。**单独的 `playerMediaReady` 是唯一的纯标志位。**

这解释了为什么「状态先动、方法后动」在执行层面失效：状态搬进了 `InlinePlaybackState`，
但方法无法只依赖状态——它们依赖的是「状态 + 视图 + 播放器」三元组。

## 七、当前位置

分支 `master`，本批只新增本文档，待提交。
`tmdb_detail_lines` 12,947、`java_lines` 577,101、`pairs` 20 均未变。

## 八、结论与下一步

**`InlineSnapshot` 在当前代码里没有可承载的方法集合。** 定义它是空壳：
1 个方法的集合不需要快照对象，直接传 `boolean` 就够了，而传 `boolean` 与
直接读字段等价（净增 4 行）。

阶段 3 在现有授权下的可执行边界就是 `T4-52` 的 4 个纯解析方法，
`tmdb_detail_lines` 从 13,156 到 **12,947**（-209，-1.6%）。

再往下只有**状态对象化**（把 21 个字段打包成值对象、改 300+ 处读写点），
那是 `ADR-0013` 登记为本轮不追求的路径。

下一步应向用户确认是否授权状态对象化；在获得授权前，
阶段 3 的可执行工作已穷尽，我会转向其他未关闭项。
