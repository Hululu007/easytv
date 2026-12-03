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
