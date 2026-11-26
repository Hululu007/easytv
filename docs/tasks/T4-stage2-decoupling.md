# T4 · 阶段 2 剪环与静态耦合治理（执行锚点）

> 主方案依据：§2.8（静态可达）、§2.9（源码文本断言）、§5 阶段 2、§6（门禁）、§8（红线）。
> 门禁契约：`docs/refactoring/baseline/README.md`「基线策略 v2」+ 文末「待关闭」表。

## 恢复锚点（Recovery anchor）

- **目标**：把包级双向依赖从 52 对降到 ≤20，并将 `Setting.*` / `App.get()` 的下层静态依赖清零。
- **验收（Gate T4）**：`dep-graph.sh` 双向依赖 ≤20；`Setting` 下层引用清零；`guard.sh` rc=0；`test-gate.sh` rc=0 且 `passed ≥ 6202`。
- **当前位置**：HEAD `5fd275f`。阶段 0/1/4.2b/4.3 已完成；双向依赖 **52**；5 条 `approved-drift` 豁免未关。
- **下一步（恰好一个）**：批次 A —— 清掉 `dlna ↔ service` 与 `service ↔ utils` 两个新环，随后删除对应两条 `new_item` 豁免。

## 门禁基线（每次改动后对照，变差即回归）

| 指标 | 冻结值 | 当前 |
|---|---:|---:|
| 双向依赖对 | ≤50（批次 A 退出） | **52** |
| `Setting.*` 静态引用 | 只减不增 | 639（pinned 628 + 豁免 11） |
| `App.get()` 文件 | 只减不增 | 94（pinned 93 + 豁免 1） |
| `bean.History` 文件 | 只减不增 | 57（pinned 56 + 豁免 1） |
| 单测 | 通过 ≥6,202 且失败 ⊆ 21 条 | 6,242 / 20 失败 / **通过 6,219** |
| 双份 flavor 文件 | 只减不增 | 63 |
| 最大单文件 | 只减不增 | `TmdbDetailActivity.java` 14,366 |

## 批次 A 计划

两条环都只需**移动类**即可消除（`approved-drift` 的 `reason` 已写明修法）：

1. **`service ↔ utils` 环**
   - `utils/Timer.java`（90 行）import `service.PlaybackService` → 本质是播放业务，迁入 `service`。
   - `utils/Clock.java` 依赖 Timer → 一并迁入 `service`。
   - 同步更新 `ui/dialog/TimerDialog` 等引用点。
   - 验收：`grep -rn "^import com.fongmi.android.tv.service" app/src/main/java/com/fongmi/android/tv/utils/` 为空。

2. **`dlna ↔ service` 环**
   - `dlna/DLNAServiceConfiguration.java`（32 行，纯 POJO）→ 迁入 `service`。
   - 引用点：`service/DLNACastService`、`leanback/service/DLNARendererService`。
   - 验收：`service → dlna` 边消失。

3. **收尾**：从 `approved-drift.json` 删除这两条 `new_item` 条目，并删除 `offenders.app_get_files` 的 `increment`（`Timer` 迁走后那处 `App.get()` 不再存在于 `utils`）。

## 已知口径注意

- `guard.sh` 对行数类指标有 **1% / ≤50 行**容差；计数类与集合类 **0 容差**。移动类导致的 import 增删属行数类，可容忍。
- `debt-baseline.pinned.json` 是不可变地板，**不得修改**。确需增长时走 `approved-drift.json`。
- 每个 `*LayoutTest` / `*SourceTest` 若锁定被移动文件的路径，按 §2.9.4 的 B 类迁移断言，不删测试。

## 批次 A 执行记录（2026-11-26）

### 起点与做法

两条 `approved-drift` 的 `new_item` 豁免都已写明修法，直接执行：

| 环 | 修法 | 实际动作 |
|---|---|---|
| `service ↔ utils` | `utils/Timer` 持有 `PlaybackService` | `utils/Timer` + `utils/Clock` 迁入 `service` |
| `dlna ↔ service` | `dlna/DLNAServiceConfiguration` 是纯 POJO | 连同它仅有的两个依赖 `OkHttpStreamClient` / `SocketHttpStreamServer` 一起迁入 `service` |

**为什么要多迁两个类**：`DLNAServiceConfiguration` 继承 `AndroidUpnpServiceConfiguration`，
内部 `new OkHttpStreamClient(...)` / `new SocketHttpStreamServer(...)`。这两个类原本与它同包
（`dlna`），所以源码里没有 import —— 只迁 `DLNAServiceConfiguration` 一个会让它反过来
import `dlna` 的两个类，`service → dlna` 边不消失、环照旧。核实后确认这两个类**只被
`DLNAServiceConfiguration` 使用**且无 flavor 依赖，一并迁走才是真断环。

### 过程中遇到并修掉的问题

1. **`Timer` 名字冲突**：`Clock.java` 原本 `import java.util.Timer;`。`Clock` 迁入 `service` 后
   与新同包类 `com.fongmi.android.tv.service.Timer` 同名，同包类优先 → 解析到错误的 Timer。
   改为全限定 `java.util.Timer`（去掉 import，字段与构造处显式限定）。**这类错误编译器会报，
   但如果两个类签名恰好兼容就会静默用错**，所以按显式限定处理而非依赖 import 顺序。
2. **引用点共 16 个文件**（14 个 import 更新 + 2 个测试），双变体编译通过。

### 度量

| 指标 | 前 | 后 |
|---|---:|---:|
| `deps.bidirectional_pairs` | 52 | **50** |
| `dlna ↔ service` | 双向（1/1） | **已断**（dlna→service 保留为单向） |
| `service ↔ utils` | 双向（7/1） | **已断**（service→utils 保留为单向） |
| `utils` 内 `import ...service` | 1 | **0** |
| `approved-drift` 条目 | 5 | **3**（删掉两条 `new_item`） |

`debt-baseline.json` 的 `bidirectional_pairs_max` 同步从 52 下调到 50 —— 只下调，未抬高。
