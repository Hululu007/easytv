# ADR-0063：`PlaybackRecord` 收窄到 `HistoryView`（`bean_history 55 → 54`）

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T11-12（收尾）
- **前置**：ADR-0062

## Context

`PlaybackRecord` 有 7 个方法收 `History`：

```
canCreate(History) / from(History, ...) / applyTmdbIdentity(record, History)
position(History, PlayerManager) / duration(History, PlayerManager) / speed(History, PlayerManager)
```

它用到的成员里，只有两处不在 `HistoryView`：`getKey()`、`getSpeed()`/`hasUserSpeed()`。

## Decision

1. `HistoryView` 增加两个只读成员：
   - `float getSpeed();`（`History` 的落库倍速）
   - `boolean hasUserSpeed();`（含 `speedOverride` 标记的判断）
2. `PlaybackRecord` 的 7 处参数类型 `History` → `HistoryView`；
3. `history.getKey()` → `history.identity()`（`identity()` 与 `getKey()` 返回同一 `key` 字段，
   `HistoryViewContractTest` 已锁死二者相等）；
4. 删除不再使用的 `import bean.History`。

## Consequences

| 指标 | 前 | 后 |
|---|---:|---:|
| `bean_history_files` | 55 | **54** |
| `ui_to_player_files` | 17 | 17 |
| `bidirectional_pairs` | 13 | 13 |
| `setting_static_callsites` | 801 | 801 |
| `approved-drift` | 0 | **0** |

`HistoryViewContractTest` 仍通过（两个新成员都是只读，不违反「无 setter / 无 static / 无 getKey」）。

## Rollback

`git revert` 本提交：`HistoryView` 去掉 `getSpeed()` 与 `hasUserSpeed()`，
`PlaybackRecord` 参数类型改回 `History`、`identity()` 改回 `getKey()`。

## 验证

```
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac   # BUILD SUCCESSFUL
bash gradlew :app:testArm64_v8aDebugUnitTest \
  --tests 'com.fongmi.android.tv.playback.*' \
  --tests 'com.fongmi.android.tv.bean.HistoryViewContractTest'  # BUILD SUCCESSFUL
bash scripts/arch/guard.sh    # GUARD OK
bash scripts/arch/metrics.sh  # bean_history 55→54
```
