# T4-42：批次 2.1 六个高频成员迁移（549 → 513）+ 删两个死弹窗（13,156 → 12,989）

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

`T4-41` 的全量分类给出可迁集合：152 处非 `ui` 调用里 76 处属第 1 类（纯直通），
其中 42 处集中在 6 个成员上。本批执行这 6 个成员。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| `offenders.setting_static_callsites` | 逐批下降 | **549 → 513**（-36） |
| `offenders.setting_static_files` | 逐批下降 | **105 → 94**（-11） |
| `totals.java_lines` | 只减不增（对照基线） | 基线 577,102 → **576,958**（-144） |
| `extremes.tmdb_detail_lines` | 只减不增 | **13,156 → 12,989**（-167） |
| `deps.bidirectional_pairs` | ≤20 | **20**（保持） |
| `app_get_files` / `approved-drift` | 0 / 0 条 | **0 / 0**（保持） |
| `setting-calls-classify.py` K1 | 下降 | **76 → 41**；K2 28 不变、K3 48 不变 |
| `guard.sh` / `--self-test` | rc=0 | rc=0 / rc=0 |
| `test-gate` 双变体 | rc=0 | rc=0（mobile 6,229 过 / leanback 6,041 过） |
| 双变体 `assemble*Debug` | 通过 | mobile 1m31s / leanback 1m20s |

## 三、6 个成员的迁移

登记 6 个键（键名与默认值逐字照抄 `Setting` 原实现）：

| 成员 | 键 | 默认 | 非 `ui` 处数 |
|---|---|---|---:|
| `isIncognito` | `INCOGNITO` | `false` | 12 |
| `getShellProxyUrl` | `SHELL_PROXY_URL` | `""` | 8（含 `setting` 包内 5 处，未动） |
| `getAiConfig` | `AI_CONFIG` | `""` | 6 |
| `getKeyword` | `KEYWORD` | `""` | 6 |
| `getTmdbConfig` | `TMDB_CONFIG` | `""` | 5 |
| `getShellProxyRules` | `SHELL_PROXY_RULES` | `""` | 5 |

19 个文件被改写（`api`/`bean`/`browse`/`following`/`playback`/`server`/`service`/`subtitle`/`title`/`viewing`）。

**两处刻意不动**：

- `setting/ProxySetting.java` 的 7 处——它与 `Setting` 同包，调门面不是跨层依赖；
- `ui/` 内全部——方案的 `ui` 豁免。

分类器验证：**K1 76 → 41，K2 28 不变，K3 48 不变。** 这正是「只迁第 1 类」的预期形状。

## 四、行数：一次意外的大回收

迁移本身让 `java_lines` 涨到 577,126（超基线 24 行）——`SettingKeys` 新常量 + 20 个文件的
import 与更长的表达式都是净增。

求助 `dead-symbols.py`，发现 `TmdbDetailActivity` 里两个 SAFE 方法：

```
showMovieDialog(Episode)                92 行
showTmdbEpisodeDialog(Episode, int, JsonObject, List, List)  75 行
```

核实：全项目（含 `test`/`testMobile`/`testLeanback`）**零引用**，是 `private`，
`dead-symbols.py` 判 SAFE。删除后一次回收 167 行。

**这两处恰好是 `T4-28` 记录过的「源码文本断言锁住死代码」的实例**——
`TmdbDetailActivityLayoutTest` 里有一条断言要求这三处 `TmdbPhotoAdapter` 构造共存，
其中两处就在这两个方法体内。

## 五、按 §2.9.4 退役一条断言，并记 ADR-0014

删方法后 mobile 单测红 1 条（聚合用例 `theme` 里的
`mobileLegacyDetailPhotoCardsOpenOnFirstTapAcrossDetailFlows`）。

判定 **分类 C**：它断言的是「源码文本包含某三个字符串」，无行为语义；而它守护的
三个构造点已有两个不存在，**这条约束在当前代码里没有对象**。

处置：退役该条断言，保留同用例内的 `showPhotoDialog` 与 adapter holder 断言，
并在 `docs/adr/ADR-0014-retire-dead-detail-dialog-assertion.md` 记录放弃了哪项保护、
如何回滚（必须方法+断言同批恢复）。

## 六、当前位置

分支 `master`，改动已通过双门禁与双变体构建，待提交。

## 七、2.1 进度

| 项 | 起点 | T4-39 后 | 本批后 |
|---|---:|---:|---:|
| `setting_static_callsites` | 573 | 549 | **513** |
| `setting_static_files` | 110 | 105 | **94** |
| 分类器 K1（可迁） | 76 | 76 | **41** |

**剩余 41 处第 1 类可迁**，分散在约 20 个成员上（每个 1–2 处）。
按 `T4-41` 的边界，K2/K3 共 76 处按定义永久留在门面。

## 八、下一步（恰好一个）

继续迁剩余 41 处第 1 类调用。它们是长尾（每个成员 1–2 处），
需要逐个核实键名与默认值——不能批量替换。预计 3–4 批。
