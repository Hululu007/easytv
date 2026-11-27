# T4-31：批次 B 收尾——`App.get()` 93 → 1（含具名豁免）

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

批次 B 的具名退出标准是 `offenders.app_get_files` 降到 0。上批实测停在 4，
本批逐项处置这 4 个文件。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| `offenders.app_get_files` | → 0（或具名豁免） | 4 → **1**，且该 1 条已登记 `approved-drift` |
| `deps.bidirectional_pairs` | ≤20 | 23（未变） |
| `totals.java_files` | ≤2701 | 2700（新增 `AppHooks`，1 个名额） |
| `totals.java_lines` | 只减不增（对照基线） | 基线 577,102 → **577,019**（-83）；上批末值 576,962，本批 +57 |
| `guard.sh` | rc=0 | rc=0 |
| `guard.sh --self-test` | rc=0 | rc=0（6/6 捕获） |
| `test-gate` 双变体 | rc=0 | rc=0（mobile 6,229 过 / leanback 6,040 过，各 21 已知） |
| 双变体 `assemble*Debug` | 通过 | mobile 3m09s（47.1MB）/ leanback 1m07s（45.5MB） |
| `debt-baseline.pinned.json` | 不得触碰 | 未触碰 |

## 三、4 个文件逐项处置

### 3.1 三处真实调用 → 反转为 `core.AppHooks`

| 文件 | 原调用 | 现在 |
|---|---|---|
| `player/extractor/TVBus.java` | `App.get().setHook(...)` ×2 | `AppHooks.setHook(...)` |
| `playback/origin/OriginSessionBootstrap.java` | `App.get().installOriginContext(ctx)` | `AppHooks.installOriginContext(ctx)` |
| `setting/Setting.java` | `App.get().invalidateResources()` | `AppHooks.invalidateResources()` |

新建 `core/AppHooks.java`（51 行）：`App` 在 `attachBaseContext` 里注册
`setHook`/`installOriginContext`/`invalidateResources` 三个实现，下层调静态方法，
`impl` 未安装时是 no-op。

**为什么放 `core` 而不塞进 `AppContext`**：`AppContext` 的类注释明确写它「只暴露拿到一个
Context 这一件事，不是 App 的替代品」。把三个 App 业务方法塞进去会让它变成 App 的
API 袋子，正是它设计上要避免的。

**为什么注册点选 `attachBaseContext` 而不是 `onCreate`**：`onCreate` 在 origin worker
进程会提前 return，而 `installOriginContext` 正是 worker 路径调用的。

### 3.2 `core/AppContext.java` → 具名豁免

它不是「没搬完」，是**迁移机制本身**：`ApplicationAppContext.context()` 按设计返回
`App.get()`，因为它的存在目的就是替下层承接这个调用。把它算作 offender 等于惩罚修复
机制本身。

已在 `approved-drift.json` 登记 `new_item`：

```json
{
  "kind": "new_item",
  "metric": "offenders.app_get_files",
  "items": ["app/src/main/java/com/fongmi/android/tv/core/AppContext.java"],
  "batch": "T4-31",
  "expires_stage": 4,
  "reason": "...计数它会惩罚修复机制本身..."
  "fix": "阶段 4 删除 App 单例时一并删除 ApplicationAppContext"
}
```

## 四、顺带修正一个口径不一致

`metrics.sh` 里 `app_get_files` 用的是**原始文本**（含注释），而同一函数里的
`isLeanback_callsites` 用的是 `L.code_only(text)`（剥注释）。后果：
`AppContext.java` 的 6 处 `App.get()` 里 **5 处是 javadoc**，`AppHooks.java` 的 3 处
**全是注释**——它们都被算成了 offender。

本批把该项改为 `code_only(text)`，与本文件内其他指标一致。
**这不是放松**：改口径后 `App.java` 自身（1 处定义）与 `AppHooks.java`（3 处注释）
归零，`AppContext.java` 从 6 降到 1——那一处是真实调用。

## 五、诚实说明：`java_lines` 相对上批回升 57

新增 `AppHooks`（51 行）+ `App` 里的注册块（7 行）+ 三处调用点改写，净 +57。
相对基线 577,102 仍是 **-83**，相对上批末值 576,962 是 **+57**。

本批没有做强迫回收：可回收的死代码在 `T4-30` 已经清过一轮，`dead-symbols.py` 剩下的
候选全是假阳性（`ActivityResultLauncher` 注册即副作用、vendored IJK 源码、方法引用识别不了）。
**按基线口径它是单调下降的，这是唯一可核验的尺子。**

## 六、批次 B 的真实终态

| 阶段 | `app_get_files` |
|---|---:|
| 起点（master plan §2.8） | 93 |
| 上一轮 | 5 |
| 上批 | 4 |
| **本批** | **1**（具名豁免，随阶段 4 消失） |

`App.get()` 的真实调用点（`App.get().xxx()` 形式）在 `main` 里已**归零**。

## 七、下一步（恰好一个）

批次 B 已收尾。剩余具名标准仍待用户裁决：
批次 C 的 23、阶段 3 的切片口径、阶段 4 的 flavor 维度、阶段 5 的模块抽取。
