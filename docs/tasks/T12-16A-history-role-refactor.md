# T12-16A：`History` 角色重构立项（目标 `bean_history_files 53 → ≤50`）

- **状态**：**立项，未实施**
- **日期**：2026-12-03
- **来源**：ADR-0067 的阻断取证；T12 最终汇总 §六 的下一条建议
- **前置**：ADR-0062 / ADR-0063 / ADR-0067

## 一、为什么需要立项而不是继续逐文件改写

T12 把 `bean_history_files` 从 57 压到 **53**（`ReceiveDialog` / `WebReaderActivity` /
`OriginSessionService` / `PlaybackRecord` / `ViewingReportGenerator` 五个文件）。
再往下的 3 个已被逐条证明**不是局部问题**：

| 阻断 | 文件 | 证据 |
|---|---|---|
| `getKey` 被契约排除 | `PlaybackApi` / `PlaybackEventCollector` / `HistoryResumeCoordinator` | `HistoryViewContractTest` 断言 `HistoryView` 不得声明 `getKey` |
| 写操作 | `ControlDialogPhone`/`Tv`、`HistoryPresenter` 链路、`CastEvent` 消费方、`CollectActivity` | `:395/:300 找不到符号 方法 setUserSpeed(float)`；`HomeActivityTv:109 未覆盖 onItemDelete(HistoryView)` |
| `BaseDiffAdapter` 泛型 | `HistoryAdapterPhone`/`Tv` | `BaseDiffAdapter<History, ...>` 的 `DiffUtil.ItemCallback<History>` 要求实体 |
| Room 注解 / DAO 返回 | `db/AppDatabase` / `db/dao/HistoryDao` | `@Database(entities={...,History.class})`；9 个方法返回 `List<History>` |
| 反射写死类型 | `SearchActivity` | `ActivityLauncher:49 getMethod("startFromHistory", Activity.class, History.class, ...)` |
| 唯一 DAO 入口 | `ViewingReportCache` | 必须调 `History.get()` |

两次注册式反转（`bean/HistoryStore` 门面、`:core/SyncHooks`）都是**零和**
（依赖从 A 挪到 B，文件总数不变）。

**结论：要再降，必须改变 `History` 本身的角色——从「跨层传输对象」退化为
「只在持久化边界内出现的实体」。**

## 二、目标状态

```java
// 现在（History 既是实体又是传输对象）
HistoryDao.find(cid) → List<History> → 传到 ui / event / adapter / presenter

// 目标（History 只在 db 内出现）
HistoryDao.find(cid) → List<HistoryView>     ← 对消费方只暴露契约
CastEvent(config, device, HistoryView history)  ← 事件载荷也不带实体
```

## 三、四步方案（按依赖顺序）

### 步骤 1：`HistoryDao` 返回类型收窄

**文件**：`app/src/main/java/com/fongmi/android/tv/db/dao/HistoryDao.java`（9 个 `List<History>` 方法）

**做法**：Room 要求 DAO 方法返回**具体实体类型**，所以不能直接把返回类型改成
`List<HistoryView>`。可行路径是**在 DAO 之上加一层转换**：

```java
// 保持 DAO 返回 List<History>（Room 约束）
// 新增 bean/HistoryRepository（或复用 History.get()）：
public static List<HistoryView> historyView(int cid) {
    List<History> rows = AppDatabase.get().getHistoryDao().find(cid);
    return rows == null ? Collections.emptyList() : new ArrayList<>(rows);
}
```

**收益**：`ViewingReportCache` 之外的所有「只要读」的调用方改调 `HistoryRepository`，
不再 import `History`。

**风险**：`HistoryRepository` 本身含 `History` → 新增 1 个文件。
**必须同时把 `ViewingReportCache` 里的 `History.get()` 迁进 `HistoryRepository`**，
净收益才不为零。

**验收**：`bean_history_files` 至少 −1（`ViewingReportCache` 退出，`HistoryRepository` 进入，
净 0；只有再迁走别处才有净降）。

> ⚠️ 这一步单独做是**零和**。必须与步骤 3 或 4 同批做才有净收益。

### 步骤 2：`CastEvent` 载荷字段改 `HistoryView`

**文件**：`event/CastEvent.java`（record 字段 + `post` 参数）

**做法**：

```java
public record CastEvent(Config config, Device device, HistoryView history) { ... }
```

**阻断**：唯一消费方 `HomeActivityTv:1171` 调 `event.history().save(VodConfig.getCid())`
（写操作）。必须先给它一条不需要实体的路径：

```java
// 方案 2a：投屏事件改为携带「已保存的历史 id / key」
public record CastEvent(Config config, Device device, String historyKey) { ... }

// 方案 2b：EventBus 回调里通过 :core 的注册式钩子完成保存
//   CastHooks.saveHistory(String key, int cid)
```

`HomeActivityTv` 的 `VideoActivity.cast(activity, History)` 也需要相应改成
`VideoActivity.cast(activity, String historyKey)`——它内部大概率也只是转手。

**验收**：`event/CastEvent` + `HomeActivityTv`（若它因此不再需要 `History`）
至少 −1；若 `VideoActivity.cast` 能一并收窄则更多。

### 步骤 3：去掉 `ActivityLauncher` 的反射

**文件**：`ui/helper/ActivityLauncher.java:49`

```java
// 现在
Class<?> type = Class.forName("com.fongmi.android.tv.ui.activity.CollectActivity");
type.getMethod("startFromHistory", Activity.class, History.class, String.class, int.class)
        .invoke(null, activity, history, keyword, targetCid);
```

**做法**：`ActivityLauncher` 用反射是为了**避免 `ui.helper → ui.activity` 的静态依赖**
（`CollectActivity` 会反向依赖 helper 吗？需先核实）。

- 若不存在循环 → 改成直接静态调用，签名收窄为 `HistoryView`：
  ```java
  CollectActivity.startFromHistory(activity, historyView, keyword, targetCid);
  ```
- 若存在循环 → 用 `:core` 的注册式钩子：`ActivityLaunchHooks.startCollectFromHistory(...)`。

`CollectActivity.startFromHistory` 内部的 `HistoryResumePayload.encode(history)` 需要一并
改成接受 `HistoryView`（该 payload 只是把若干字段拼成字符串，应该能收窄）。

**验收**：`SearchActivity` + `CollectActivity` 各 −1。

### 步骤 4：用命令对象替代 setter

**文件**：`ControlDialogPhone`/`Tv`（`setUserSpeed`）、`HistoryPresenter` 链路（`deleteDisplayItem`）

**问题**：`HistoryView` 刻意无 setter。消费方要写回，只能拿实体。

**做法**：把「写」表达成**命令对象**而不是 setter 调用：

```java
// 现在
history.setUserSpeed(speed);
mHistoryAdapter.remove(item.deleteDisplayItem());

// 目标
HistoryCommands.setUserSpeed(historyKey, speed);      // :core 或 bean 门面
HistoryCommands.deleteDisplayItem(historyKey);
```

`HistoryCommands` 的实现持有实体（它自己会被计入 `bean_history_files`），
但**所有调用方**都摆脱了 `History`——N 个调用方 vs 1 个实现文件，净收益 N−1。

**风险**：`HistoryCommands` 必须在 `bean` 包内（否则要 import `History`），
所以它自己占 1 个名额。只有当调用方 ≥2 时才有净收益。

**验收**：`ControlDialogPhone` + `ControlDialogTv` 各 −1（净 −1，因为 `HistoryCommands` +1）。

## 四、合并收益估算

| 步骤 | 退出文件 | 新增文件 | 净收益 |
|---|---|---:|---:|
| 1（DAO 之上加 Repository） | 0 | +1 | −1（若不同时做别的） |
| 2（`CastEvent` 载荷） | 1–2 | 0 | +1~+2 |
| 3（去反射） | 2 | 0 | +2 |
| 4（命令对象） | 2 | +1 | +1 |
| **合计** | **5–6** | **+2** | **+3~+4** |

`53 − 3 = 50`，**刚好达标**。但四步里任何一步单独做都可能是零和或负收益，
必须按 2 → 3 → 4 的顺序做，且每步都要跑全量门禁。

## 五、风险与红线

| 风险 | 说明 |
|---|---|
| **备份 JSON 格式** | `bean/Backup` 的 `following`/`followingSource` 字段是 Gson 序列化载体，**不得改**（改了就丢存量用户数据） |
| **Room schema** | 不能改 `History` 的表结构或 `@PrimaryKey`；`exportSchema = true` 且已有 migration |
| **EventBus 契约** | `CastEvent` 改字段会破坏所有 `@Subscribe` 方法——需全量搜 `onCastEvent` |
| **反射改直调** | 先核实 `ui.helper` 与 `ui.activity` 之间是否已有循环 |

## 六、验证计划

每步都要：

```
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac
bash gradlew :app:testArm64_v8aDebugUnitTest --tests '<受影响包>.*'
bash scripts/arch/metrics.sh | grep bean_history
bash scripts/arch/guard.sh
bash scripts/arch/test-gate.sh --rerun-tasks   # 动过 bean / event / ui 必须跑
```

四步全部完成后，另需双 ABI `assemble*Debug`（步骤 2 改了 record，影响面大）。

## 七、为什么不现在做

本轮预算（8 批 / 3 小时）已用完。四步方案涉及：

- `db` / `event` / `ui` / `bean` 四个包
- `CastEvent` 的 EventBus 契约变更
- `Backup` 的 JSON 格式红线相邻

**这是一次独立重构，不是「再改几个文件」。** 本文件作为交接立项书。
