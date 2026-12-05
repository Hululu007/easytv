# T4-58：`HistoryView` 第一批——只加接口 + `implements`，零调用点改动

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、裁决与执行范围

用户裁决「B 的命名 + A 的节奏」：`identity()` 而非 `getKey()`，其余按消费方语义命名，
但要分两批——**本批只加接口与 `implements`，不动任何调用点**。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| 接口定义 | 12 个只读成员，无 setter / 无 static | ✅ `HistoryDisplayPolicy.View` |
| `identity()` | 逐字返回 `key` | ✅ `return key;` |
| 契约测试 | `getKey() == identity()` 锁死 | ✅ 4 条用例 |
| 调用点改动 | **零** | ✅ 0 |
| `bean_history_files` | 不变（本批不迁） | **50**（未变） |
| `java_files` | ≤2701 | **2701**（未新增文件） |
| `java_lines` | ≤577,365 | **577,196** |
| `guard.sh` / `--self-test` | rc=0 | rc=0 / rc=0 |
| `test-gate` 双变体 | rc=0 | mobile **6,238** 过 / leanback **6,050** 过（各 21/20 已知） |
| 双变体 `assemble*Debug` | 通过 | mobile 2m03s / leanback 1m29s |

## 三、接口的落点：`HistoryDisplayPolicy.View`（嵌套）

### 3.1 两个被实测否掉的方案

**方案一：嵌套在 `History` 里。** 编译失败，Room 注解处理器抛：

```
java.lang.NullPointerException: Cannot invoke
    "javax.lang.model.element.TypeElement.getNestingKind()" because "typeElement" is null
```

Room 处理 `@Entity` 时无法接受实体类内嵌接口。

**方案二：独立 `HistoryView.java`。** 编译通过，但 `java_files` 从 2701 涨到 **2702**，
超上限 1。要腾名额就得删一个现有文件——候选的 `LutPipelineWarmupEffect`（34 行、零引用）
在 `player/lut` 播放层，按红线 1 的精神不该为了腾名额去动它。

**最终方案：嵌套在 `HistoryDisplayPolicy`。** 本类已经是对 `History` 的只读投影策略
（`project()` / `tmdbIdentity()`），把消费契约放在这里语义一致，且不新增文件。

### 3.2 语义上的代价

`History implements Diffable<History>, HistoryDisplayPolicy.View` 读起来不如
`implements HistoryView` 直白。这是 `java_files` 上限与 Room 限制共同挤压的结果，
不是设计偏好。若将来腾出文件名额，可以搬成独立的 `HistoryView.java`，`implements`
的写法随之恢复。

## 四、接口的 12 个成员

按用户给定的语义命名：

| 成员 | 对应实体的 |
|---|---|
| `identity()` | `getKey()` —— **逐字返回，不进接口的是 `getKey` 这个名字** |
| `getVodName()` | `getVodName()` |
| `getMediaType()` | `getMediaType()` |
| `getTmdbId()` | `getTmdbId()` |
| `getCid()` | `getCid()` |
| `getSiteKey()` | `getSiteKey()` |
| `getVodId()` | `getVodId()` |
| `getPosition()` | `getPosition()` |
| `getDuration()` | `getDuration()` |
| `getPlayer()` | `getPlayer()` |
| `getYear()` | `getYear()` |
| `getFlag()` | `getFlag()` |

**没有 setter，没有 static 方法**——由契约测试用反射验证。

## 五、契约测试（4 条）

`HistoryDisplayPolicyViewContractTest`：

1. `identityReturnsTheFrozenPrimaryKeyVerbatim` —— `identity()` 与 `getKey()` 逐字相等；
2. `identityTracksEveryKeyWrite` —— `setKey` 后 `identity()` 跟着变，不缓存；
3. `viewExposesNoSettersAndNoStaticMembers` —— 反射扫全部成员，无 `set*`、无 `static`；
4. `getKeyStaysOnTheConcreteClassButOutOfTheContract` —— `getKey()` 仍在 `History` 上
   （DAO/绑定代码在用），但不在接口里。

## 六、顺带修正的两个错误

### 6.1 「`getKey` 603 次 / 186 文件」是错的（用户指出，已核实）

那是**全仓 `.getKey()` 的统计**——`Vod.getKey()`、`Site.getKey()`、`Flag.getKey()`
全算进去，共 **814 次**。引用 `History` 的文件只有 **41 个 import / 基线口径 50 个**。
`T4-57` 文档已更正。

真正的 `History` key 拼接重复只有 **5 处**：

| 位置 | 形式 |
|---|---|
| `HistoryDisplayPolicy:81-82` | `cid + ":" + mediaType + ":" + tmdbId + ":" + historyKey` |
| `HistoryDisplayPolicy:113` | `mediaType + ":" + tmdbId` |
| `TmdbSeasonProgress:57` | `cid + ":" + mediaType + ":" + tmdbId + ":season:" + n` |
| `FollowingIdentity:24` | `"source:" + cid + ":" + siteKey + ":" + vodId` |
| `History` 内部的 `forPlaybackKey` / 重绑 | 复制与重绑，非独立拼接 |

### 6.2 我一直在拿错的地板比 `java_lines`

前十几批我按「基线 577,102」判断 `java_lines` 升降。**真实上限是 577,365**
（`debt-baseline.json` 与 `pinned.json` 的 `totals.java_lines_max` 都是 577,365）。
577,102 是 `capture` 时的快照值，不是 ceiling。

这解释了为什么本批 `java_lines` 577,196 我一度以为「超基线 94」——实际在限内 169 行。
**这不影响任何已提交批次的正确性**（它们都远低于上限），但影响了我的判断语气。

## 七、当前位置

分支 `master`，改动已通过双门禁与双变体构建，待提交。
`bean_history_files` 50、`java_files` 2701、`java_lines` 577,196。

## 八、下一步（恰好一个）

**第二批：迁移那 35 个「只当类型用」的文件**，把 `List<History>` 改成
`List<HistoryDisplayPolicy.View>`（或需要写入的地方仍用 `History`）。

按用户要求不与本批合并。第二批需要先逐文件判断「这个文件是否需要写回」——
需要写的必须保留 `History`，只读的才改成 `View`。
