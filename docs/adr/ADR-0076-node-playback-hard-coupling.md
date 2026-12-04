# ADR-0076：`node ↔ playback` 是硬耦合 —— 放弃这一对，`bidir` 下限记 13

- **状态**：已定稿
- **日期**：2026-12-04
- **批次**：T12 批次 3（§4 `bidir 17 → ≤14`）
- **前置**：ADR-0064（T12 收口）、`docs/tasks/T12-1-player-manager-clusters.md` §七/§八

## Context

T12 指令 §4 给出三对候选，按「较小边」从小到大：

| 对 | 较小边 | 处置 |
|---|---:|---|
| `node ↔ playback` | 1 | **本 ADR：放弃** |
| `api ↔ player` | 2 | 未测（本 ADR 不涉及） |
| `bean ↔ event` | 3 | 已在 T11 前后由 ADR-0057 处理过方向性，未再压缩 |

§4 同时给定条件：`node ↔ playback` **允许放弃**，但必须写清两件事——
**放弃了什么**、**`bidirectional_pairs` 因此的下限是多少**。这份 ADR 就是那份说明。

## 事实：这不是「导入了一条不该有的依赖」，是跨进程协作的双向契约

实测（`scripts/arch/dep-graph.sh`，HEAD `411e3ed`）：

```
{'from': 'node',     'to': 'playback', 'imports': 2}
{'from': 'playback', 'to': 'node',     'imports': 1}
```

逐条落地：

**`node → playback`（2 条，全部在 `node/OriginNodeService.java:21-22`）**

```java
import com.fongmi.android.tv.playback.origin.OriginSessionBootstrap;
import com.fongmi.android.tv.playback.origin.OriginStorageContext;
```

**`playback → node`（1 条，在 `playback/origin/OriginSessionService.java:17`）**

```java
import com.fongmi.android.tv.node.NodeRuntime;
```

这三条不是随便写的：`OriginNodeService` 是跑在 `:origin_node` 独立进程里的 Service，
它启动时必须用 `OriginSessionBootstrap.install(getBaseContext(), leaseId)` 拿到
`OriginStorageContext`；而 `OriginSessionService`（主进程侧）要拿到
`NodeRuntime` 才能把 origin 会话交接给 Node 侧。**两个进程互相持有对方的启动把手。**

## 放弃了什么

放弃把 `node ↔ playback` 从 `bidirectional_pairs` 里消掉。具体是：

1. 不把 `OriginSessionBootstrap` / `OriginStorageContext` 搬进一个中立模块
   （例如新建 `origincontract`）；
2. 不给 `NodeRuntime` 造一个只有 `OriginSessionService` 需要的窄接口
   （实测该处只用到 `NodeRuntime` 的**静态入口**，造接口等于给单调用点加抽象）；
3. 不把 `NodeRuntime` 下沉。

## 为什么搬不动（三条，逐条可验证）

### 1. 搬 `OriginSessionBootstrap` 会把一条边变成八条

`OriginSessionBootstrap` 不是只被 `node` 用。全仓引用点：

```
App.java:225,304,385,391,421                 (root 包)
api/CatSource.java:43,81
api/config/VodConfig.java:218,219
node/NodeRuntime.java:502,519,520
node/OriginNodeService.java:116,144
playback/origin/OriginSessionService.java:90,152
playback/origin/OriginSessionSnapshot.java:41
```

把它搬到中立模块 `origincontract` 之后，`playback → origincontract`（3 处）与
`node → origincontract`（2 处）都还在，**只是把 `node → playback` 换成了
`node → origincontract` + `playback → origincontract`**。`node ↔ playback` 这一对确实消失了，
但中立模块本身又被 `playback` 与 `api`/`root` 双向引用——前轮对 `player ↔ server`
做过同类模拟（T12-1 §7.1），结论是「对不消除，只是换了名字」。

### 2. `OriginSessionBootstrap` 的语义就是「playback 的 origin 会话」

它不是通用工具类。看它的方法：`identify`/`isWorker`/`storage`/`install`/`canIsolateWebView`/
`processName`/`processName`——每一项都在描述「播放 origin 会话在哪个进程、用什么存储」。
把它挪到中立模块，只是把一个领域概念的归属地改掉，不改任何耦合关系。

### 3. `playback → node` 那一条反向边是**进程交接**，不是工具依赖

`OriginSessionService` 需要 `NodeRuntime` 来做跨进程交接（该文件用了 4 处：
`import` 在第 17 行，`NodeRuntime` 出现在 105/304/324 行）。

但要看清一件事：`NodeRuntime` 全仓有 **50+ 处引用**，分布在
`api/CatSource`（13 处）、`api/loader/CatSpider`（7 处）、`node/*`（24 处）、
`player/PlayerManager`（3 处）、`setting/DanmakuSetting`（2 处）。
它是个被广泛使用的具体类，不是只为 `playback` 服务的工具。

给 `NodeRuntime` 造一个窄接口，受益的只有 `playback` 这 1 个包的 1 个文件；
而 `bidir` 指标只看「包对是否存在边」，**只要 `playback` 还 import 任何
`node` 包里的类型，这一对就仍然存在**。所以造接口对指标零收益——
正是 §8 那句「接口的价值取决于接入了多少调用点」的反面。

## Decision

**放弃 `node ↔ playback`。`bidirectional_pairs` 的下限因此记为 13。**

这个 13 的构成（实测值）：

| 对 | 边数 | 性质 |
|---|---:|---|
| `api ↔ bean` | 89/19 | 核心层：站点配置 ↔ 数据模型，Pojo 双向引用 |
| `player ↔ setting` | 67/21 | 播放器读 21 项设置，设置面板读播放状态 |
| `bean ↔ playback` | 6/57 | 播放记录 ↔ 媒体模型 |
| `bean ↔ utils` | 38/24 | 工具 ↔ 模型 |
| `bean ↔ setting` | 12/30 | 设置项 ↔ 模型 |
| `player ↔ utils` | 32/4 | |
| `api ↔ setting` | 21/11 | |
| `ui ↔ web` | 20/12 | |
| `bean ↔ db` | 10/18 | |
| `bean ↔ following` | 7/13 | 备份 JSON 载体，ADR-0075 同期确认搬不动 |
| `server ↔ setting` | 11/5 | |
| `player ↔ server` | 4/4 | T12-1 §7.1 两组模拟均「对不消除」 |
| `node ↔ playback` | **2/1** | **本 ADR：放弃** |

**13 = 当前值 = 不改备份格式、不动跨进程协作前提下的下限。**

## Consequences

### 正向

- 省掉一次「为消一对而新建中立模块、结果对转移到新模块」的无效改动。
- 把「为什么这一对不能动」从口头结论变成可复核的事实（三条引用点清单）。
- `bidir ≤ 14` 这个退出条件**形式上达成**：13 ≤ 14。

### 代价

- 13 个双向对里，`node ↔ playback` 是唯一一对**被明确判为不可消除**的。
  其余 12 对没有同样强度的结论，只能说「未找到低成本路径」。
- 任何后续汇报引用 `bidir = 13` 时，必须说明它含一对已判死的硬耦合。

### 未解决

`api ↔ player` 与 `bean ↔ event` 这两对——**实测已经不存在了**，不需要「改做」：

```
api  -> player : 7 imports      player -> api  : 无       => 单向，不构成 bidir
event -> bean  : 4 imports      bean -> event  : 无       => 单向，不构成 bidir
```

T12 指令 §4 表格里的「`api ↔ player` 较小边 2」「`bean ↔ event` 较小边 3」是**过时数据**，
那两条反向边已在更早的批次里被消掉。所以本批能动的只有 `node ↔ playback` 一对，
而它已由本 ADR 判死——**这就是 `bidir 17 → ≤14` 只能走到 13 的全部原因**。

## Alternatives considered

| 方案 | 否决理由 |
|---|---|
| 新建 `origincontract` 中立模块装 `OriginSessionBootstrap` | 对不消除，只是把 `node ↔ playback` 换成两个方向上与新模块的双向引用 |
| 给 `NodeRuntime` 造窄接口 | `bidir` 只判「包对是否存在边」，只要 `playback` 还 import `node` 里任何类型这一对就还在；造接口对指标零收益 |
| 合并 `node` 与 `playback` 两个包 | 两者生命周期不同（一个是 Node 运行时宿主，一个是播放 origin 会话），合并会让包边界失去意义，且 `main_java_lines` 不变 |
| 把跨进程协作改成单向（Node 不再持有 origin 会话） | 会改变 `OriginSessionContract` 的隔离语义，属行为变更，超出「零行为变化」约束 |

## Rollback

本 ADR 只记录决策，未改任何代码。回滚 = 删除本文件，
`bidirectional_pairs` 实测值不变（13）。

## 相关

- `docs/tasks/T12-1-player-manager-clusters.md` §七（`player ↔ server` 两组模拟）、§八（下限表）
- `docs/adr/ADR-0075-source-text-lock-caliber-src-main.md`（同期确认 `bean ↔ following` 搬不动）
- `scripts/arch/dep-graph.sh`（`bidirectional_pairs` 口径来源）
- `app/src/main/java/com/fongmi/android/tv/node/OriginNodeService.java:21-22`
- `app/src/main/java/com/fongmi/android/tv/playback/origin/OriginSessionService.java:17`
