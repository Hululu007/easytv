# T4-38：批次 2.1 第一步——`INTRO_SKIP_*` 常量归 `player`（调用点 573 → 562）

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

阶段 3 的收尾条件是「`setting_static_callsites` 与 `bean_history_files` 两条豁免必须关闭」。
`Setting` 门面化（批次 2.1）是它的前置。本批做 2.1 的第一刀，并同时量清 2.1 的真实规模。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| `offenders.setting_static_callsites` | 逐批下降 | **573 → 562**（-11） |
| `offenders.setting_static_files` | 逐批下降 | **110 → 107** |
| `totals.java_lines` | 只减不增（对照基线） | 基线 577,102 → **577,077**（-25） |
| `totals.java_files` | ≤2701 | 2700 |
| `deps.bidirectional_pairs` | ≤20 | **20**（保持） |
| `app_get_files` / `approved-drift` | 0 / 0 条 | **0 / 0**（保持） |
| `guard.sh` / `--self-test` | rc=0 | rc=0 / rc=0 |
| `test-gate` 双变体 | rc=0 | rc=0（mobile 6,229 过 / leanback 6,041 过） |
| 双变体 `assemble*Debug` | 通过 | mobile 0m21s / leanback 0m14s |

## 三、本批的实质发现：573 处里 109 处**根本不是设置读取**

把 `Setting.*` 引用按「后面跟不跟 `(`」分成两类：

```
total: 573    calls = 464    constants = 109
non-ui:       calls = 173    constants =  30
```

**109 处是常量引用**（`Setting.DETAIL_OPEN_FUSION`、`Setting.INTRO_SKIP_AUTO` 等），
其中 11 处甚至是 `Setting.class`。它们不是「依赖 Setting 门面去读配置」，
而是「从 Setting 里取一个枚举值」——这两件事在门禁里被算成同一个数字。

### 为什么这解释了 `setting_static_callsites` 一直难降

方案 §2.8 把 628 处都记为「静态引用」，但其中：
- **约 19% 是常量/Class 字面量**，与门面化无关，搬常量即可消；
- **约 63% 在 `ui/`**（359/573），而方案本身写明「`ui` 层 381 处**保留**，豁免」；
- 真正需要门面化的下层调用只有 **173 处**。

## 四、本批做的：`INTRO_SKIP_*` 归 `player`

这组常量（9 个）**只有 `player` 包用**（`IntroSkipKinds` 14 处、`IntroSkipPlayback` 8 处），
`Setting` 自己也用（读写方法的默认值）。处置：

1. 常量定义搬进 `player.IntroSkipKinds`（`OFF`/`AUTO`/`CONFIRM` + `KIND_*` 9 个）；
2. `player` 内 22 处引用改为 `IntroSkipKinds.*` 或裸名；
3. `Setting` 侧保留原常量名与值（内部 6 处读写方法仍在用），并注释说明归属。

`setting → player` 这条边**本来就有 24 条**，所以搬过去不新增包对。

结果：`player` 内 `Setting.*` 引用归零，全项目 `setting_static_callsites` -11，
涉及文件 110 → 107。

## 五、2.1 的真实规模（本批量清）

| 项 | 数量 | 说明 |
|---|---:|---|
| `Setting.*` 总引用 | 573 | 门禁口径 |
| 其中常量引用 | 109 | 与门面化无关，搬常量可消 |
| 其中真实调用 | 464 | 需要门面化 |
| `ui/` 内 | 359 | 方案明确豁免，保留 |
| **下层真实调用** | **173** | 2.1 的实际工作量 |

173 处里没有单一集中的成员（最高 `isIncognito` 12 处，且它**已经**是 `SettingSource` 转发）。
所以 2.1 无法靠「迁几个高频方法」解决，只能按包逐个改调用点。

## 六、当前位置

分支 `master`，改动已通过双门禁与双变体构建，待提交。

## 七、下一步（恰好一个）

继续 2.1：下一个可批量处置的是 `bean/TmdbVideo.java`（`LANGUAGE_SIMPLIFIED`/`LANGUAGE_TRADITIONAL`
两个常量）与 `api/CspWarmup.java`（`CSP_WARMUP_CUSTOM`）——同属「常量放错包」，
每个 1–2 处，可合并为一批。

但 `173` 处真实调用需要逐点改写，**每批只能覆盖 5–15 处**，与方案 §2.1「按包注入、
每包一个可独立回滚的提交」一致。这是一条 15–25 批的路线，不是一批能完成的。
