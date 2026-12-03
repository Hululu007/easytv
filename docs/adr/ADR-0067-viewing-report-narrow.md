# ADR-0067：`ViewingReportGenerator` 收窄到 `HistoryView`（`bean_history 54 → 53`）

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T12 批次 9
- **前置**：ADR-0064 / ADR-0066

## Context

`bean_history_files` 卡在 54。ADR-0064 §9.4 把 `ViewingReportGenerator` 判为「不可迁」，
理由是它用到 `getActor` / `getArea` / `getDirector` / `getTypeName` 四个 TMDB 元数据方法，
都不在 `HistoryView`，补进去会让接口涨到 32 方法。

**这个判断只对了一半**：补这四个方法确实让接口变宽（25 → 29），
但它换来的是一个文件的退出——而且这四个都是**纯只读 getter**：

```java
public String getTypeName() { return typeName == null ? "" : typeName; }
public String getArea()     { return area == null ? "" : area; }
public String getActor()    { return actor == null ? "" : actor; }
public String getDirector() { return director == null ? "" : director; }
```

没有 setter、没有静态、不是 `getKey`——`HistoryViewContractTest` 的三条约束都不违反。

## Decision

两步：

### 1. `HistoryView` 补四个只读成员

```java
String getTypeName();
String getArea();
String getActor();
String getDirector();
```

接口从 25 涨到 29 方法。

### 2. `ViewingReportCache` 提供只读快照，`ViewingReportGenerator` 不碰实体

`ViewingReportGenerator` 唯一还需要 `History` 的地方是 `History.get()`（静态调用）。
但 `ViewingReportCache` **本来就在** `bean_history_files` 里（它已经用
`com.fongmi.android.tv.bean.History.get()` 算指纹）。在它里面加一个包装：

```java
/** 历史快照的只读视图（供 ViewingReportGenerator 使用，避免它 import 实体）。 */
public static List<HistoryView> historySnapshot() {
    List<History> rows = History.get();
    return rows == null ? Collections.emptyList() : new ArrayList<>(rows);
}
```

`ViewingReportGenerator` 改调 `ViewingReportCache.historySnapshot()`，
于是它不再需要 `import bean.History`。

### 3. 泛型调整

`filterByRange` 与四个 `computeXxx` 的参数从 `List<History>` 改为
`List<? extends HistoryView>`，`for (History h : ...)` 改 `for (HistoryView h : ...)`。

`filterByRange` 内部产出新列表，所以它的 `result` 必须是 `List<HistoryView>`
（不能是 `List<? extends HistoryView>`——通配符集合不能 `add`）。

## Consequences

| 指标 | 前 | 后 |
|---|---:|---:|
| `bean_history_files` | 54 | **53** |
| `ui_to_player_files` | 17 | 17 |
| `bidirectional_pairs` | 13 | 13 |
| `setting_static_callsites` | 801 | 801 |
| `source_text_locks` | 265 | 265 |
| `approved-drift` | 0 | **0** |

`HistoryViewContractTest` 仍通过（四个新成员都是只读 getter）。

## 为什么 `ViewingReportCache` 留在列表里

它必须保留 `History.get()` ——总得有个地方从 DAO 取实体列表。
它是这条链的**唯一实体入口**，也是为什么 `bean_history` 无法归零到更低：
只要「从数据库取历史」这件事存在，就必然有文件 import `bean.History`。

## Rollback

`git revert` 本提交：`HistoryView` 去掉四个成员，`ViewingReportCache` 去掉
`historySnapshot()`，`ViewingReportGenerator` 恢复 `import bean.History` 与
`List<History>` 参数。

## 验证

```
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac        # BUILD SUCCESSFUL
bash gradlew :app:testArm64_v8aDebugUnitTest \
  --tests 'com.fongmi.android.tv.viewing.*' \
  --tests 'com.fongmi.android.tv.bean.HistoryViewContractTest'  # BUILD SUCCESSFUL
bash scripts/arch/guard.sh   # GUARD OK
bash scripts/arch/metrics.sh # bean_history 54→53
```

---

## 后续尝试：再降 3 个（未达成，阻断逐条附证据）

`bean_history 53 → ≤50` 需要再减 3 个。按「缺口成员全是纯只读 getter」扫描 53 个文件，
命中 7 个候选：

```
playback/PlaybackApi.java                       missing=getKey
playback/PlaybackEventCollector.java            missing=getKey
ui/activity/CollectActivity.java                missing=getWallPic
ui/activity/HistoryResumeCoordinator.java       missing=getKey,isCurrentSourceAvailable
ui/adapter/HistoryAdapterPhone.java             missing=getPlaybackTimeText,getSiteName,getSiteVisible,hasPlaybackTime
ui/adapter/HistoryAdapterTv.java                missing=getPlaybackTimeText,getSiteName,getSiteVisible,hasPlaybackTime
ui/presenter/HistoryPresenter.java              missing=getPlaybackTimeText,getSiteName,getSiteVisible,hasPlaybackTime
```

### `getKey` 不可补

`HistoryViewContractTest` 有一条断言：**`HistoryView` 不得声明 `getKey`**（存储键是持久化细节，
消费方应依赖 `identity()`）。`PlaybackApi` / `PlaybackEventCollector` /
`HistoryResumeCoordinator` 因此全部排除。

### 三个 `getPlaybackTimeText` 候选的尝试

补了四个纯只读展示成员（`getSiteName` / `getSiteVisible` / `hasPlaybackTime` /
`getPlaybackTimeText`，接口 29 → 33），然后改 `HistoryPresenter`：

```
History item = (History) object;   →   HistoryView item = (HistoryView) object;
```

**编译失败：**

```
HomeActivityTv.java:109: 错误: HomeActivityTv不是抽象的, 并且未覆盖
    OnClickListener 中的抽象方法 onItemDelete(HistoryView)
HomeActivityTv.java:1316/1321: 错误: 方法不会覆盖或实现超类型的方法
```

根因在实现方：

```java
// HomeActivityTv.java:1320
@Override
public void onItemDelete(History item) {
    mHistoryAdapter.remove(item.deleteDisplayItem());   // ← 写操作，HistoryView 没有
    ...
}
```

`onItemDelete` 调 `item.deleteDisplayItem()`——**写操作**。收窄监听器接口的签名
必然沿调用链传染到这个写方法。**回退**（四个成员也一并回退，它们没带来文件退出，
只让接口从 29 涨到 33 方法）。

### 两个 Adapter 的阻断

```java
public class HistoryAdapterPhone extends BaseDiffAdapter<History, HistoryAdapterPhone.ViewHolder> {
```

`BaseDiffAdapter` 的泛型参数要求实体类型（`DiffUtil.ItemCallback<History>` 的
`areItemsTheSame(History, History)`）。另外它们都调 `History.deleteForDisplay()`（静态）。
**不可改。**

## `bean_history` 的最终形态：53

剩余 53 个的构成：

| 类别 | 为什么必须持有实体 |
|---|---|
| `db/AppDatabase` / `db/dao/HistoryDao` | Room 注解与 DAO 返回类型 |
| `bean/History` 自身 / `HistoryDisplayPolicy` | 实体定义与它的投影策略 |
| 两个 `HistoryAdapter` | `BaseDiffAdapter<History, ...>` 泛型 + 静态删除 |
| `event/CastEvent` | record 字段 + 消费方 `.save()` 写操作 |
| `HistoryPresenter` 链路 | `deleteDisplayItem()` 写操作 |
| `PlaybackApi` / `PlaybackEventCollector` / `PlaybackRuntime` 等 | `getKey()`（契约刻意排除） |
| `CollectActivity` | `HistoryResumePayload.encode(History)` |
| `ViewingReportCache` | **唯一的 DAO 读取入口** |
| 其余 | 各自持有 `List<History>` 字段或写回方法 |

**只要「从 DAO 取历史实体」与「写回历史」这两件事存在，就必然有一批文件 import `bean.History`。**
53 就是这两件事在当前代码结构下的实际投影面。
