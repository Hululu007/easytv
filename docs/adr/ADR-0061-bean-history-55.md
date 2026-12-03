# ADR-0061：`bean_history` 收窄第二轮 —— 两个真实下降与 `HistoryStore` 的零和陷阱

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T11-9 / T11-10
- **前置**：ADR-0060

## Context

`bean_history_files` 从 57 起步，本轮目标 ≤45。前几轮已确认根因在三处跨包结构
（DAO 返回 `List<History>`、`CastEvent` 载荷字段、`ActivityLauncher` 反射）。

本轮按指令**逐文件实际迁移**，并把「`HistoryDao` 返回类型」这条根因也试了。

## Decision / 实测结果

### 成功的两个（57 → 55）

| 文件 | 改动 | 结果 |
|---|---|---|
| `ReceiveDialog` | `History item = event.history()` → `HistoryView item`；`import bean.History` 换成 `HistoryView` | 编译通过，退出 |
| `WebReaderActivity` | `History h = ReaderHistory.find(...)` → `HistoryView h`；import 同换 | 编译通过，退出 |

两处都是「向上转型 + 只调 `HistoryView` 已有成员」：
`ReceiveDialog` 只用 `getVodName`/`getVodPic`，
`WebReaderActivity` 只用 `getEpisodeUrl`/`getDuration`/`getPosition`/`getVodRemarks`。

### 失败并取证的七个（javac 首行逐字）

| 文件 | javac 首行 |
|---|---|
| `PlaybackActivity` | `:341 错误: 找不到符号 方法 canSave()` |
| `SearchActivity` | `:114 错误: 不兼容的类型: HistoryView无法转换为History` |
| `PlaybackApi` | `:36 错误: 找不到符号 方法 getKey()` |
| `ControlDialogTv` | `:300 错误: 找不到符号 方法 setUserSpeed(float)` |
| `ControlDialogPhone` | `:395 错误: 找不到符号 方法 setUserSpeed(float)` |
| `CollectActivity` | `:136 错误: 不兼容的类型: HistoryView无法转换为History` |
| `db/AppDatabase` | `@Database(entities = {..., History.class, ...})` —— Room 注解要求具体实体类型，**不可改** |

`PlaybackActivity` 把 `canSave()` 加进 `HistoryView`（纯只读 `getPosition() > 0`）后
**编译通过**，签名真的收窄了；但 `metrics.sh` 的 `HISTORY_RX = \bHistory\b`
扫整个文件文本、连注释里的「History 行」都算，指标不计它。

### 试过但零和的：`HistoryStore` 门面

`SyncDialog` 只用两个静态方法（`History.get()` / `History.delete(int)`），
看起来「搬走静态方法就能让它退出」。实际做了：

```java
// bean/HistoryStore.java
public static List<History> all() { return History.get(); }
public static void deleteByCid(int cid) { History.delete(cid); }
```

`SyncDialog` 改调 `HistoryStore` 后**确实不再出现 `History`**（`\bHistory\b`
不会匹配 `HistoryStore`）。但 `HistoryStore.java` 自己含 `List<History>` 与
`History.get()`——**它自己被算进 55 了**。

净效果：`SyncDialog` 退出 + `HistoryStore` 进入 = **持平**。
**已完整回退**（`git checkout` + `rm`）。

### 试过但不可行的两条

| 路径 | 阻断 |
|---|---|
| `OriginSessionService.history` → `HistoryView` | `OriginSessionSnapshot.resumeVersion(History)` 内部用 `getKey()` 与 `getCreateTime()`，都不在 `HistoryView` |
| `FollowingActivity.history` → `HistoryView` | 传给 `VideoActivity.startFromFollowingHistory(..., History)` → `startFromHistory(activity, item)`，链路末端要求实体 |

### `ViewingReportGenerator` 不可改

它用 `getActor` / `getArea` / `getDirector` / `getTypeName` / `getCreateTime`——
五个都不在 `HistoryView`（`HistoryView` 只有 `getUpdateTime`）。

## Consequences

| 指标 | 前 | 后 |
|---|---:|---:|
| `bean_history_files` | 57 | **55** |
| `ui_to_player_files` | 17 | 17 |
| `bidirectional_pairs` | 13 | 13 |
| `setting_static_callsites` | 801 | 801 |
| `approved-drift` | 0 | **0** |

## 为什么仍不到 ≤45

`bean_history_files` 计的是**提及 `History` 这个词的文件数**，而 55 个文件里
能靠「换局部变量类型」退出的只有 2 个。剩下 53 个的构成：

| 类别 | 数量 | 为什么退出不了 |
|---|---:|---|
| `History` 作为**方法参数**且向下传 | ~20 | 收窄会沿调用链传染（ADR-0060 已证） |
| `History` 作为**返回类型** | ~8 | `HistoryDao` 各方法、`History.find*`、`ReaderHistory.find` |
| `History` 作为**字段类型** | ~10 | `CastEvent.history`、`OriginSessionSnapshot.history`、各 Adapter 的 `List<History>` |
| `History` 只出现在**注释/字符串** | ~6 | 指标口径问题，非真实依赖 |
| `History` 在 **Room 注解** | 1 | `@Database(entities = {..., History.class})` 不可改 |

**要真正到 ≤45，需要改的是「`History` 作为返回类型/字段类型」那 18 个**——
即把 DAO 返回类型、事件载荷、快照字段一起换成 `HistoryView`。那是一次
跨 `db`/`event`/`playback` 的重构，且 `HistoryView` 还缺 5–6 个成员
（`getKey`/`getCreateTime`/`getScale`/`getWallPic`/`getActor` 等），
补齐这些成员又会削弱「窄接口」的语义（`HistoryView` 已从 10 个方法长到 21 个）。

## Rollback

`git revert` 本提交：`ReceiveDialog` 与 `WebReaderActivity` 的局部变量类型改回
`History`，`import` 改回 `bean.History`。

## 验证

```
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac       # BUILD SUCCESSFUL
bash gradlew :app:compileArm64_v8aDebugUnitTestJavaWithJavac # BUILD SUCCESSFUL
bash scripts/arch/guard.sh                                  # GUARD OK
bash scripts/arch/metrics.sh                                # bean_history 57→55
bash scripts/arch/test-gate.sh                              # 全量
```
