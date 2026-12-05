# T4-29：批次 C 收敛在 23——三条剩余路线全部实测失败

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标与结论

批次 C 具名退出标准 `deps.bidirectional_pairs` ≤ 20。本批尝试把 23 剪到 ≤20，
**三条路线全部实测失败，未产生任何提交**（工作区已 `git reset --hard` 回 `7ef1b83`）。

这是本轮第一次「零改动批次」，失败原因必须记清楚，否则下一轮会重复尝试。

## 二、累计成果（已提交，可复核）

| 批次 | 提交 | pairs | 手法 |
|---|---|---:|---|
| C-32 | `065dcde` | 52 → 32 | 全部核查 + 台账 |
| C-26 | `19c6bf6` | 32 → 26 | 6 对：搬错包的类 + 4 处方向错误 |
| C-25 | `28adb43` | 26 → 25 | 持有者倒置（PlaybackService 句柄） |
| C-23 | `7ef1b83` | 25 → 23 | Diffable 下沉 + 缓存清理反置 |
| **合计** | | **52 → 23（-55.8%）** | |

## 三、本批失败的三条路线（逐条给硬数据）

### 3.1 `player ↔ server`（4/4）—— 两种走法都撞墙

**走法一：`server.proxy` 整体搬进 `player.proxy`。**

`server.proxy` 26 个文件（4,542 行）对 `server` **零依赖**，对外只依赖 `player`(1) 和
`setting`(1)，是个自足的代理引擎。搬进 `player` 后 `player↔server` 确实断了（23 → 22）。

但 `guard.sh` 判红：

```
extremes.max_package_lines: 97467 > ceiling 93299
```

`player` 原 92,940 + proxy 4,542 = 97,482，**超出包行数上限 4,168 行**。
这条 ceiling 不是能靠改基线绕过的（红线 5）。

**走法二：把 proxy 提成顶层包 `proxy`。**

`player` 回到 92,940 达标，但立刻造出**两个新环**：

```
deps.bidirectional_pairs: 2 item(s) not in pinned
    + ('player', 'proxy')
    + ('proxy', 'setting')
```

因为 proxy 依赖 `player.PlaybackRouteRegistry`，而 `player` 又要用它；proxy 依赖
`setting`，`setting` 的 `MultiThreadProxySetting` 又依赖 proxy。**净效果 23 → 25，更差。**

结论：`player↔server` 的 4 条边是「代理引擎住在 server、播放器住在 player」这个
**包划分问题**，不是调用方向问题。要断它必须先设计一个新的包边界（比如把
`PlaybackRouteRegistry` 也一起搬），那属于架构设计，不是批次 C 的搬类工作。

### 3.2 `setting ↔ utils`（8/3）—— 注入成本超过文件行数上限

`utils→setting` 的 3 条是 `GithubProxy`、`PermissionUtil`、`LoginStateSync` 读用户设置。
把它们改成「`setting` 侧注册、`utils` 侧持 `Supplier` 字段」技术上可行，也做到了 21 对。

但 `Setting.java` 因此涨到 1,691 行，**超过它的 ceiling 1,671**：

```
large_file:Setting.java: 1683 > ceiling 1671
large_file:LoginStateSync.java: 1607 > ceiling 1572
```

压缩尝试（接口改 lambda、全限定名改 import、把包装方法内联）后仍差 1–20 行。
**这三个类的行数预算是本轮最紧的约束**：`Setting` 只剩 16 行余量，
而一个完整的存储端口注册就要 11 行。

结论：要断这一对，必须先给 `setting` 包**减行**（例如把 9 个 login-state 访问器
从 `Setting` 搬到一个新类），但 `java_files` 已在 2,701 的上限，**无法新建文件**。
这是一个死锁：减行需要新文件，新文件被文件数上限挡住。

### 3.3 `bean ↔ event`（3/4）—— 事件总线的结构性双向

`History` 用 `RefreshEvent::history`（1 处方法引用），`Backup` 用 `ConfigEvent`/`RefreshEvent`。
反方向 `RefreshEvent` 带 `Vod` 载荷、`CastEvent` 带 `Config`/`Device`/`History`。

即使把 `History` 的那一处改成注入的 `Runnable`，`event→bean` 仍有 4 条，
因为**事件对象携带 bean 载荷是 EventBus 的设计本身**。要断只能让事件不带类型化载荷
（改成 `Object` 或 `Map`），那是**削弱类型安全换取包解耦**，与本方案的收益方向相反。

结论：真结构性终点，不予处理。

## 四、由此得到的判断

**批次 C 在本轮的实际下限是 23 对，不是 20。**

剩下 23 对按成因分三类，每一类的解法都不在「搬类」范围内：

| 类型 | 对数 | 代表 | 为什么搬类无效 |
|---|---:|---|---|
| 包划分问题 | ~8 | `player↔server`、`node↔playback` | 需要重新设计包边界，且受 `max_package_lines` 约束 |
| 静态单例双向 | ~6 | `player↔setting`、`player↔ui` | 要等 `Setting` 门面化（批次 2.1），本轮未做 |
| 事件载荷 | ~4 | `bean↔event`、`bean↔web` | 断环要牺牲类型安全 |
| 行数/文件数死锁 | ~3 | `setting↔utils` | 减行需新建文件，文件数已满 |
| 真实职责 | ~2 | `api↔player` 的 `Source.get()` | 不该断 |

要把 23 降到 20，**必须先解除两个资源约束之一**：
`java_files` 上限（腾出一个文件额度）或 `Setting.java` 的行数 ceiling。

## 五、当前位置

分支 `master`，HEAD `7ef1b83`，工作区干净，`guard.sh` 绿，`pairs = 23`。

## 六、下一步（恰好一个）

向用户上呈：批次 C 的 ≤20 目标被 `java_files` 上限与 `Setting.java` 行数 ceiling 双重
锁死，实测下限 23。需要用户裁决是（a）接受 23 并转入下一阶段，
（b）批准提高 `java_files` 上限以腾出分解 `Setting` 的文件额度，
还是（c）批准 `Setting` 门面化（批次 2.1）作为独立任务。
