# ADR-0062：`resumeVersion` 与 `OriginSessionService.history` 收窄（`bean_history 55 → 54`）

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T11-11
- **前置**：ADR-0061

## Context

ADR-0061 的结论是：`bean_history` 到 ≤45 需要改的是「`History` 作为**返回类型/字段类型**」
那 18 个文件，而不是继续换局部变量。本批按这个方向做了第一处。

### 选这一处的理由

`OriginSessionSnapshot.resumeVersion(History)` 是**参数类型**收窄，且它内部只读：

```java
history.getCid() + history.getKey() + history.getCreateTime() + history.getPosition()
+ history.getDuration() + history.getEpisodeUrl() + history.getSourceBindingKey()
+ history.getTmdbId() + history.getTmdbSeasonNumber() + history.getTmdbEpisodeNumber()
```

其中只有两处不在 `HistoryView` 里：

| 成员 | 处理 |
|---|---|
| `getKey()` | 换成 `identity()`。文档明确声明二者**逐字相等**（`identity()` 返回 `key`，`getKey()` 也返回 `key`，同一字段），且 `HistoryView` **刻意不暴露 `getKey`**——用 `identity()` 正是它存在的目的 |
| `getCreateTime()` | 加进 `HistoryView`。它是只读 getter（`return createTime`），不违反「无 setter、无 static」的契约 |

## Decision

三步，一次提交：

1. `HistoryView` 增加 `long getCreateTime();`
2. `OriginSessionSnapshot.resumeVersion(History)` → `resumeVersion(HistoryView)`，
   内部 `history.getKey()` → `history.identity()`
3. `OriginSessionService.history` 字段：`History` → `HistoryView`

第 3 步之所以成立：`history = snapshot.history`（`History` 赋给 `HistoryView` 是向上转型），
其余用法（`getPlayer` / `getSiteKey` / `getVodId` / `getPosition` / `getDuration` /
`OriginHistoryResolver.resolve(history, ...)`）全部已在 `HistoryView` 面上——
`OriginHistoryResolver.resolve` 的参数类型**本来就是 `HistoryView`**。

## Consequences

| 指标 | 前 | 后 |
|---|---:|---:|
| `bean_history_files` | 55 | **54** |
| `ui_to_player_files` | 17 | 17 |
| `bidirectional_pairs` | 13 | 13 |
| `setting_static_callsites` | 801 | 801 |
| `approved-drift` | 0 | **0** |

### 契约测试不受影响

`HistoryViewContractTest` 检查三件事：无 setter、无 static 方法、无 `getKey`。
`getCreateTime()` 是只读 getter，三项都不违反——实测该测试通过。

## 为什么 `OriginSessionSnapshot` 自己仍保留 `History`

它有三处必须用实体：

```java
public final History history;                                              // 字段
history = json.has("history") ? App.gson().fromJson(..., History.class) : null;  // Gson 反序列化
json.add("history", App.gson().toJsonTree(history.copy()));                // copy() 不在 HistoryView
```

`History.class` 与 `copy()` 都是实体专属。要改它，得先给 `HistoryView` 加 `copy()`
（返回实体）——那会让接口暴露「怎么造一个实体」，与「只描述能读到什么」的设计相悖。
**本批不动它。**

## Rollback

`git revert` 本提交：`HistoryView` 去掉 `getCreateTime()`，`resumeVersion` 参数改回
`History` 且 `identity()` 改回 `getKey()`，`OriginSessionService.history` 字段改回 `History`。

## 验证

```
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac        # BUILD SUCCESSFUL
bash gradlew :app:testArm64_v8aDebugUnitTest \
  --tests 'com.fongmi.android.tv.bean.HistoryViewContractTest' \
  --tests 'com.fongmi.android.tv.playback.origin.*'          # BUILD SUCCESSFUL
bash scripts/arch/guard.sh                                   # GUARD OK
bash scripts/arch/metrics.sh                                 # bean_history 55→54
```
