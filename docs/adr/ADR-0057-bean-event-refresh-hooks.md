# ADR-0057：`bean ↔ event` 用 `:core` 注册式反转断开

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T11-3

## Context

`bidirectional_pairs` 在 ADR-0054/0055/0056 后为 16。按边数排序，最小的是
`node ↔ playback`(3) 与 `bean ↔ event`(7)。

### `node ↔ playback` 判定为「真实双向协作」，不动

```
node -> playback  2 条：OriginNodeService -> OriginSessionBootstrap / OriginStorageContext
playback -> node  1 条：OriginSessionService -> NodeRuntime.openOrigin/originPorts/closeOrigin
```

`node` 是 origin 进程的宿主，`playback` 是租约的消费者，两边互相需要对方的
生命周期入口。把 `OriginSessionBootstrap` 搬进 `node` 会让 `playback → node`
从 1 条涨到 8 条以上（`playback/origin` 有 7 处用它），**净恶化**。
这是真实的协作耦合，不是可以单边搬掉的层级错位。

### `bean ↔ event` 的实测形状

```
bean -> event  3 条：Backup -> ConfigEvent, RefreshEvent;  History -> RefreshEvent
event -> bean  4 条：RefreshEvent -> Vod;  CastEvent -> Config, Device, History
```

`event → bean` 那 4 条是**事件载荷**（`RefreshEvent.vod(Vod)` 之类），
要断就得改事件签名，波及全部订阅方。

`bean → event` 那 3 条则是**单点发布**：没有返回值、没有回调。

```
Backup:  RefreshEvent.keep() / .history() / .home() / ConfigEvent.common()
History: RefreshEvent::history   （静态 Runnable）
```

**断 3 条比断 4 条便宜，且不动任何签名。**

## Decision

在 `:core` 新增 `RefreshHooks`（4 个方法），`App` 启动时注册实现：

```java
public interface Impl {
    void keep();          // RefreshEvent.keep()
    void history();       // RefreshEvent.history()
    void home();          // RefreshEvent.home()
    void configCommon();  // ConfigEvent.common()
}
```

`bean/Backup.java` 与 `bean/History.java` 改调 `RefreshHooks`，
不再 import `event` 包。

## Consequences

| 指标 | 前 | 后 |
|---|---:|---:|
| `bidirectional_pairs` | 16 | **15** |
| `ui_to_player_files` | 27 | 27 |
| `bean_history_files` | 57 | 57 |
| `setting_static_callsites` | 801 | 801 |
| `approved-drift` | 0 | **0** |

- `bean → event` 3 条归零；`event → bean` 4 条保留（事件载荷，不动）。
- 新增 `core/RefreshHooks.java`（约 60 行），`java_files` +1、`java_lines` +62，
  按 ADR-0046 先例重冻三项 `*_max`。
- 基线剪掉 `["bean","event"]`，`bidirectional_pairs_max` 16 → 15。

## Alternatives

- **A（采纳）：`:core` 注册式反转。** 断 3 条，零签名改动。
- **B：改 `event → bean` 的 4 条。** `RefreshEvent.vod(Vod)` 等被 9 个包订阅，
  改签名波及面远大于 3 条边的收益。**否决。**
- **C：把 `event` 包整个搬进 `bean`。** `event` 被 9 个包引用，搬进 `bean`
  会让 `bean` 变成事实上的「事件中心」，加剧而非缓解耦合。**否决。**
- **D：断 `node ↔ playback`。** 已实测会净恶化（见 Context）。**否决。**

## 本轮已试但回退的三条路径（附原因）

1. **`PlaybackRouteRegistry` → `diagcontract`**：搬成功、`server → player` 4→2，
   但对未断（`player → server` 仍 4 条）；继续搬 `DiagnosticControls` 时发现它
   同包依赖 `PlaybackDiagnosticCollector` / `FelBindProbeControl`，
   后者又依赖 `player.ExternalCoreLoader`——搬出去会让 `diagcontract → player`
   变成**新对**。**完整回退。**
2. **`Media.java` 窄接口 `PlaybackState`**：8 方法、1 个调用点，
   **违反规则 1**（≥3 个真实调用点）。**回退。**
3. **`WebHomeInlineVodStore` / `WebHomeExtensionRegistry` → `api`**：
   `HomeWebBridge` 需要 `WebHomeInlineVodStore.put(JsonObject, Resolver, Site)`，
   而 `Resolver` 是包私有接口——搬家要求同时扩散它的可见性，成本超出 3 条边的收益。
   **完整回退。**

## Rollback

`git revert` 本提交：删除 `core/RefreshHooks.java`，`App` 去掉注册块，
`Backup`/`History` 改回 `event` 包，基线恢复 `["bean","event"]` 与 16。

## 验证

```
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac   # BUILD SUCCESSFUL
bash scripts/arch/dep-graph.sh   # bidir 16→15, ui_to_player 27
bash scripts/arch/guard.sh       # GUARD OK
bash scripts/arch/test-gate.sh   # 6,635/23/6,609，0 基线外
```
