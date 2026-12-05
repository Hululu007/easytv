# T4-41：批次 2.1 全量分类——152 处非 `ui` 调用里 **76 处可迁，76 处不可迁**

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。
> 本批**纯测量，零代码改动**（新增一个可复现的分类脚本）。

## 一、目标

`T4-40` 论证了 `Setting` 的公开方法分三类、只有第一类可迁，并估「可迁约 60–80 处」。
本批做全量逐条分类，得出准确数字。

## 二、方法

新增 `scripts/arch/setting-calls-classify.py`（可复现）：

1. 解析 `Setting.java` 全部顶层方法体（剥注释与字符串字面量）；
2. 扫描 `app/src/main` 下**非 `ui/`** 的每处 `Setting.xxx(` 调用；
3. 按被调方法的**方法体**判定类别：

| 类 | 判据 | 处置 |
|---|---|---|
| **1 纯直通** | 方法体是一次 `Prefers.getX(...)` 或 `Prefers.put(...)` 或 `SettingSource.current().getX(...)` | **可迁** |
| **2 复合谓词** | 方法体是「由其它状态派生」或「不是普通读写」 | 留在门面 |
| **3 有状态** | 有副作用、读原始偏好 map 做迁移、反序列化、或委托给另一个 `Setting` 方法 | 留在门面 |

重载方法取**最不可迁**的判定（安全优先）。

## 三、结果

```
non-ui Setting.* calls: 152
  class 1 (pure, migratable):  76   (50.0%)
  class 2 (composite, stays):  28   (18.4%)
  class 3 (stateful, stays):   48   (31.6%)
```

### 可迁的 76 处，按成员

| 成员 | 处数 | 键 |
|---|---:|---|
| `isIncognito` | 12 | `incognito`（**已是 SettingSource 转发**） |
| `getShellProxyUrl` | 8 | `shell_proxy_url` |
| `getAiConfig` | 6 | `ai_config` |
| `getKeyword` | 6 | `keyword` |
| `getTmdbConfig` | 5 | `tmdb_config` |
| `getShellProxyRules` | 5 | `shell_proxy_rules` |
| `isDriveCheck` / `isShellProxy` / `isSiteHealthSort` / `isWebHomeExtension` | 各 3 | 同名键 |
| 其余 15 个成员 | 各 1–2 | — |

**58% 的可迁量集中在 6 个成员上**（`isIncognito` 12 + `getShellProxyUrl` 8 +
`getAiConfig` 6 + `getKeyword` 6 + `getTmdbConfig` 5 + `getShellProxyRules` 5 = 42/76）。
这批可以一次批量做完。

### 不可迁的 76 处，按原因

| 原因 | 处数 |
|---|---:|
| 由其它状态派生（K2） | 30 |
| 多次读取或条件逻辑（K3） | 22 |
| 反序列化（K3） | 12 |
| `Prefers` 与其它逻辑组合（K3） | 11 |
| 非普通读写（K2） | 10 |
| 写后有副作用（K3） | 3 |
| 未解析（已核实：局部 `Setting` 类型遮蔽，已排除） | 0 |

高频的不可迁成员：`isHistoryAggregationEffective` 9、`isPersonalRecommendation` 9、
`getLanguage` 6、`getTmdbMatchCache` 5、`getInterfaceFailoverMode` 4、`hasFileAccess` 4。

## 四、这个数字意味着什么

### 4.1 `setting_static_callsites` 的地板是 456，不是 0

当前 549 处。其中：
- `ui/` 内约 359 处（方案豁免，不动）；
- 非 `ui` 里 **76 处可迁**（本批结论）；
- 非 `ui` 里 **76 处不可迁**（第 2/3 类，按定义留在门面）。

所以 2.1 全部做完后，这个指标的实际地板是 `549 − 76 = 473`（含 `ui/`），
而不是 0。**「归零」这个目标按现有语义不可达**，与 `T4-36` 对阶段 3 的结论同构。

### 4.2 但 76 处是可执行且真实的收益

- 6 个高频成员一次批量可做完 **42 处**（55%）；
- 剩余 34 处分散在 15 个成员，每个 1–2 处；
- 每处都是「把 `Setting.getX()` 换成 `SettingSource.current().getX(SettingKeys.KEY, DEFAULT)`」，
  键名与默认值逐字照抄——**这是机械改写，风险由 `SettingKeys` 的单点登记兜住**。

### 4.3 分类脚本本身是交付物

它让「还能迁多少」从估算变成可复核的数字，且每次改动后能重跑验证。
本批之前所有关于 2.1 工作量的数字（628 / 218 / 173 / 149 / 60–80）都是估算，
只有这次的 76/28/48 是逐条判定。

## 五、顺带修正的两个分类器缺口

初版分类器有 3 处误判，都已修：

1. **`isIncognito` 被归 K2**：它走的是 `SettingSource.current().getBoolean(...)`，
   已经是迁移后的形态。分类器原先只认 `Prefers.*`，现在也认 `SettingSource.current().*`。
2. **`Setting.create()` 被当成设置读取**：`api/parser/LiveParser` 里 `Setting` 是局部类型
   （`api.parser.Setting`），遮蔽了门面。分类器现在跳过 `create`/`builder`/`of` 这类构造名。
3. **`isSubtitleAutoMatchEnabled` 没被解析**：它在 `Setting.java` 里缩进是 3 空格而非 4，
   签名正则没匹配到。现在允许 3–4 空格。

**这三处说明：任何用文本特征做的分类都需要抽样复核。** 不抽查就会把 75 报成 63。

## 六、当前位置

分支 `master`，本批新增一个脚本与本文档，待提交。
`setting_static_callsites` 549（未变）。

## 七、下一步（恰好一个）

按本批数字执行第 1 类的批量迁移：先做 6 个高频成员的 42 处
（`isIncognito` 12、`getShellProxyUrl` 8、`getAiConfig` 6、`getKeyword` 6、
`getTmdbConfig` 5、`getShellProxyRules` 5），每个成员单独登记 `SettingKeys`，
改完重跑分类脚本验证 K1 下降、K2/K3 不变。

预计 3–4 批做完 76 处。这批路线不需要额外授权——它是纯机械改写 + 单点键名登记。
