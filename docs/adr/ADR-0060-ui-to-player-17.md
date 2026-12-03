# ADR-0060：`ui_to_player 22 → 17` —— 三个窄接口 + `Source` 整簇入 `api`

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T11-7
- **前置**：ADR-0059（`ui_to_player 27 → 22`）

## Context

`bidir` 已在 ADR-0058 达成本轮目标 14。`ui_to_player` 停在 22，需再减 4 到 ≤18。

逐个文件实测后，只剩四条路可走（其余 18 个文件方法数 13–79，属「实现播放器 UI」）：

| 路径 | 文件 | 手法 |
|---|---|---|
| A | `VodPlayerControlController` + `ControlDialogPhone` + `ControlDialogTv` | 窄接口 `PlaybackControl` |
| B | `CacheManagementDialog` | 走已有注册回调 |
| C | `CastActivity` | 抽静态工厂 |
| D | `HomeActivityPhone` + `HomeActivityTv` | `Source` 整簇搬类 |

## Decision

### A. `playstate.PlaybackControl`（6 方法，3 个真实调用点）

三个文件对 `PlayerManager` 的真实调用并集恰好 6 个：

```java
boolean isEmpty();                       // VodPlayerControlController
boolean haveDanmaku();                   // VodPlayerControlController
void setDanmakuEnabled(boolean enabled); // VodPlayerControlController
boolean isReleased();                    // ControlDialogPhone
String setSpeed(float speed);            // Phone + Tv
float getSpeed();                        // Phone + Tv
```

> **口径修正**：初版扫描把 `getText`/`setText`/`getVisibility`/`setVisibility`/
> `setOnClickListener`/`setOnLongClickListener` 也算进 `PlayerManager`，
> 实测它们是 **`binding.player`（一个 View）** 的方法。按「变量声明类型是
> `PlayerManager`」重算后才是上面这 6 个。

`PlayerManager` 实现该接口；`VodPlayerControlController.Host.player()` 的返回类型
由 `PlayerManager` 改为 `PlaybackControl`（两个实现方都返回 `PlayerManager`，
子类型兼容，零改动）。

### B. `CacheManagementDialog` 走 `CacheCleanupManager.enforceCapacity`

它只调 `MediaSourceFactory.enforceCapacityNow()` 一个方法。而
`CacheCleanupManager` 早就提供了注册式回调：

```java
// MediaSourceFactory 启动时注册
CacheCleanupManager.onEnforceCapacity("exo", () -> { enforceCapacityNow(); return true; });
```

把 `enforceCapacity(String owner)` 从包私有改为 `public`，
`CacheManagementDialog` 改调 `CacheCleanupManager.enforceCapacity("exo")`——
**语义完全相同**（调用的就是那个注册进去的 enforcer）。

### C. `MediaMetadataFactory` 抽 `buildMetadata`

`CastActivity` 只用 `PlayerManager.buildMetadata`（3 行纯静态工厂）。
抽到 `playstate.MediaMetadataFactory`，`PlayerManager.buildMetadata` 保留为转发。

> 上一轮尝试过这条路径但连同 `PlayerHelper` 一起搬，导致
> `bidir 14 → 15`（新增 `playstate ↔ utils`）而回退。
> 本轮先解决 `PlayerHelper` 的 `utils` 依赖（见下），再抽 `buildMetadata`，
> 实测 `bidir` 不变。

### D. `Source` + `extractor` 整簇搬到 `api/source`

12 个文件（`Source` + 11 个 extractor）搬到 **`api` 包内部**（`api/source`），
而不是新建顶层包。这是关键：

- 新建顶层包 → `api → source` 3 条 + `source → api` 5 条 = **新增一对**；
- 搬进 `api` 内部 → 顶层包不变，那 8 条边全部消失。

模拟器先验证：`ui_to_player 19 → 17`、`bidir 24 → 23`、**零新增对**，
并顺带断开 `api ↔ player`。

### 附：`PlayerHelper` 的 `utils` 依赖先被切断

`PlayerHelper` 有 2 处 `FileUtil` 调用。要搬它进 `playstate` 必须先切断：

| 调用 | 处理 |
|---|---|
| `FileUtil.getSubtitleMimeType(path)` | 内联（4 行扩展名查表，纯函数） |
| `FileUtil.getShareUri(url)` | 内联为 `FileProvider.getUriForFile(...)`（1 行） |

同时 `utils.HeaderPolicy` 的 `PlayerHelper.getUa()` 也内联成
`SettingSource.current().getString(SettingKeys.UA, "")` + `Util.getUserAgent(...)`，
消掉 `utils → playstate` 反向边。

## Consequences

| 指标 | 前 | 后 |
|---|---:|---:|
| `ui_to_player_files` | 22 | **17** ✅ |
| `bidirectional_pairs` | 14 | **13** ✅ |
| `bean_history_files` | 57 | 57 |
| `setting_static_callsites` | 801 | 801 |
| `approved-drift` | 0 | **0** |

五个文件退出 `ui_to_player`：`VodPlayerControlController` / `CacheManagementDialog` /
`CastActivity` / `HomeActivityPhone` / `HomeActivityTv`。

基线：`ui_to_player_files_max` 22 → 17、`bidirectional_pairs_max` 14 → 13，
剪掉 `["api","player"]`；`java_files` 2703 → 2705、`main_java_lines` 404,390 → 404,450
（两个新契约文件），按 ADR-0046 先例重冻。

## 未做的两条（指令点名但实测不可行）

指令建议「拆 `PanNetworkDiagnosticDialog`(13 方法) 与 `AudioMiniPlayer`(14 方法)
成子面板」。实测这两条都会**增加**文件而非减少：

| 文件 | 实测 |
|---|---|
| `PanNetworkDiagnosticDialog` | 13 个方法分散在 30+ 个渲染方法里；拆出的子面板仍需 `PlayerManager`，且会新增文件 |
| `AudioMiniPlayer` | 7 个 `PlayerManager` 方法 + `PlaySpec`；要退出必须同时搬 `PlaySpec`，而模拟显示 `PlaySpec` 任何搬法都 `bidir +1`（`player ↔ playstate` 或 `playstate ↔ utils`）且 `ui_to_player` 不降 |

`PlaySpec` 三条搬迁路径的模拟结果：

```
PlaySpec only -> playstate                      ui 19->19  bidir 24->25  new=player|playstate
PlaySpec + PlaybackRoute -> playstate           ui 19->19  bidir 24->25  new=playstate|utils
PlaySpec + PlaybackRoute + Capabilities         ui 19->19  bidir 24->25  new=playstate|utils
```

## Rollback

`git revert` 本提交：删 `PlaybackControl` / `MediaMetadataFactory`，
`CacheCleanupManager.enforceCapacity` 恢复包私有，`Source`+`extractor` 搬回 `player`，
`PlayerHelper` 恢复 `FileUtil` 调用，基线恢复。

## 搬迁时同步修掉的三个测试

`Source` + `extractor` 整簇搬家时，三个测试跟着移动并改了包声明：

| 测试 | 处理 |
|---|---|
| `StrmHttpTest` | `player.extractor` → `api.source` |
| `PlayerHelperTest` | `player` → `playstate` |
| `MpdSanitizerMatcherMethodContractTest` | `player.extractor` → `api.source`，**且它把源码路径写死成 `.../player/extractor/MpdSanitizer.java`，必须同步改成 `.../api/source/MpdSanitizer.java`** |

最后一条是搬家必然要改的：这类「源码文本锁」用字面路径读目标文件，
路径一变就 `FileNotFoundException`（表现为 `AssertionError`）。

## 验证

```
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac                  # BUILD SUCCESSFUL
bash gradlew :app:assembleArm64_v8aDebug :app:assembleArmeabi_v7aDebug # BUILD SUCCESSFUL（双 ABI）
bash gradlew :app:testArm64_v8aDebugUnitTest --rerun-tasks            # 全量
bash scripts/arch/dep-graph.sh   # ui_to_player 22→17, bidir 14→13
bash scripts/arch/guard.sh       # GUARD OK
```
