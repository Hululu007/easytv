# T4-26：批次 C 续剪——6 对环一次断开（32 → 26）

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

批次 C 的具名退出标准是 `deps.bidirectional_pairs` ≤ 20。上一轮停在 32，全部对照表登记为
「结构性终点」。本轮实测证明其中 6 对不是终点，是真能剪的，已一次断完。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| `deps.bidirectional_pairs` | ≤20（阶段目标）；本批须单调下降 | **32 → 26** |
| `totals.java_lines` | 只减不增 | **577,102 → 577,015**（-87） |
| `guard.sh` | rc=0 | rc=0 |
| `guard.sh --self-test` | rc=0 | rc=0（6 项注入全部捕获） |
| `test-gate.sh --variant both` | rc=0 | rc=0（mobile 6,229 过 / leanback 6,040 过，各 21 已知失败） |
| 双变体 `assemble*Debug` | 通过 | mobile 1m34s / leanback 1m11s |
| `approved-drift.json` | 只减不增 | 仍 0 条 |
| `debt-baseline.pinned.json` | 不得触碰 | **未触碰**（pairs 仍 52） |

## 三、断掉的 6 对（逐对给机制，不是笼统「已优化」）

| 对 | 断法 | 为什么它曾是环而不是终点 |
|---|---|---|
| `bean ↔ history` | `HistoryDisplayPolicy` 是**对 `History` 的投影策略**，搬进 `bean` | 台账原判「搬则 1 边换 3 边」是**错的**：`bean` 本来就 import `playback`(7) 与 `title`(3)，搬进去是 1 边换 0 边 |
| `bean ↔ player` | `VideoAspectMode`（纯常量+比例计算）搬进 `bean`；`getSubtitleMimeType`（纯扩展名→MIME）下沉到 `utils.FileUtil` | 两条依赖都是无播放状态的纯映射，放在 `player` 是放错包 |
| `playback ↔ setting` | `PlaybackConfigIdentity` 搬进 `bean` | 它只依赖 `api.config.VodConfig` + `bean.Config` + `utils`，而 `bean→api` 已有 17 条边 |
| `bean ↔ web` | `Backup` 改为事件钩子 `onWebHomeRestored(Runnable)`，`HomeWebController` 静态块注册 | 恢复备份是 bean/db 的事，重载扩展注册表是 web 的事；方向应当单向 |
| `api ↔ server` | `CatAction.onWebsiteOpen(Consumer)`；`VodConfig.onServerStart(Runnable)` | 「打开网页」「启动 HTTP 服务」都不是配置加载职责 |
| `plugin ↔ ui` | `PluginController.PanelPort` 接口，`PluginPanelDialog` 静态块注册；`PluginSurface` 把 `instanceof PlaybackActivity` 改为类名遍历 | 面板是展示面，控制器只决定何时展示；`instanceof` 的类名判定本来就更稳（该类原本注释就说「必须先判名字」） |

## 四、过程中发现的两条方法论修正

### 4.1 「搬一个类会 1 换 N 边」的台账判断必须先查既有边

`bean↔history` 原判「1 边换 3 边，不值」。实际核查：`bean` 早已 import `playback` 与 `title`，
所以搬进去**不新增任何包对**。这类判断在台账里出现了多次，凡是「目标包已依赖源包的依赖」
就该重算，不能沿用「新类有 N 个 import 就是 N 条新边」的直觉。

### 4.2 注入钩子会净增行数，必须同批回收

本批第一版改完后 `java_lines` 涨了 124（577,102 → 577,226），直接违反「只减不增」。
回收方式不是回滚功能，而是同批删死代码：`dead-symbols.py` 报
`AudioPlayerBackgroundDrawable` 有 14 个私有死方法（每个仅 1 处出现，即定义处），
用 `delete-symbol.py` 结构删除共 -211 行，最终净 -87。

**这条要写进纪律：任何「注入/接口化」批次的验收必须包含 `java_lines` 净下降，
否则就该先找同批可回收的死代码，而不是接受增长。**

## 五、仍为结构性终点的 26 对

已核查、判定为不可在本轮消除的类型（`docs/tasks/T4-C11-convergence-at-38.md` 的 32 对台账
减去本批 6 对），主力是：

- **事件总线双向**（`bean↔event`）：事件携带 bean 载荷，bean 发事件，方向本身就是双向的；
- **静态单例双向**（`player↔setting`、`player↔ui` 等）：`Setting` 门面化（批次 2.1）未做，
  静态可达使环在编译期无法拆；
- **真实互依**（`node↔playback`）：`NodeRuntime` 与 origin 服务互相引用，搬一个文件不够。

`node↔playback` 本轮复核过：`OriginNodeService` 只被 `NodeRuntime` 用，但
`NodeRuntime` 又被 `OriginSessionService` 用，任一侧搬动都会反向造环。

## 六、当前位置

分支 `master`，本批改动已全部通过门禁与双变体构建，待提交。

## 七、下一步（恰好一个）

提交本批，然后继续在剩余 26 对里按「小方向边数」从小到大核查：
下一个候选是 `service ↔ ui`（3 / 30）与 `api ↔ player`（3 / 7）。
