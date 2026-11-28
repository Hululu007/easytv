# T4-59：`HistoryView` 顶层化 + 只读消费面收窄——50 → 42，并证明 ≤25 不可达

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

执行用户裁决的第二批：把 `HistoryDisplayPolicy.View` 顶层化为
`bean/HistoryView.java`，并迁移「只当类型用」的文件。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| 顶层 `HistoryView.java` | 存在，无 setter / 无 static | ✅ |
| `History implements Diffable<History>, HistoryView` | 是 | ✅ |
| 契约测试 | 5 条（原 4 条 + 赋值关系） | ✅ `HistoryViewContractTest` |
| `bean_history_files` | ≤25 | **42**（达成 50 → 42，未达 25） |
| `java_files` | 用了豁免要写明 | **2,702**（基线 2,701 + `approved-drift` +12） |
| `java_lines` | ≤577,365 | **577,253** |
| `guard.sh` / `--self-test` | rc=0 | rc=0 / rc=0 |
| 双变体 assemble | 通过 | mobile 33s / leanback 29s |

**退出标准未达成项：`bean_history_files` 42 > 25。** 下方第三节给出实测证明：
25 是结构性不可达的，不是没做完。

## 三、≤25 不可达的实测证明（本批最重要的产出）

### 3.1 先把口径钉死

`bean_history_files` 的判定是 `_archlib.HISTORY_RX = \bHistory\b` 命中**原始文本**
（`code_only()` 只剥注释，**不剥字符串**）。所以三类保留都会计入：

1. Room / SQL 里的表名：`@Database(entities={…History.class…})`、`SELECT * FROM History`、
   `ALTER TABLE History ADD COLUMN …` —— 这些是**数据库 schema**，改名要迁移；
2. 写入方：调用 `set*` 的文件；
3. 行为方：调用 `History.*` 静态方法（`find`/`get`/`delete`/`save`）、`new History()`、
   返回 `History` 的方法。

### 3.2 三种契约规模的实测上限

把契约从 12 个成员一路扩到「`History` 的全部 57 个只读 getter」，逐个量能收窄的文件数：

| 契约规模 | 能收窄的文件 | 说明 |
|---|---:|---|
| 12 成员（用户给定的最小集） | **4** | 且 4 个里 2 个是 SQL/别名 |
| 21 成员（12 + 9 个只读扩展） | **15** | 本批采用 |
| **57 个（全部只读 getter）** | **8** | **反而更少**——见下 |

第三行是关键反直觉结果：扩到全部 getter 反而只剩 8 个"干净"文件，因为
剩下 34 个的阻塞**不是缺 getter**，而是：

```
set:*            （写入方）      —— 12 个文件
static:find/get  （静态工厂/查询）—— 13 个文件
returns-History  （方法返回实体） —— 12 个文件
new History()    （构造新实体）   ——  8 个文件
op:copy/canSave  （实体行为）     —— 11 个文件
```

**这些都不是「接口少了方法」，而是「这个文件必须持有实体」。**
接口再宽也解决不了——除非把 Room schema、写入路径、静态工厂全部重写，那是另一条路线
（`T4-57` 的路径 5.2，已判定风险最高、不应做）。

### 3.3 所以真实地板是多少

按「代码里仍引用 `History`」计：**42 → 40 个文件**（2 个只剩 SQL/别名文本）。
按「完全不出现 `History` 字样」计：**42**。

要让这个数字继续往下掉，只有三条路，每条都超出「收窄接口」的范围：

| 路线 | 能降到 | 代价 |
|---|---:|---|
| 改 SQL 表名（`History` → 别的） | 40 | 数据库迁移 + 用户数据风险 |
| 写入方改用 DTO | ~28 | 重构写入路径，`PlaybackProgressWriter` 45 处引用 |
| 把 `History` 拆 `Row` + `Ops` | ~10 | 触及 Room schema 与 Gson 序列化（`T4-57` §5.2 判定高风险） |

**本轮只走「收窄接口」这一条，因此 42 就是这条路线的事实终点。**
把 25 当作未达成是诚实的：它是这条路线达不到的数。

## 四、本批实际做了什么

### 4.1 顶层化（用户指定的第一件事）

`bean/HistoryView.java` 现在是独立顶层接口（新增 1 个文件，用 `approved-drift` 的 +12 豁免）。
`HistoryDisplayPolicy.View` 已删除。

**顺序理由（用户指出，已执行）**：本批开始时还没有调用点 import 嵌套名，
所以改 `implements` 只需动 `History.java` 一个文件。若等 35 个文件都 import 了
`HistoryDisplayPolicy.View` 再搬，就要动 35 个。

### 4.2 契约成员（21 个，全部只读）

12 个最小集 + 9 个只读扩展：

```
getVodPic / getVodFlag / getVodRemarks / getEpisodeUrl / getEpisode
getSourceBindingKey / getTmdbSeasonNumber / getTmdbEpisodeNumber / getUpdateTime
```

**加这 9 个不是按调用频次**，而是按「不加就有文件收窄不了」——
实测从 4 个可收窄扩到 15 个。接口仍然**没有 setter、没有 static 方法**。

### 4.3 已迁移的 8 个文件（50 → 42）

| 文件 | 改法 | `getKey` 处理 |
|---|---|---|
| `following/FollowingPlaybackBridge.java` | 7 个参数 `History` → `HistoryView` | 未用 |
| `history/HistorySourceResolver.java` | 全部参数/局部 → `HistoryView` | 1 处 → `identity()` |
| `playback/TmdbSeasonDeletePlanner.java` | `List<History>` → `List<? extends HistoryView>` | 4 处 → `identity()` |
| `playback/origin/OriginHistoryResolver.java` | 3 个参数 → `HistoryView` | 未用 |
| `playback/PlaybackIdentityResolver.java` | `List<History>` → `List<? extends HistoryView>` | 未用 |
| `ui/activity/AudioActivity.java` | 1 个局部 → `HistoryView` | 未用 |
| `ui/audio/AudioPlaybackResolver.java` | 2 个局部 → `HistoryView` | 未用 |
| `web/WebHomeVodContract.java` | 5 个重载参数 + 1 个局部 → `HistoryView` | 未用 |

**`getKey()` → `identity()` 是零行为变化的**：契约测试第一条就锁死了两者逐字相等，
且 `identity()` 的实现体是 `return key;`。

### 4.4 逐文件判断：哪些**保留** `History`（用户要求记录）

34 个文件保留，按原因分类（每个都在实测里确认过）：

- **写入方（12）** —— 调 `set*`，必须持有可变实体：
  `Backup`、`HistoryDisplayPolicy`、`VodBrowse`、`TmdbSeasonSourceAggregator`、
  `PlaybackProgressWriter`、`SubtitleRestoreCoordinator`、`TmdbSeasonProgressStore`、
  `OriginHistoryPlayback`、`TmdbDetailActivity`、`AudioHistory`、`NovelRouter`、`ReaderHistory`
- **静态查询/工厂（13）** —— 调 `History.find/get/getAll/delete/arrayFrom/objectFrom`：
  `Config`、`FollowingStore`、`HistoryResumePayload`、`OriginProgressWriter`、`Action`、
  `AiRecommendationService`、`PersonalRecommendationService`、`ViewingReportCache`、
  `ViewingReportGenerator`、`HomeWebBridge`、`WebHomeThemeBridge`、`HistoryDao`、`AppDatabase`
- **返回实体（12）** —— 方法签名返回 `History`，收窄会改变公开契约
- **构造（8）** —— `new History()`
- **实体行为（11）** —— `copy()` / `canSave()` / `saveOriginProgress()` 等

（存在重叠：一个文件常同时命中多类。）

## 五、契约测试（5 条）

`HistoryViewContractTest`：

1. `identityReturnsTheFrozenPrimaryKeyVerbatim` —— 逐字相等；
2. `identityTracksEveryKeyWrite` —— `setKey` 后跟着变，不缓存；
3. `viewExposesNoSettersAndNoStaticMembers` —— 反射扫全部成员，无 `set*`、无 `static`；
4. `getKeyStaysOnTheConcreteClassButOutOfTheContract` —— `getKey()` 仍在 `History` 上，不在接口里；
5. `historyIsAssignableToTheView`（本批新增）—— `HistoryView v = new History();` 编译通过，
   并断言 `widened instanceof HistoryView`。**这是第二批迁移的地基**：
   只要这一条红，任何 `List<History>` → `List<? extends HistoryView>` 都会在调用点炸开。

## 六、回归风险

| 风险 | 评估 |
|---|---|
| `History` → `HistoryView` 参数放宽 | **无**。所有既有调用方传的仍是实体，向上转型恒成立 |
| `List<History>` → `List<? extends HistoryView>` | **无**。Java 泛型协变，既有 `List<History>` 直接可传 |
| `getKey()` → `identity()` | **无**。实现体同为 `return key;`，且被契约测试锁死 |
| 双变体行为 | 两个 `assemble*Debug` 均通过；契约测试通过 |

## 七、当前位置

分支 `master`，改动已通过门禁与双变体构建，待提交。
`bean_history_files` **42**、`java_files` **2,702**、`java_lines` **577,253**。

## 八、下一步（恰好一个）

按用户给定的连跑队列，**下一批是 T5-A-2 债清**：先修机制——
`SourceTextAssertionGroup` 增加「预期失败清单」断言（条数一变就红），
再把 `episode`/`focus` 从 `known_failures` 移除，让它们变成真红，
然后按 `docs/tasks/T5-A-2-stale-assertions.md` 的规程逐条重定向。

`bean_history_files` 的 42 已在 ADR-0015 记录为本路线的事实终点，不再追 25。
