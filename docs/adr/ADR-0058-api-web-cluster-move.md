# ADR-0058：`api ↔ web` 用整簇搬类断开（`bidir 15 → 14`）

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T11-5
- **前置**：ADR-0057（`bidir 16 → 15`）

## Context

`bidir` 停在 15，差一对到本轮目标 ≤14。剩余候选里最小的是 `api ↔ web`（3 / 6）。

```
api -> web   3 条：TmdbSitePolicy -> WebHomeInlineVodStore
                    SiteApi       -> WebHomeInlineVodStore
                    VodConfig     -> WebHomeExtensionRegistry
web -> api   6 条：HomeWebBridge        -> SiteApi / VodConfig
                    HomeWebController   -> VodConfig
                    WebHomeThemeBridge  -> SiteApi / VodConfig
                    WebHomeExtensionRegistry -> VodConfig
```

### 上一轮为何失败

上一轮（ADR-0057 §本轮已试但回退 第 3 条）判定为「`Resolver` 是包私有接口，
搬家要扩散可见性」，**这个判断是错的**。

实测：

```
$ grep -n "interface Resolver" WebHomeInlineVodStore.java
250:    public interface Resolver {          ← 已经是 public
```

真正的阻断是**方法**不是接口：

```
$ sed -n '44p' WebHomeInlineVodStore.java
    static String put(JsonObject payload, Resolver resolver, Site originSite) {   ← 缺 public
```

`HomeWebBridge` 调的是这个 3 参重载。所以只需把**一个方法**加 `public`。

## Decision

把四个文件整簇搬到 `api/webhome`：

| 原位置 | 新位置 | 理由 |
|---|---|---|
| `web/WebHomeInlineVodStore` | `api/webhome/` | 它是 VOD 存储，被 `api` 的 `SiteApi`/`TmdbSitePolicy` 直接调用 |
| `web/ext/WebHomeExtension` | `api/webhome/` | 与 Registry 互相引用（同包无 import），必须成组 |
| `web/ext/WebHomeExtensionRegistry` | `api/webhome/` | 同上；且它依赖 `api.config.VodConfig`，搬过去反而消掉一条反向边 |
| `web/ext/WebHomeExtensionSourceStore` | `api/webhome/` | 同上 |

同时：

- `WebHomeInlineVodStore.put(JsonObject, Resolver, Site)` 由包私有改为 `public`；
- 测试 `WebHomeInlineVodStoreTest` 跟着搬到 `api/webhome` 包
  （它调用包私有的 `rememberOriginSite`，不搬就得再扩散一个方法的可见性）。

### 为什么指标会真的下降

`dep-graph.sh` 按**顶层包**分桶，`api/webhome` 的顶层包仍是 `api`。
所以搬家后：

- `api → web` 的 3 条 import 全部消失（目标类型现在就在 `api` 里，同包不计边）；
- `web → api` 的 6 条里，指向 `WebHomeExtensionRegistry` 的那条也消失（同包）。

**一个双向对需要两个方向同时存在**，`api → web` 归零即断开。

## Consequences

| 指标 | 前 | 后 |
|---|---:|---:|
| `bidirectional_pairs` | 15 | **14** ✅ |
| `ui_to_player_files` | 27 | 27 |
| `bean_history_files` | 57 | 57 |
| `setting_static_callsites` | 801 | 801 |
| `approved-drift` | 0 | **0** |

- `cycles` 从 1 个 31 包大环变成 2 个（21 包 + `ui↔web` 2 包）。
  **总参与包数 31 → 23，是改善**：`api` 从大环里被摘了出来，
  而 `ui ↔ web` 那一对本来就在，只是之前被并进大环。
- `java_lines` 578,233 → 578,235（+2，跨包新增的 import 行）。
- 基线剪掉 `["api","web"]`，`bidirectional_pairs_max` 15 → 14。

## Alternatives

- **A（采纳）：整簇搬到 `api/webhome`。** 模拟器先验证：`api→web` 3→0，零新增对。
- **B：只搬 `WebHomeInlineVodStore`。** 会留下 `web/ext` 与它分处两包，
  `WebHomeExtensionRegistry → WebHomeInlineVodStore` 变成新的跨包边，
  且 `web/ext` 内部三文件互相引用会断。**否决。**
- **C：把 `api` 的 `SiteApi`/`VodConfig` 搬进 `web`。** 这两者被 100+ 文件引用，
  搬动面远大于 3 条边。**否决。**
- **D：只加 `public` 不搬家。** 不改变任何 import，指标不动。**否决。**

## Rollback

`git revert` 本提交：四个类回到 `web` 与 `web/ext`，`put` 恢复包私有，
测试搬回 `web` 包，基线恢复 `["api","web"]` 与 15。

## 验证

```
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac            # BUILD SUCCESSFUL
bash gradlew :app:compileArm64_v8aDebugUnitTestJavaWithJavac    # BUILD SUCCESSFUL
bash gradlew :app:testArm64_v8aDebugUnitTest \
  --tests 'com.fongmi.android.tv.api.webhome.*' --tests 'com.fongmi.android.tv.web.*'  # OK
bash scripts/arch/dep-graph.sh   # bidir 15→14, ui_to_player 27
bash scripts/arch/guard.sh       # GUARD OK
bash scripts/arch/test-gate.sh   # 6,635/23/6,609，0 基线外
```
