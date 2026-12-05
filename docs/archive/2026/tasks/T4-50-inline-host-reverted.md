# T4-50：`InlineHost` 试做并**回滚**——匿名适配器比搬走的逻辑还长

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

按上批计划引入 `InlineSnapshot` + `InlineHost`，把 `toggleInlinePlayback`（13 行）
与 `handleInlineKey`（63 行）搬出 `TmdbDetailActivity`。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| `InlineHost` 引入 | 嵌套进已有文件（不新建） | 做到了（`InlinePlaybackState.Host`） |
| `toggleInlinePlayback` 整体搬走 | 逻辑移出 | 做到了，**但净增 14 行，已回滚** |
| `tmdb_detail_lines` | 只减不增 | **12,987**（回滚后持平） |
| `java_lines` | 只减不增（对照基线） | 基线 577,102 → **577,101**（-1） |
| 行为测试 | 新增且通过 | **+1**（mobile 6,233→6,234，leanback 6,045→6,046） |
| `guard.sh` / `--self-test` | rc=0 | rc=0 / rc=0 |
| `test-gate` 双变体 | rc=0 | rc=0（mobile 6,234 过 / leanback 6,046 过） |
| 双变体 `assemble*Debug` | 通过 | mobile 0m23s / leanback 0m14s |

## 三、做到了什么，为什么又撤了

### 3.1 完成了的

1. **`InlinePlaybackState.Host` 嵌套接口**（15 个方法）——不新建文件，`java_files` 保持 2700；
2. **`toggleInlinePlayback` 的完整逻辑搬进 `InlineQuickFocus`**，签名
   `toggleInlinePlayback(Host host, boolean reconnectBusy, boolean samePending)`；
3. **`TmdbDetailActivity` 的匿名 Host 适配器**（20 行）实现全部 15 个方法；
4. facade 侧只剩 2 行调用。

### 3.2 为什么回滚

实测 `tmdb_detail_lines`：

```
搬之前  12,987
搬之后  13,001   ← +14
```

**搬走的逻辑是 13 行，补上的匿名适配器是 20 行。**

匿名类里每个方法都是一行转发：

```java
@Override public androidx.media3.session.MediaController controller() { return TmdbDetailActivity.this.controller(); }
@Override public boolean hasMedia() { return player() != null && !player().isEmpty(); }
...15 个
```

这 15 行转发**没有产生任何架构收益**：slice 拿到了 Host，但 Host 的每一项都是
Activity 自己在做的事，环没有断开、依赖没有减少、可测性没有提高（Host 的每一项都要
mock 才能测 slice，而 slice 现在的逻辑仍然要真实的 controller/service/player）。

**判据**：这一步让 `tmdb_detail_lines` 上升 14 行、`java_lines` 上升约 100 行，
换来的只是一个「把 Activity 的转发集中到一个匿名类」的中间层。
按「指标单调下降」的硬指标，这是负收益，应当撤回。

### 3.3 保留了什么

`InlineQuickFocus.shouldSkipInlineToggle(playerMode, reconnectBusy, samePending)` ——
`toggleInlinePlayback` 前三个早退条件的纯函数化，**净减 2 行**（3 行 if 变 2 行调用），
且可被单测直接覆盖。facade 其余分支保持原样。

## 四、顺带撞到门禁的一个真实拦截

加 Host 时我在接口里写了：

```java
com.fongmi.android.tv.player.PlayerManager player();
```

`guard.sh` 立刻判红：

```
offenders.player_manager_files: 49 > ceiling 48
```

改成 `hasMedia()` / `isPlaying()` / `play()` / `pause()` 四个窄方法后通过。
**这是门禁第一次拦下「为了抽象而扩大依赖面」——正是它该做的事。**

但随后发现：连注释里出现 `PlayerManager` 字样也会被计入（`metrics.sh` 用的是
`code_only` 之前的原文？实际是 `PLAYER_MANAGER_RX` 匹配注释里的类名）。
把注释改掉后恢复 48。

## 五、这一批教了什么

**「引入接口」不是自动的收益。** 前三批（`T4-47`/`T4-48`/`T4-49`）成功是因为：

| 批 | 手法 | 为什么有收益 |
|---|---|---|
| T4-47 | 纯谓词进工具类 | 判定可测，facade 行数持平或下降 |
| T4-48 | 状态作参数 | 判断与写入搬走，facade 縮短 |
| T4-49 | 纯谓词进工具类 | 同上，无适配器成本 |
| **T4-50** | **Host 接口 + 匿名适配器** | **适配器 20 行 > 搬走 13 行** |

**判别条件**：只有当「搬走的逻辑行数 > 适配器行数」时，Host 接口才值得。
按这个判据，`handleInlineKey`（63 行）是下一个合理的候选——搬走 63 行、
适配器若仍是 20 行，净减 43 行。

## 六、当前位置

分支 `master`，改动已通过双门禁与双变体构建，待提交。
`InlineHost` 已回滚，`InlinePlaybackState` 恢复原状。

## 七、下一步（恰好一个）

`handleInlineKey`（63 行）满足「搬走行数 > 适配器行数」的判据（63 > 20）。
它需要 Host 提供 `binding.gestureSeek`、`backFromInlineFullscreen()`、
`checkInlineNext()`、`handleInlineControlFocusKey()`、`handleInlineSeekKey()`、
`hideInlineControls()`、`hideInlineGestureOverlays()`。

按本批判据先估算：这 7 项转发约 7 行，加上已有的 15 项适配器约 22 行
< 63 行 → **净减约 41 行，值得做**。

但 `handleInlineKey` 有 10 处测试引用（`T4-46` 记录），其中多处是
「方法声明在其中、按顺序做边界标记」，搬走后需要同批改这些断言。
