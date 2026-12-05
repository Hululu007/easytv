# T4-C19：`db↔playback` 手工移植（37 → 36）

> 恢复锚点（Recovery anchor）

## 目标与验收

把 `playback.PlaybackConfigIdentity` 里 11 个实测无状态的地址哈希成员搬到
`utils.PlaybackAddressIdentity`，使 `db` 不再依赖 `playback`，从而剪掉 `db↔playback` 这一对。

**验收**：`bidirectional_pairs` 下降；`guard.sh` rc=0；`--self-test` rc=0；
双变体 `test-gate` rc=0；双变体 `assemble*Debug` 通过；不新增任何双向对。

## 结果

| 项 | 前 | 后 |
|---|---:|---:|
| `deps.bidirectional_pairs` | 37 | **36** |
| `totals.java_lines` | 576,985 | 577,032（+47，余量仍 383） |
| `db → playback` import | 1 处 | **0** |
| 新增双向对 | — | **0** |

## 搬迁的成员（11 个，全部实测无状态）

`keyForUrl`、`configType`、`canonicalize`、`normalizePath`、`normalizePercentEncoding`、
`keysFor`、`material`、`isUnreserved`、`sha256`、`safe`、`CanonicalAddress`。

搬迁依据（上一批实测）：这 11 个成员不引用 `KEY_CACHE`、`NAME_CACHE`、`CACHE_LOCK`、
`VodConfig`、`Config` 任何一项，是同输入同输出的纯函数。进程内缓存留在
`PlaybackConfigIdentity`，由它委托。

## 为什么这次能成，上次不能

上次失败**不是设计问题**，是我用一串临时脚本批量改写新文件、每步都不编译：
去缩进时连类体缩进一起吃掉 → 补缩进脚本又给每个方法体行都加缩进、插空行打散
`for`/`if` 块 → 还踩了两次编码坑和一次 `public public static`。

这次按用户要求改成**手写 + 分段编译**：

| 段 | 动作 | 编译结果 |
|---|---|---|
| 1 | 手写 `utils.PlaybackAddressIdentity`（不动原文） | ✅ SUCCESSFUL 35s |
| 2 | `PlaybackConfigIdentity` 改委托、删已移成员、清死 import | ✅ SUCCESSFUL 39s |
| 3 | `Migrations` 改用 `utils`，`db` 不再 import `playback` | ✅ SUCCESSFUL 1m9s |

每段之间都跑 `:app:compileMobileArm64_v8aDebugJavaWithJavac`，出错立刻定位到具体行。

## 验证

```
guard.sh                    rc=0（prune 后无提示）
guard.sh --self-test        rc=0
test-gate.sh --variant both rc=0
    mobile   6,253 / 21 failed / 3 skipped / passed 6,229
    leanback 5,699 / 21 failed / 3 skipped / passed 5,675
assemble MobileArm64_v8aDebug + LeanbackArm64_v8aDebug  BUILD SUCCESSFUL 2m17s
dep-graph.sh                36 对，db<->playback 不在列表
grep db/ import playback    无
```

## 未解决风险

- `PlaybackAddressIdentity` 现在是 `public`，且 8 个成员从 `private` 提升为 `public`
  （`material`/`sha256`/`safe`/`isUnreserved`/`keysFor`）。提升是跨包调用的必然代价，
  但 `sha256`/`safe` 这种通用名进入 `utils` 公共面后，未来容易被别的包误用。
  若后续要收紧，正确做法是让 `PlaybackConfigIdentity` 只暴露 `keyForUrl`/`allAddressKeys`，
  其余仍留私有（需要把 `material`/`sha256` 挪回或包一层）。
- `PlaybackConfigIdentity` 保留了 5 个一行转发（`keyForUrl`、`configType`、
  `strictAddressKeys`、`endpointMatchKeys`、`hostMatchKeys`）。这是为了让另外 14 个
  调用点不必改，属于有意的过渡层；后续可以逐个调用点直接指向 `utils` 再删转发。

## 下一步（恰好一个）

挑下一对最低反向边的环做同样评估。当前 36 对中最便宜的是 `bean↔history`（1 条反向边，
`bean/History.java` → `history.HistoryDisplayPolicy`），但上一批已实测该 reverse edge 是
真依赖（`HistoryDisplayPolicy` 自身依赖 `playback`/`title`/`ui`，搬进 `bean` 会把 1 条边
换成 3 条），因此下一顺位是 `api↔playback`（2/10）或 `api↔server`（2/13）。
