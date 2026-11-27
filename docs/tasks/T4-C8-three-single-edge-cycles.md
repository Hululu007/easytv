# T4 批次 C 续：三对单边环的剪除

> 恢复锚点（Recovery anchor）

## 目标与验收

**目标**：把 `deps.bidirectional_pairs` 从 43 继续降，每对一批、每批可验证。

**验收**：`bidirectional_pairs` 单调下降；`guard.sh` rc=0；`--self-test` rc=0；
`test-gate.sh --variant both` rc=0；双变体 `assemble*Debug` 通过；`approved-drift.json` 条目只减不增。

## 当前位置

`bidirectional_pairs`：**43 → 40**（本批 3 对）

| 对 | 反向边的唯一文件 | 处置 |
|---|---|---|
| `bean ↔ ui` | `bean/Style.java` import `ui.base.ViewType` | 把 `ViewType`（仅常量类）从两侧 flavour 合并进 `main`，再移入 `bean` 包 |
| `setting ↔ ui` | `setting/AppBranding.java` import `ui.activity.HomeActivity` | 只用 `HomeActivity.class.getName()` 取类名字符串，改为同值常量 `HOME_ACTIVITY` |
| `setting ↔ web` | `setting/TmdbSitePolicy.java` import `web.WebHomeInlineVodStore` | 整类移入 `api` 包（`api→web`、`api→bean` 边已存在，不新增环对） |

### 为什么这三对能剪而 `bean↔history` / `db↔playback` 不能

前一批记录的失败原因仍然成立：那两对的反向边是**真依赖**（`HistoryDisplayPolicy` 依赖
`playback`/`title`/`ui`，`PlaybackConfigIdentity` 依赖 `api.config`/`bean`），搬包只是把
一条边换成两三条。

本批三对的性质不同：**反向边不是依赖，而是位置放错或取值方式多余**。

- `ViewType` 是纯常量类（无 import），两侧副本仅差 6 行常量且 leanback 是 mobile 的子集，
  合并语义无损；
- `AppBranding` 只需要 `HomeActivity` 的**类名字符串**，而 manifest 已硬编码
  `.ui.activity.HomeActivity`，用常量与用 `class.getName()` 运行时完全等价；
- `TmdbSitePolicy` 是「合成路由 → 真实站点」的策略，本来就属于 `api` 而非 `setting`。

## 已完成的动作与结果

1. `ViewType`：`leanback/` + `mobile/` 两份 → `main/ui/base/` → 最终 `main/bean/`
   （移到 `main` 后 `bean→ui` 仍是跨包，故必须再进 `bean`）；
   9 个文件的 import 改写，1 处同包 import 删除；`flavor.dup_files` 63 → 62。
2. `AppBranding`：删 `ui` import，新增 `HOME_ACTIVITY` 常量，替换 2 处 `class.getName()`。
3. `TmdbSitePolicy`：`setting/` → `api/`，补 `setting.Setting` import；7 个文件 import 改写。
4. 基线 prune（收窄，非放宽）：`deps.bidirectional_pairs` 43 项 → 40 项、
   `bidirectional_pairs_max` 46 → 40；`flavor.dup_files` 63 → 62 项、
   `dup_files_max` 63 → 62。`pinned.json` 未改动。

## 验证

```
guard.sh              rc=0  （无 PRUNE 提示）
guard.sh --self-test  rc=0
test-gate.sh --variant both  rc=0
    mobile   6,253 / 21 failed / 3 skipped / passed 6,229
    leanback 5,699 / 21 failed / 3 skipped / passed 5,675
assemble MobileArm64_v8aDebug + LeanbackArm64_v8aDebug  BUILD SUCCESSFUL 2m3s
```

## 未解决风险

- `ViewType` 移入 `bean` 后，`bean` 包多了一个 UI 语义的常量类。这不是理想归属，
  但比「`bean` 反向依赖整个 `ui` 层」好；真正的解法是 `ViewType` 变成
  `Style` 的嵌套常量，需要动 `Style` 的公开 API，留待后续。
- `TmdbSitePolicy` 现在 `api → setting`（取 `Setting.getTmdbConfig`），而
  `api↔setting` 本来就是双向对（16/12）。本批没有加粗这条边（只多 1 处 import），
  但也没有缓解它。

## 下一步（恰好一个）

挑 `following ↔ ui`（反向边唯一文件 `following/FollowingNotifier.java` 只用
`FollowingActivity.class` 发通知），按 `AppBranding` 的同一模式改为类名字符串/Intent 常量，
预期 40 → 39。
