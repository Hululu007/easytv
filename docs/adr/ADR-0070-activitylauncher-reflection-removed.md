# ADR-0070：去掉 `ActivityLauncher` 的反射 + `CollectActivity` 链收窄（`bean_history 53 → 51`）

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T12-16A 步骤 3
- **前置**：`T12-16A-history-role-refactor.md` / ADR-0067

## Context

`T12-16A` 立项书的步骤 3：

> 去掉 `ActivityLauncher` 的反射（`ui/helper/ActivityLauncher.java:49`），
> `CollectActivity` 签名收窄为 `HistoryView`。

原实现：

```java
public static boolean startCollectFromHistory(Activity activity,
                                              com.fongmi.android.tv.bean.History history,
                                              String keyword, int targetCid) {
    try {
        Class<?> type = Class.forName("com.fongmi.android.tv.ui.activity.CollectActivity");
        type.getMethod("startFromHistory", Activity.class,
                        com.fongmi.android.tv.bean.History.class, String.class, int.class)
                .invoke(null, activity, history, keyword, targetCid);
        return true;
    } catch (Throwable ignored) {
        return false;
    }
}
```

### 先核实「为什么原本要反射」

立项书标注：需要确认 `ui.helper` 与 `ui.activity` 之间是否存在**包级**循环。

实测：

```
ui.helper -> ui.activity:  FileChooser, TmdbNavigation（2 个文件）
ui.activity -> ui.helper:  CollectActivity, LiveActivityPhone, HomeActivityPhone,
                           KeepActivity, HomeActivityTv（5+ 个文件）
```

**包级确实是双向的。** 但 Java 的循环约束在**类**的粒度上，不在包的粒度：

```
CollectActivity 不 import ActivityLauncher（grep 为空）
startCollectFromHistory 的唯一调用方是 SearchActivity
```

**没有类级循环**——反射是多余的。

## Decision

### 1. `ActivityLauncher.startCollectFromHistory` 改直调 + 参数收窄

```java
public static boolean startCollectFromHistory(Activity activity,
                                              com.fongmi.android.tv.bean.HistoryView history,
                                              String keyword, int targetCid) {
    com.fongmi.android.tv.ui.activity.CollectActivity.startFromHistory(activity, history, keyword, targetCid);
    return true;
}
```

**返回值的语义变化**：反射版在 `CollectActivity` 不存在时返回 `false`；直调版恒返回 `true`。
这个 `false` 分支在原实现里**不可达**——如果 `CollectActivity` 被移除，本方法也编译不过。
唯一调用方 `SearchActivity:114` 也没检查返回值。

### 2. `CollectActivity.startFromHistory` 三个重载收窄

```java
public static void startFromHistory(Activity activity, HistoryView history) { ... }
public static void startFromHistory(Activity activity, HistoryView history, String keyword) { ... }
public static void startFromHistory(Activity activity, HistoryView history, String keyword, int targetCid) { ... }
```

它用到的成员（`getVodName` / `getVodPic` / `getWallPic` / `getCid`）中只有
**`getWallPic`** 不在 `HistoryView`——补成只读 getter：

```java
/** 横版封面 URL（列表/详情用）。 */
String getWallPic();
```

### 3. `HistoryResumePayload.encode` 收窄

```java
// 改前
public static String encode(History history) {
    if (!TmdbSeasonProgressStore.isEligible(history)) return history == null ? "" : history.getKey();
    ...
    reference.key = history.getKey();
    ...
}

// 改后
public static String encode(HistoryView history) {
    if (!TmdbSeasonProgressStore.isEligible(history)) return history == null ? "" : history.identity();
    ...
    reference.key = history.identity();
    ...
}
```

`getKey()` → `identity()`（同一 `key` 字段，`HistoryViewContractTest` 已锁死二者相等）。

### 4. `TmdbSeasonProgressStore.isEligible` 收窄

```java
public static boolean isEligible(HistoryView history) { ... }
```

它只用 `getTmdbId` / `getMediaType` / `getTmdbSeasonNumber` / `getTmdbEpisodeNumber`——全在 `HistoryView`。

### 5. `SearchActivity.directFromHistory` 三个重载收窄

同 `CollectActivity`。

## Consequences

| 指标 | 前 | 后 |
|---|---:|---:|
| `bean_history_files` | 53 | **51** |
| `ui_to_player_files` | 17 | 17 |
| `bidirectional_pairs` | 13 | 13 |
| `setting_static_callsites` | 801 | 801 |
| `source_text_locks` | 262 | 262 |
| `approved-drift` | 0 | **0** |

**三个文件退出** `bean_history_files`：

| 文件 | 为什么退出 |
|---|---|
| `ui/helper/ActivityLauncher` | 不再写 `bean.History`（改为 `HistoryView`） |
| `ui/activity/CollectActivity` | 三个重载参数都是 `HistoryView` |
| `ui/activity/SearchActivity` | 同上 |

`HistoryResumePayload` 与 `TmdbSeasonProgressStore` **仍留在列表里**——
前者的 `restore` 方法返回 `History`（`History.find` + `current.copy()`），
后者有 `fromHistory(History)`。这两个必须持有实体。

`HistoryView` 从 25 涨到 26 个方法（`getWallPic`）。

## 与立项书的差异

立项书估计步骤 3 的收益是 **+2**（`SearchActivity` + `CollectActivity`），
实际是 **+3**——因为 `ActivityLauncher` 自己也退出了（立项书没料到
`ActivityLauncher` 的 `History` 引用只在这一处）。

## Rollback

`git revert` 本提交：`ActivityLauncher` 恢复反射版，`CollectActivity` /
`SearchActivity` / `HistoryResumePayload` / `TmdbSeasonProgressStore` 参数改回 `History`，
`HistoryView` 去掉 `getWallPic`。

## 验证

```
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac       # BUILD SUCCESSFUL
bash gradlew :app:compileArm64_v8aDebugUnitTestJavaWithJavac # BUILD SUCCESSFUL
bash scripts/arch/metrics.sh                               # bean_history 53→51
bash scripts/arch/guard.sh                                 # GUARD OK
bash scripts/arch/test-gate.sh --rerun-tasks               # 全量
```
