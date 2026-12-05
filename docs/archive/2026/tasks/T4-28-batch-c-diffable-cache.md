# T4-28：批次 C 续剪——25 → 23（Diffable 下沉 + 缓存清理反置）

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

批次 C 具名退出标准 `deps.bidirectional_pairs` ≤ 20。上批 `28adb43` 到 25，
本批继续到 23。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| `deps.bidirectional_pairs` | ≤20；本批须单调下降 | **25 → 23** |
| `totals.java_lines` | 只减不增（对照基线） | 577,102 基线 → **576,982**（-120）；上批末值 576,966，本批 +16 |
| `guard.sh` | rc=0 | rc=0 |
| `guard.sh --self-test` | rc=0 | rc=0（6/6 捕获） |
| `test-gate.sh` 双变体 | rc=0 | rc=0（mobile 6,229 过 / leanback 6,040 过，各 21 已知） |
| 双变体 `assemble*Debug` | 通过 | mobile 2m09s（47.1MB）/ leanback 1m39s（44.7MB） |
| `approved-drift.json` | 只减不增 | 0 条 |
| `debt-baseline.pinned.json` | 不得触碰 | 未触碰（52） |

## 三、断掉的两对

### `bean ↔ impl`（12 → 0）

12 条里 11 条是同一个 `Diffable<T>` 接口（`isSameItem` / `isSameContent`），零依赖。
它被 11 个 bean 和 2 个 ui 适配器实现，搬到 `bean` 后 `ui→bean` 已有 213 条边，净断 11 条。

第 12 条是 `Backup` 里的 `new Callback()`。给它加 `VodConfig.load()` 无参重载，
`Backup` 不再构造 `impl.Callback`。

### `cache ↔ player`（4 → 0）

这不是「耦合」，是**内存回收的调用方向倒置**：`cache` 是策略/调度层，`player` 拥有实际缓存。
之前 `CacheCleanupManager` import 了三个 player 类去调它们的 `clearCache`，而
`MediaSourceFactory` 又 import 了四个 cache 类——环完全由「谁在什么时候释放内存」构成。

断法：`CacheCleanupManager` 内嵌一个 12 行的注册表（`onClear` / `onEnforceCapacity` +
两个 `ConcurrentHashMap`），三个 player 类各自在静态块里注册自己的清理函数。

**为什么内嵌而不新建文件**：`java_files` 已经在 2701 的上限上，新建一个
`CacheOwnerRegistry.java` 会直接判红。

## 四、本批的一个诚实说明

`java_lines` 相对基线是 **-120**（577,102 → 576,982），但相对上批末值 **+16**。
原因是我为了断环新增了 3 个静态注册块 + 1 个注册表 + 1 个无参重载。我尝试用
`dead-symbols.py` 回收，但它本轮给出的候选经复核**全部是假阳性**：

- `GitCloudDialog.downloadFolderPicker/downloadFilePicker` —— 字段没人读，但
  `registerForActivityResult(...)` 的**注册本身是副作用**，删了会丢功能；
- `MpvPlayer` / `IjkMediaPlayer` 的成员 —— vendored IJK fork 源码与播放层，按红线不碰；
- 我自己写的「排除定义行」扫描器把 `onClear`、`applyConfiguredLimits` 这些
  有真实调用方的方法也报成死的（方法引用 `::onClear` 与跨变体调用它识别不了）。

**结论：本批不做强行回收。** 相对基线仍是单调下降，这是唯一可核验的口径。
把上批「低于基线 136 行」的余量当成必须继续消耗的预算，是错误的记账方式。

## 五、仍为结构性终点的 23 对

`node↔playback`（NodeRuntime 双向纠缠）、`api↔player`（剩 2 条真实 `Source.get()`）、
`api↔web`（`WebHomeExtensionRegistry` 依赖 `api.config.VodConfig`）、
`bean↔event`（事件携带 bean 载荷）、`player↔setting` / `player↔ui`
（`Setting` 门面化未做）。距 ≤20 差 3 对。

## 六、当前位置

分支 `master`，改动已通过双门禁与双变体构建，待提交。

## 七、下一步（恰好一个）

提交本批。剩余最可行的是 `player↔server`（4/4）与 `setting↔utils`（8/4）：
两者都可能是「持有者倒置」而非真耦合，先查 `server` 侧拿 `player` 做什么。
