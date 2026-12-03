# T11 汇总：耦合收敛 · 第二轮（执行版）

> 预算 8 批 / 3 小时。实际执行 4 批 + 3 次回退验证。

## 一、四指标对照

| 指标 | 本轮起点 | 结果 | 目标 | 达成 | 变化 |
|---|---:|---:|---:|---|---:|
| `ui_to_player_files` | 47 | **27** | ≤18 | ❌ | **−20（42%）** |
| `bidirectional_pairs` | 17 | **15** | ≤14 | ❌ | **−2** |
| `bean_history_files` | 57 | **57** | ≤45 | ❌ | 0 |
| `setting_static_callsites` | 801 | **801** | ≤801 | ✅ | 0 |
| `approved-drift` | 0 | **0** | 0 | ✅ | 0 |

**两条大幅推进、一条保持、一条未动。** 逐条原因在 §四、§五。

### 附带指标

| 指标 | 起点 | 结果 |
|---|---:|---:|
| `eventbus_files` | 20 | 20（未动） |
| `source_text_locks` | 267 | 267（未动） |
| `java_files` | 2,699 | 2,702（+3，两个接口 + 一个 hooks） |
| `java_lines` | 578,071 | 578,233（+162） |
| `main_java_lines` | 404,262 | 404,357（+95） |

**行数上升全部来自新契约文件，是 `ui_to_player` −20 的正当代价**，已在各 ADR 逐笔记账，
未开 `approved-drift` 豁免（保持 0 条）。

## 二、批次 1：`ui_to_player 47 → 35`（搬类）

### 1a：`MpvConfigStore` 簇 → `mpvconf`（ADR-0054，`6edd468`）

**关键修正：上一轮往 `:core` 搬是错方向。**

`:core` 是独立 library module，**没有 `res/`**；`MpvConfigStore` 用了 15 处
`ResUtil.getString(R.string.mpv_config_*)`（18 个唯一键 × 3 locale = 54 条）。
搬到 app 内新顶层包则**共享同一个 R 类**，字符串一个都不用动。

必须带上 `utils.MpvConfigSync`：否则 `mpvconf → utils`（`ResUtil`）与
`utils → mpvconf`（`MpvConfigSync`）会同时成立，**新增一对 bidir**。

效果：47 → 43，零新增对。

### 1b：五个簇 → 五个新顶层包（ADR-0055，`73ee437`）

| 原位置 | 新包 | 类型数 |
|---|---|---:|
| `player/cache` | `diskbuf` | 1 |
| `player` | `trace` | 2 |
| `player` | `introskip` | 2 |
| `player/karaoke` | `karaokescore` | 9 |
| `player/lut` | `medialut` | 9 |

**本轮新增的测量手段：`simulate.py`。** 把整个 `app/src/main/java` 的 import 图
读进内存，对每个候选搬迁模拟「重算边集 → 重算 ui_to_player 与 bidir」，
**只有下降且零新增对才放行**。它拦住了两个错误方案：

- `recovery → recovery`：会让 `App ↔ recovery` 成为新对；
- `lut.LutPreset` 单独搬：不减少任何文件。

**按簇而非按类搬。** 第一次只搬 `KaraokeResult` 等 4 个，`bidir` 反而 17 → 18，
因为搬走的类型仍反向 import 同包的 `KaraokeNote` / `LutEffectFactory`。
把被反向引用的叶子一起搬走，两对才归零。

效果：43 → 35，`bidir` 17 → 16（顺带断开 `player ↔ service`）。

## 三、批次 2：两个窄接口（ADR-0056，`694356f`）

**规则 2 的第三条路径，也是规则 1 的正面例子。**

先测方法簇再定接口形状：对 30 个引用 `PlayerManager` 的文件逐个提取**实际调用集**，
做子集聚类。只有两簇达标：

| 接口 | 方法数 | 真实调用点 | 接入文件 |
|---|---:|---:|---|
| `danmakuapi.DanmakuPlayer` | 6 | **5** | DanmakuDialog / DanmakuSearchDialog / DanmakuSearchInputDialog / DanmakuSettingDialog / DanmakuSettingPanel |
| `medialut.LutPlayer` | 4 | **3** | LutQuickPanel / LutDialog / LutPanelDialog |

两个接口都带 `default` 方法（`metadataText` / `selectedDanmakuUrl`），
收编原先散在两个 Danmaku 对话框里的 **5 处逐字重复**的空值检查——
接口不是纯声明，而是承载真实逻辑。

效果：35 → 27。

### 剩余 25 个文件为何不收窄（逐个附数字）

| 文件 | 方法数 | 性质 |
|---|---:|---|
| `VideoActivityPhone` | 76 | 实现播放器 UI |
| `VideoActivityTv` | 61 | 同上 |
| `TmdbDetailActivity` | 44 | 同上 |
| `PlayerOsdController` | 40 | OSD 诊断面板，读 40 项指标 |
| `PlaybackActivity` / `LiveActivityTv` | 32 | 同上 |
| `CastActivity` / `LiveActivityPhone` | 29 / 27 | 同上 |
| `TrackDialog` | 20 | 轨道对话框 |
| `AudioActivity` / `AudioMiniPlayer` | 15 / 14 | 音频播放器宿主 |
| `PanNetworkDiagnosticDialog` | 13 | 诊断对话框 |

指令 §5 明确允许这类「实现播放器 UI」的文件保留 `PlayerManager` 并记账。

## 四、批次 3：`bidir 16 → 15`（ADR-0057，`10fe923`）

`bean → event` 3 条全是**单点发布**（无返回值、无回调），断它比断
`event → bean` 的 4 条事件载荷便宜，且不动任何签名。新增 `:core/RefreshHooks`（4 方法）。

### `bidir ≤14` 未达成：剩余最小对都已实测成本

| 对 | 边数 | 实测结论 |
|---|---|---|
| `node ↔ playback` | 2/1 | **真实双向协作**：搬 `OriginSessionBootstrap` 进 `node` 会让 `playback → node` 从 1 涨到 8+ |
| `api ↔ web` | 3/6 | 搬 `WebHomeInlineVodStore` 时发现 `put(JsonObject, Resolver, Site)` 的 `Resolver` 是**包私有接口**，搬家要扩散可见性 |
| `api ↔ player` | 2/11 | `SiteApi.playerContent(..., Source.get(), ...)` 把 `Source` 当参数，断它要改签名 |

## 五、批次 4：`bean_history` 未动 —— 三条路径全部实测

| 路径 | 结果 | 证据 |
|---|---|---|
| 搬类 | ❌ | 47 个文件 import 的是 `bean.History` 本身；它是被持久化的实体，离不开 `bean` |
| 拆类 | ❌ | **严格判定下 0 个叶子文件**：47 个文件全部把 `History` 继续传给下游（DAO / 事件 / 反射） |
| 窄接口 | ❌ | `HistoryView`（21 方法）已存在且 `History implements HistoryView`，但调用链末端都要求 `History` |

严格判定脚本的条件是：变量方法调用 ⊆ `HistoryView` 的 21 个方法 **且** 不作为参数
传给非 `HistoryView` 方法。**满足者为 0。**

具体阻断示例（上一轮 javac 取证，本轮复核仍成立）：

```
HistoryResumeCoordinator.java:52: 错误: 不兼容的类型: HistoryView无法转换为History
    TmdbDetailActivity.startFromOriginHistory(activity, history);
```

本轮新发现一条更强的阻断：`ActivityLauncher.startCollectFromHistory` 用
**反射**调 `CollectActivity.startFromHistory(Activity, History, String, int)`——
`getMethod(..., History.class, ...)` 写死了参数类型，收窄会导致运行时 `NoSuchMethodException`。

## 六、三条已试并完整回退的路径（附原因）

1. **`PlaybackRouteRegistry` → `diagcontract`**
   搬成功、`server → player` 4 → 2，但对未断（`player → server` 仍 4 条）。
   继续搬 `DiagnosticControls` 时发现它同包依赖 `PlaybackDiagnosticCollector` /
   `FelBindProbeControl`，后者又依赖 `player.ExternalCoreLoader`——
   搬出去会让 `diagcontract → player` 变成**新对**。**完整回退。**

2. **`Media.java` 窄接口 `PlaybackState`**
   8 方法但只有 **1 个调用点**，**违反规则 1**（≥3）。**回退。**

3. **`WebHomeInlineVodStore` / `WebHomeExtensionRegistry` → `api`**
   `HomeWebBridge` 需要 `put(JsonObject, Resolver, Site)`，`Resolver` 是包私有接口；
   搬家要同时扩散它的可见性，成本超出 3 条边的收益。**完整回退。**

## 七、验证

| 项 | 结果 |
|---|---|
| `guard.sh` | **GUARD OK** |
| `--self-test` | 6 个合成回归全被抓 |
| `test-gate.sh`（终点） | **6,635 / 23 / 6,609 / 0 基线外 / 938 类** |
| `compileArm64_v8aDebugJavaWithJavac` | BUILD SUCCESSFUL |
| 双 ABI assemble | 未跑（本轮无 manifest/资源/依赖改动） |

### 纪律执行

- 每次动过测试或 `:core`，最后一个提交之后**立即**跑了全量 test-gate（共 3 次）。
- `DanmakuSearchOrderTest` / `CacheTotalLimitApplyContractTest` 的失败经 `git stash`
  验证在基线 `73ee437` 上同样失败，**不是本轮引入**。

## 八、提交链

| 提交 | 内容 | 指标 |
|---|---|---|
| `6edd468` | 1a `MpvConfigStore` → `mpvconf`（ADR-0054） | ui_to_player 47→43 |
| `73ee437` | 1b 五簇下沉（ADR-0055） | ui_to_player 43→35，bidir 17→16 |
| `694356f` | 2 两个窄接口（ADR-0056） | ui_to_player 35→27 |
| `10fe923` | 3 断开 `bean ↔ event`（ADR-0057） | bidir 16→15 |

未 push。

## 九、下一条建议

1. **`bidir ≤14` 只差一对**。剩余最可能的是 `api ↔ web`（3/6）：
   把 `WebHomeInlineVodStore.Resolver` 提升为 public 接口后，两个类可整体搬到
   `api/webhome`，预计 `bidir 15 → 14`。**这是唯一一对已定位到具体可见性阻断的。**
2. **`ui_to_player ≤18` 需要的是第 3–4 个窄接口**。剩余 25 个文件里，
   `TrackDialog`（20 方法）与 `AudioMiniPlayer`（14）有聚类价值，
   但都要先拆出 2–3 个 ≤8 方法的接口才能接。**优先 `AudioMiniPlayer`——
   它与 `AudioActivity` 共用 14 个方法，两个文件一个接口可覆盖。**
3. **`bean_history` 建议放弃逐文件收窄**，改走「给 `HistoryView` 补齐 6 个缺口成员
   （`getKey` / `isCurrentSourceAvailable` / `isCrossSourcePlayback` /
   `getSubtitleSourceObject` / `isNearEnding` / `getMode`）后，只改真正的末端消费方」。
   本轮已证明：按文件收窄会沿调用链传染到 0 个可行解。
