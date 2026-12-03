# T11 汇总：耦合收敛 · 第二轮（最终）

> 承接 `T11-round2-summary.md`（27 / 15）与 `T11-round2-continuation-summary.md`（22 / 14）。
> 本文件是最终状态。

## 一、四指标对照（最终）

| 指标 | 本轮起点 | 最终 | 目标 | 达成 | 变化 |
|---|---:|---:|---:|---|---:|
| `ui_to_player_files` | 47 | **17** | ≤18 | ✅ | **−30（64%）** |
| `bidirectional_pairs` | 19 | **13** | ≤14 | ✅ | **−6（32%）** |
| `bean_history_files` | 57 | **56** | ≤45 | ❌ | **−1** |
| `setting_static_callsites` | 801 | **801** | ≤801 | ✅ | 0 |
| `approved-drift` | 0 | **0** | 0 | ✅ | 0 |

**四条达成，一条推进 1 个。**

### 附带指标

| 指标 | 起点 | 最终 |
|---|---:|---:|
| `eventbus_files` | 20 | 20 |
| `source_text_locks` | 267 | 267 |
| `java_files` | 2,699 | 2,705 |
| `java_lines` | 578,071 | 578,313 |
| `main_java_lines` | 404,262 | 404,437 |

行数 +242 全部来自新契约文件与跨包 import，是 `ui_to_player −30`、`bidir −6`
的正当代价，逐笔记在各 ADR，**未开 `approved-drift`**。

## 二、七个批次

| 提交 | 内容 | 指标 |
|---|---|---|
| `6edd468` | 1a `MpvConfigStore` 簇 → `mpvconf`（ADR-0054） | ui 47→43 |
| `73ee437` | 1b 五簇下沉（ADR-0055） | ui 43→35，bidir 17→16 |
| `694356f` | 2 两个窄接口（ADR-0056） | ui 35→27 |
| `10fe923` | 3 断开 `bean ↔ event`（ADR-0057） | bidir 16→15 |
| `83a14e5` | 5 断开 `api ↔ web`（ADR-0058） | bidir 15→**14** ✅ |
| `2acfa27` | 6 `MediaTuning` + `PlaybackRecovery`（ADR-0059） | ui 27→22 |
| 本批 | 7 三个接口 + `Source` 整簇（ADR-0060） | ui 22→**17** ✅，bidir 14→**13** ✅ |

## 三、本批（批次 7）的四个动作

### A. `playstate.PlaybackControl`（6 方法，3 个真实调用点）

`VodPlayerControlController` + `ControlDialogPhone` + `ControlDialogTv` 的真实调用并集：

```
isEmpty / haveDanmaku / setDanmakuEnabled   ← VodPlayerControlController
isReleased / setSpeed / getSpeed            ← Phone + Tv
```

**口径修正**：`getText`/`setText`/`getVisibility`/`setVisibility`/`setOnClickListener`/
`setOnLongClickListener` 是 **`binding.player`（View）** 的方法，不是 `PlayerManager` 的。
按「变量声明类型是 `PlayerManager`」重算才是上面 6 个。

### B. `CacheManagementDialog` 走已有注册回调

它只调 `MediaSourceFactory.enforceCapacityNow()`。而 `CacheCleanupManager` 早有
`onEnforceCapacity("exo", () -> enforceCapacityNow())` 注册。把 `enforceCapacity`
改为 `public`，调用方改调它——**语义完全相同**。

### C. `MediaMetadataFactory` 抽 `buildMetadata`

`CastActivity` 只用这个 3 行静态工厂。上一轮连同 `PlayerHelper` 一起搬导致
`bidir +1` 而回退；本轮先切断 `PlayerHelper` 的 `utils` 依赖再抽，`bidir` 不变。

### D. `Source` + `extractor` 整簇搬进 `api/source`

**关键在落点**：搬进 `api` 包内部（`api/source`）而非新建顶层包。

| 落点 | 结果 |
|---|---|
| 新建顶层包 `source` | `api → source` 3 + `source → api` 5 = **新增一对** |
| `api/source`（同顶层包） | 那 8 条边全部消失 |

模拟器先验证：`ui 19 → 17`、`bidir 24 → 23`、零新增对，并顺带断开 `api ↔ player`。

### 附：`PlayerHelper` 的 `utils` 依赖被切断

| 调用 | 处理 |
|---|---|
| `FileUtil.getSubtitleMimeType(path)` | 内联（4 行扩展名查表） |
| `FileUtil.getShareUri(url)` | 内联为 `FileProvider.getUriForFile(...)`（1 行） |
| `utils.HeaderPolicy → PlayerHelper.getUa()` | 内联成 `SettingSource` + `Util.getUserAgent` |

## 四、`bean_history` 57 → 56：按 §7 逐文件实测

第四次取证（`T11-6-bean-history-fourth-attempt.md` §六）记录了完整过程。

### 成功的 1 个

| 文件 | 改动 |
|---|---|
| `ReceiveDialog` | `History item = event.history()` → `HistoryView item = ...`，随后 `import bean.History` 不再被引用，换成 `HistoryView` |

`CastEvent.history()` 返回 `History`，赋给 `HistoryView` 是向上转型，编译通过。

### 失败的 6 个（javac 首行逐字）

| 文件 | 阻断 |
|---|---|
| `PlaybackActivity` | `:341 找不到符号 方法 canSave()` → 把 `canSave()` 加进 `HistoryView` 后**编译通过**，但 `metrics.sh` 的 `HISTORY_RX = \bHistory\b` 会匹配注释里的「History 行」，指标不计它 |
| `SearchActivity` | `:114 不兼容的类型: HistoryView无法转换为History`（`ActivityLauncher` 反射写死 `History.class`） |
| `PlaybackApi` | `:34/37/38 不兼容`、`:36 找不到符号 方法 getKey()`（`HistoryView` 刻意不暴露存储键） |
| `ControlDialogTv` | `:300 方法 setUserSpeed(float)`、`:321 方法 getScale()`（写操作） |
| `ControlDialogPhone` | `:395` / `:416` 同上 |
| `CollectActivity` | `:134 方法 getWallPic()`、`:136 HistoryResumePayload.encode(History)` |

### 发现一个度量口径缺陷

```python
# scripts/arch/_archlib.py:81
HISTORY_RX = re.compile(r"\bHistory\b")
```

`metrics.sh` 用它扫**整个文件文本**，注释里的 "History" 也算。所以
「真的不再依赖 `History` 类型、但注释提到这个词」的文件无法从指标上体现。
**本轮不改这个口径**（改它会重冻基线、影响历史可比性），但记录：
`bean_history_files` 是「提及数」而非「类型依赖数」的上界。

### 根因仍是三处

| 根因 | 位置 | 影响 |
|---|---|---|
| DAO 返回 `List<History>` | `HistoryDao` / `AppDatabase` | 9 个成员访问为 0 的文件被锁死 |
| 事件载荷字段是 `History` | `CastEvent.history()` | 除 `ReceiveDialog` 外还有 3 个消费者 |
| 反射签名写死 `History.class` | `ActivityLauncher.java:97` | 收窄会抛 `NoSuchMethodException` |

## 五、`ui_to_player 17` 剩余 17 个文件

| 文件 | 阻断 |
|---|---|
| `AudioActivity`(15) / `AudioMiniPlayer`(14) | 7 个 `PlayerManager` 方法 + `PlaySpec`；`PlaySpec` 三条搬法全 `bidir +1` 且不降 |
| `LiveActivityPhone`/`Tv`(27/32) | 实现播放器 UI |
| `PlaybackActivity`(32) / `TmdbDetailActivity`(44) | 同上 |
| `VideoActivityPhone`(79) / `Tv`(64) | 同上 |
| `PlayerOsdController`(40) | OSD 诊断面板 |
| `TrackDialog`(20) | 轨道对话框 |
| `CodecCapabilityDialog` | 把 `player` 传给 `CodecCapabilityInspector` |
| `PanNetworkDiagnosticDialog`(13) | 13 个方法分散在 30+ 个渲染方法里，拆子面板会**增加**文件 |
| `TmdbVideoPlayerDialog` | `PlaySpec`/`PlayerEngine`/`ExoUtil` 引擎核心簇 |
| `ControlDialogPhone`/`Tv` | 仍把 `player` 传给 `PanNetworkDiagnosticDialog.show(...)` |
| `VodPlayerUiController`/`VodPlayerUiHost` | `player()` 返回类型被 `PlayerOsdController`（40 方法）使用 |

## 六、验证

| 项 | 结果 |
|---|---|
| `guard.sh` | **GUARD OK** |
| `test-gate.sh`（`--rerun-tasks`，串行） | 见下方 |
| 双 ABI `assembleArm64_v8aDebug` + `assembleArmeabi_v7aDebug` | **BUILD SUCCESSFUL（6m15s）** —— 批次 1 遗留的退出条件已关闭 |
| `compileArm64_v8aDebugJavaWithJavac` | BUILD SUCCESSFUL |

### 两个环境坑（本轮踩到并记录）

**1. `assemble*Debug` 的任务名**

`assembleMobileArm64_v8aDebug` / `assembleLeanbackArm64_v8aDebug` **不存在**。
真实任务是 `:app:assembleArm64_v8aDebug` / `:app:assembleArmeabi_v7aDebug`
（mode 是 flavor，但不在任务名里）。

**2. 并发跑 Gradle 会互相抢锁**

同时跑 `assemble` 与 `test --rerun-tasks` 时，两者都会失败且日志被截断。
解法：`bash gradlew --stop` 后**串行**执行。

**3. `test-gate.sh` 的时间戳守卫**

脚本直接调 `gradlew :app:testArm64_v8aDebugUnitTest`。若 Gradle 判 UP-TO-DATE，
会读到旧结果并报「结果比源码旧」；若之前用 `--tests` 过滤跑过，`test-results`
里只剩 3 个类，脚本会报「只覆盖 3 个测试类（< 50）」。

解法：先 `rm -rf app/build/test-results/testArm64_v8aDebugUnitTest`，再
`bash gradlew :app:testArm64_v8aDebugUnitTest --rerun-tasks`，最后
`bash scripts/arch/test-gate.sh --no-run` 读结果。

## 七、累计 9 条已试并完整回退的路径

| # | 路径 | 回退原因 |
|---|---|---|
| 1 | `PlayerHelper` → `:core` | 同包耦合簇，逐个搬编译失败 |
| 2 | `MpvConfigStore` → `:core` | `:core` 无 `res/`，18 字符串要连带 54 条 locale |
| 3 | `PlaybackRouteRegistry` → `diagcontract` | 搬后对未断，继续搬会造新对 |
| 4 | `Media` → `PlaybackState` 窄接口 | 8 方法但只有 1 个调用点，违反规则 1 |
| 5 | `CodecCapabilityDialog` → `MediaTuning` | 把 `player` 传给 Inspector，真实类型依赖 |
| 6 | `PlayerHelper` → `playstate`（旧） | `ui 23→22` 但 `bidir 14→15` |
| 7 | `PlaySpec` → `playstate`（3 变体） | 全部 `bidir +1` 且 `ui_to_player` 不降 |
| 8 | `Source` → 新顶层包 `source` | `api → source` + `source → api` = 新增一对 |
| 9 | 拆 `PanNetworkDiagnosticDialog` / `AudioMiniPlayer` 成子面板 | 子面板仍需 `PlayerManager`，**增加**文件 |

## 八、下一条建议

1. **`bidir` 13 → 10** 需要动 `api ↔ bean`（72/19）或 `player ↔ setting`（71/21）——
   都是核心层，单次提交无法安全完成。
2. **`ui_to_player ≤12`**：剩余 17 个文件里，`ControlDialogPhone`/`Tv` 只需
   把 `PanNetworkDiagnosticDialog.show(activity, PlayerManager)` 的签名改成
   `PlaybackControl` 超集即可（该对话框内部用 13 个方法，需先给它一个 13 方法接口，
   但只有 2 个调用点，**不满足规则 1**）。
3. **`bean_history` 单独立项**：把 `HistoryDao` 返回类型改成 `List<HistoryView>`，
   再逐层向上推（DAO → event 载荷 → `VideoActivity` 入口 → 反射签名）。
