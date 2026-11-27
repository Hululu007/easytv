# T4-27：批次 C 续剪——32 → 25（本轮第二段）

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

批次 C 具名退出标准 `deps.bidirectional_pairs` ≤ 20。上一批 `19c6bf6` 到 26，
本批继续断到 25，并修正两个方法学问题。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| `deps.bidirectional_pairs` | ≤20；本批须单调下降 | **26 → 25** |
| `totals.java_lines` | 只减不增 | **577,015 → 576,966**（-49） |
| `guard.sh` | rc=0 | rc=0 |
| `guard.sh --self-test` | rc=0 | rc=0（6 项注入全捕获） |
| `test-gate.sh --variant both` | rc=0 | rc=0（mobile 6,229 过 / leanback 6,040 过，各 21 已知） |
| 双变体 `assemble*Debug` | 通过 | mobile 1m00s / leanback 0m48s |
| `approved-drift.json` | 只减不增 | 0 条 |
| `debt-baseline.pinned.json` | 不得触碰 | 未触碰（52） |

## 三、断掉的边

### `server ↔ service`

根因是**持有者倒置**：`PlaybackService` 是「被注册的对象」，却要去 import `Server`
才能把自己注册进去。把 `live handle` 的持有权还给 `PlaybackService`（
`current()` / `publish()` / `unpublish()`），`Server` 的 `getService/setService/clearService`
改成三个转发方法。`server → service` 的 4 处读方（`Action`、`Media`、`HomeWebBridge`、
`AppExitCoordinator`）一行不用改。

另外把 `ManageService`（整个类的职责就是启停管理页）从 `service` 搬进 `server`，
Manifest 的 `android:name` 同步改。

### `api → player`（部分）

`DanmakuUrlPolicy` 零项目 import（纯 `java.net` URL 判定），搬到 `utils`；
`api→utils` 已有 34 条边，`player→utils` 也有，所以是 1 边换 0 边。测试同步搬到
`test/utils`。剩下 2 条 `Source.get()` 是真实的播放源分发职责，不动。

## 四、本轮修正的两个方法学问题

### 4.1 用「最小方向边数」排序是对的，但要看该方向的**文件数**而非边数

`api↔player` 标称 3/7，但 3 条里 2 条是同一个 `Source.get()`、1 条是 `DanmakuUrlPolicy`。
真正可搬的只有 1 个类。同理 `api↔web` 标称 3/6，但 `WebHomeExtensionRegistry` 依赖
`api.config.VodConfig`，搬进 `api` 会反向造环——**必须先看被搬类的 import 面**，
不能只看包级计数。

### 4.2 大段 `python` 字符串替换会静默吞掉类声明

本批 `PlaybackService` 被我的插入脚本吃掉了
`extends MediaLibraryService implements MediaLibrarySession.Callback, PlayerManager.Callback`，
编译报 29 个「方法不会覆盖超类型的方法」。**教训：改类声明附近的内容，用
`old_string` 精确匹配整行再替换，不要用「锚点 + 重建」拼接。**

## 五、仍为结构性终点的 25 对

- `node↔playback`：`NodeRuntime`（734 行）被 5 个 node 文件用，`OriginSessionService`
  又用 `NodeRuntime`；`OriginNodeService` 只被 `NodeRuntime` 用。任一侧搬动都反向造环。
  要断必须先抽 `NodeRuntime` 的 origin 子集，属于设计工作而非搬类。
- `api↔player`：剩 2 条 `Source.get()`，是播放源分发的真实职责。
- `api↔web`：`WebHomeExtensionRegistry` 依赖 `api.config.VodConfig`，搬进 api 反向造环。
- `bean↔event`：事件携带 bean 载荷，bean 发事件，方向本身双向。
- `player↔setting` / `player↔ui`：`Setting` 门面化（批次 2.1）未做，静态可达使环在
  编译期无法拆。

## 六、当前位置

分支 `master`，改动已通过双门禁与双变体构建，待提交。

## 七、下一步（恰好一个）

提交本批。批次 C 距 ≤20 还差 5 对，剩余候选按可行性排序为：
`bean↔impl`（12/4，`impl` 是接口包，多是反向可注入的回调）、
`cache↔player`（4/4，`CacheScheduler` 与播放器互相引用，可能是持有者倒置）、
`player↔server`（4/4）。
