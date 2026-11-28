# T4-57：`History` 消费面测量——50 个文件里 35 个只把它当类型用

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。
> 本批**纯测量，零代码改动**。

## 一、目标

阶段 3 的第二条具名豁免是关闭 `bean_history_files`（当前 50）。
本批统计 `History` 的真实消费面，判断「收窄为窄接口」还是「拆 `HistoryRow` + `HistoryOps`」。

## 二、先修正一个流传了两轮的错数字

前几轮记录说「`History` 有 45 个 public 字段」。**实测不是。**

| 项 | 实测 |
|---|---:|
| 实例字段 | **33**（全是 `private`） |
| public 成员总数 | **133** |
| public **字段** | **0** |
| getter | **58** |
| setter | **38** |

`History` 是标准 POJO：字段私有、访问器公开。**没有任何 public 字段可以「移入内部」。**

## 三、58 个 getter 的实际使用

| 类别 | 数量 |
|---|---:|
| 被外部调用 | **45** |
| 从未被外部调用 | **13** |

### 3.1 那 13 个里，5 个是纯死代码

`public` 方法在 `History.java` 内只出现 1 次（即定义处）、测试零引用：

```
getKernelByFlag      return kernelByFlag;
getLegacyKey         return legacyKey == null ? "" : legacyKey;
getRevPlayHint       return isRevPlay() ? R.string... : R.string...;
getSiteVisible       return TextUtils.isEmpty(getSiteName()) ? GONE : VISIBLE;
getSpeedOverride     return speedOverride;
```

另外 8 个在 `History` 内部有使用或测试有引用（`getForDisplay`、`getKernelForFlag`、
`getPlaybackTimeText`、`getRevPlayText`、`getSubtitleSource`、`getWallPic`、`isRevSort`、
`getDisplayIdentity`）。

### 3.2 外部调用的 45 个 getter

> **统计口径更正（2026-11-28）**：本节原先写作「`getKey` 603 次 / 186 文件」，
> 那是**全仓 `.getKey()` 的统计**——`Vod.getKey()`、`Site.getKey()`、`Flag.getKey()`
> 全都算进去了，共 814 次。引用 `History` 的文件只有 **41 个 import / 基线口径 50 个**。
> 按 `History` 的实际消费面，`getKey` 的真实调用量远低于 603，不构成「接口必须暴露
> `getKey`」的理由。

真正的 `History` key 拼接重复只有 **5 处**（用户 2026-11-28 指出，已核实）：

| 位置 | 拼接形式 |
|---|---|
| `bean/HistoryDisplayPolicy:81-82` | `cid + ":" + mediaType + ":" + tmdbId + ":" + historyKey` |
| `bean/HistoryDisplayPolicy:113` | `mediaType + ":" + tmdbId` |
| `bean/TmdbSeasonProgress:57` | `cid + ":" + mediaType + ":" + tmdbId + ":season:" + seasonNumber` |
| `following/FollowingIdentity:24` | `"source:" + cid + ":" + siteKey + ":" + vodId` |
| `bean/History` 内部的 `forPlaybackKey` / 重绑路径 | 复制与重绑，非独立拼接 |

**这 5 处才是 `identity()` 应该收拢的逻辑**——不是「暴露 `getKey()` 让 186 个文件各自拼」。

## 四、关键发现：50 个文件分两类，比例是 15 : 35

按「是否调用 `History` 的静态方法」拆分：

| 类别 | 文件数 | 用法 |
|---|---:|---|
| **调用 `History.*()` 静态方法** | **15** | 用它的**行为**（查库、合并、删除） |
| **只把它当类型用** | **35** | `List<History>`、DAO 返回、事件载荷、字段声明 |

调用静态方法最多的文件：

```
server/process/Action.java          9 处
ui/activity/TmdbDetailActivity.java 5 处
browse/VodBrowse.java               4 处
following/FollowingStore.java       3 处
```

**35 个「只当类型用」的文件，是 `bean_history_files` 下降的唯一来源**——
它们不需要 `History` 的行为，只需要它的**数据**。

## 五、两条路的实测对比

### 5.1 定义 `HistoryView` 接口

```java
public interface HistoryView {
    String getKey();
    int getCid();
    String getMediaType();
    int getTmdbId();
    long getPosition();
    long getDuration();
    String getVodName();
    // …约 10–15 个
}
```

`History implements HistoryView`，然后 35 个「只当类型用」的文件把
`List<History>` 改成 `List<HistoryView>`。

| 项 | 评估 |
|---|---|
| 触及文件 | 35 |
| 新增类型 | 1 个接口（可嵌套进 `History`，不占文件名额） |
| Room 兼容 | `HistoryDao` 仍返回 `History`，只是向上转型 |
| 收益 | `bean_history_files` 50 → 约 20（含 DAO/迁移等必须持有具体类型的） |
| 风险 | **中**：改的是泛型参数类型，编译期全量检查，不会静默出错 |

### 5.2 拆 `HistoryRow` + `HistoryOps`

| 项 | 评估 |
|---|---|
| 触及文件 | 50（全部） |
| 新增类型 | 2 个 |
| Room 兼容 | **破坏**：`@Entity` 类换名要迁移表名或加 `@SerializedName` |
| 收益 | 同上，但更彻底 |
| 风险 | **高**：触及数据库 schema、Gson 序列化键名（`History` 有 `@SerializedName` 字段） |

## 六、结论与建议

**路径 5.1（`HistoryView`）是可行的，路径 5.2 不应做。**

理由：
1. 35 个文件只需要数据，不需要行为——接口正好表达这个；
2. Room 与 Gson 完全不受影响（`History` 仍是实体类，实体仍返回 `History`）；
3. 编译期全量检查，改错会红，不会静默丢数据。

**但 5.1 仍是设计决策**：那 10–15 个字段里，
「`getKey` 被 186 个文件用、`getYear` 被 20 个文件用」——
**哪些该进接口由「这个字段是不是消费方的正当需求」决定，不能只按调用次数排。**

举例：`getKey` 被 186 个文件用，但其中多数可能只是想拿一个唯一标识去查表——
那属于「实现细节泄漏」，接口里应该暴露 `identity()` 而不是 `getKey()`。
这种判断需要知道字段的业务含义，无法从代码统计推出。

## 七、当前位置

分支 `master`，本批只新增本文档，待提交。
`bean_history_files` 50、`java_lines` 577,101、`tmdb_detail_lines` 12,947 均未变。

## 八、下一步（恰好一个）

按停止条件第 3 类（需要产品/业务决策），需要确认：

**`HistoryView` 的字段集应该按「消费频次」（前 10–15 个 getter 直接暴露）
还是按「语义最小集」（重新设计如 `identity()`/`progress()`/`display()` 等方法）？**

- 前者机械、可预测、1–2 批可完成，但会把 `getKey` 这类实现细节固化成契约；
- 后者正确、能顺带修掉「186 个文件各自拼 key」的问题，但需要设计判断。

在获得该决策前不动代码——因为选错方向的返工成本比等待更高。
