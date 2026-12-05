# T4-34：`server↔ui` 断开（21 → 20）——**批次 C 目标达成**

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

批次 C 具名退出标准 `deps.bidirectional_pairs` ≤ 20。上批 `5a5f683` 到 21，
本批断最后一对。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| `deps.bidirectional_pairs` | **≤20** | **21 → 20 ✅ 达标** |
| `server ↔ ui` | 断开 | **已断**（`server→ui` 4 → 0） |
| `totals.java_lines` | 只减不增（对照基线） | 基线 577,102 → **577,051**（-51） |
| `totals.java_files` | ≤2701 | 2701 → **2700** |
| `guard.sh` / `--self-test` | rc=0 | rc=0 / rc=0（6/6 捕获） |
| `test-gate` 双变体 | rc=0 | rc=0（mobile 6,229 过 / leanback 6,041 过） |
| 双变体 `assemble*Debug` | 通过 | mobile 0m48s / leanback 0m33s |
| `approved-drift.json` | 不新增 | **未新增**（仍只有 T4-31 那 1 条） |

## 三、`api↔web` 复核：确实不可断，改走 `server↔ui`

`T4-29` 的判断复核后成立：`api→web` 的 3 条是
`WebHomeExtensionRegistry` + `WebHomeInlineVodStore`，其中
`WebHomeExtensionRegistry` 依赖 `api.config.VodConfig`，搬进 `api` 会让这个环反向重现。
**放弃 `api↔web`，改走 `server↔ui`。**

## 四、`server→ui` 的 4 条同属一类：server 里直接 new UI

| 文件 | 原调用 | 反转 |
|---|---|---|
| `process/ApkUrlPush` | `ApkPushProgressDialog.open/dismiss` ×5 | `ApkPushUi.open/dismiss` |
| `process/RemoteTrustSetup` | `RemoteTrustDialog.onRelaySetupSaved` | `ApkPushUi.onRelaySetupSaved` |
| `process/CatWebview` | `CatWebActivity.intent(...)` | `ApkPushUi.webPageIntent(...)` |
| `process/CatMessage` | `CustomWebView.create().sniff().start()` + `stop/destroy` | `ApkPushUi.sniff(...)` → `SniffSession` |

统一形态：一个面向网络的 processor 不该决定用哪个 dialog / activity / WebView，
它只该报告进度或请求"开这一页"，具体呈现交给 ui 层。四个端口都定义在
`server/ApkPushUi.java`（一个新文件），`ui` 侧各自在静态块里注册实现。

`SniffSession` 端口只暴露 `stop()`/`destroy()` —— server 侧真正用到的全部操作，
不泄漏 `CustomWebView` 的其余 API。

## 五、行数与文件数：靠删一个死类补回来

4 个端口让 `java_lines` 一度涨到 **577,204**（超基线 102），`java_files` 也回到 2701。
同批删掉 `utils/SafeJsonParser.java`（153 行，全项目零引用、无测试）后：

- `java_lines` 577,051（基线 -51）
- `java_files` 2700

**这是本轮第三次验证同一条纪律：注入批次必须同批找到可回收的死代码，否则会撑破基线。**

## 六、批次 C 完整战绩

| 批次 | 提交 | pairs | 手法 |
|---|---|---:|---|
| C-32 | `065dcde` | 52 → 32 | 全部核查 + 台账 |
| C-26 | `19c6bf6` | 32 → 26 | 6 对：搬错包的类 + 4 处方向错误 |
| C-25 | `28adb43` | 26 → 25 | 持有者倒置 |
| C-23 | `7ef1b83` | 25 → 23 | `Diffable` 下沉 + 缓存清理反置 |
| C-floor | `c0257a9` | 23 | 登记下限（三条路实测失败） |
| C-22 | `9932b14` | 23 → 22 | `setting↔utils`（无需新文件的解法） |
| C-21 | `5a5f683` | 22 → 21 | `bean↔title`（搬 6 类解析簇） |
| **C-20** | 本批 | **21 → 20 ✅** | `server↔ui`（4 个 UI 端口） |

**52 → 20（-61.5%），达成 ≤20 目标。**

## 七、当前位置

分支 `master`，改动已通过双门禁与双变体构建，待提交。

## 八、下一步（恰好一个）

批次 C 已完成其具名退出标准。任务队列里下一个未完成的是**阶段 3**
（`TmdbDetailActivity` 6 个 slice）。但 `ADR-0013` 与 `ab1edfc` 已实测：
按前缀口径的 6 个 slice 全部不成立（S1 的 32 个 `inline*` 方法只有 160 行、
且全部依赖 Activity 宿主）。**按真实职责重新统计可搬方法集合**是进入阶段 3
之前必须做的一步，否则会重复 `ab1edfc` 的失败。
