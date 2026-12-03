# T11-6：`bean_history` 第四次取证 —— 阻断在 DAO 返回值，不在调用方

> 本轮目标 `57 → ≤45`，实测仍为 57。这是第三次尝试，结论与前两轮不同：
> 前两轮认为「缺 `HistoryView` 成员」，本轮定位到**更根本的位置**。

## 一、`source_text_locks` 口径下的 `bean_history` 是什么

`metrics.sh` 的 `bean_history_files` 计的是**引用 `bean.History` 的文件数**，
当前 57（47 个 main + 10 个 test 侧统计口径）。

## 二、按「访问了多少个 `History` 成员」重排 47 个 importer

```
 0  db/AppDatabase.java
 0  db/dao/HistoryDao.java
 0  event/CastEvent.java
 0  server/process/Action.java            STATIC: arrayFrom,delete,get,objectFrom,sync,syncTo
 0  ui/activity/FollowingActivity.java
 0  ui/activity/VideoActivity.java
 0  ui/dialog/SyncDialog.java             STATIC: delete,get
 0  viewing/ViewingReportGenerator.java   STATIC: get
 0  web/HomeWebBridge.java                STATIC: find,get
 1  ui/activity/PlaybackActivity.java     canSave
 1  ui/activity/SearchActivity.java       getVodName
 2  playback/PlaybackApi.java             getKey,getSiteKey
 2  ui/activity/HistoryActivity.java      deleteDisplayItem,getItemId  STATIC: getForDisplay
 2  ui/dialog/ReceiveDialog.java          getVodName,getVodPic
 2  ui/dialog/phone/ControlDialogPhone.java  getScale,setUserSpeed
 2  ControlDialogTv.java                  getScale,setUserSpeed
 3  playback/PlaybackEventCollector.java  getKey,getVodFlag,getVodRemarks
 4  ui/activity/CollectActivity.java      getCid,getVodName,getVodPic,getWallPic
 5  playback/SubtitleRestoreCoordinator.java  getEpisodeUrl,getSubtitleSourceObject,isCrossSourcePlayback,...
 5  ui/web/WebReaderActivity.java         getDuration,getEpisodeUrl,getPosition,getVodRemarks,...
 5  web/WebHomeThemeBridge.java           getDuration,getPosition,getUpdateTime,item,read  STATIC: findPlayback
 6  playback/HistoryResumePayload.java    copy,getCid,getKey,getMediaType,getTmdbId,getTmdbSeasonNumber  STATIC: find
 6  playback/PlaybackRuntime.java         copy,getKey,getSiteKey,getVodFlag,getVodName,getVodRemarks
 ...
```

**9 个文件对 `History` 的成员访问数是 0。** 这批看起来是最容易收窄的。

## 三、为什么这 9 个也收不了

它们不访问成员，但**通过 `History` 的静态方法拿返回值**：

```java
// History.java
public static List<History> get() { ... }            // 212
public static List<History> getForDisplay() { ... }  // 216
public static List<History> getAll() { ... }         // 223
public static List<History> get(int cid) { ... }     // 229
public static void delete(int cid) { ... }           // 421
```

调用方：

| 文件 | 用法 | 为什么仍需 `History` 类型 |
|---|---|---|
| `SyncDialog` | `App.gson().toJson(History.get())` | 返回值是 `List<History>`，泛型擦除后仍要写类型 |
| `ViewingReportGenerator` | `History.get()` | 遍历时需要元素类型 |
| `HomeWebBridge` | `History.find(...)` / `History.get(...)` | 同上 |
| `server/process/Action` | 6 个静态方法 | 同上 |
| `db/AppDatabase` / `db/dao/HistoryDao` | DAO 定义本身 | `History` 是被持久化的实体 |
| `event/CastEvent` | 事件载荷字段 | `CastEvent` 的构造参数是 `History` |
| `FollowingActivity` / `VideoActivity` | 转手传给 `VideoActivity.startFromFollowingHistory(this, history)` | 下游签名要求 `History` |

**根因：`History` 同时是「持久化实体」与「跨层传输对象」。**
只要 DAO 的返回类型、事件载荷、`VideoActivity` 的入口签名仍是 `History`，
调用方就必须写 `import bean.History`——哪怕它一个成员都不访问。

## 四、三条路径的最终判定

| 路径 | 结果 | 本轮新增证据 |
|---|---|---|
| **搬类** | ❌ | `History` 是 `AppDatabase` 的表实体，`HistoryDao` 的返回类型。搬出 `bean` 会连带搬 DAO 层与 9 个包的引用 |
| **拆类** | ❌ | 严格判定（成员访问 ⊆ `HistoryView` 的 21 方法 **且** 不向下传参）下 **0 个叶子文件**。本轮补充：即使成员访问为 0 的 9 个文件，也因静态方法返回值而必须保留类型引用 |
| **窄接口** | ❌ | `HistoryView` 已存在且 `History implements HistoryView`，但 47 个文件的调用链末端（DAO 返回、事件载荷、`VideoActivity` 入口、`ActivityLauncher` 的**反射签名**）都要求 `History` |

### 反射签名这条最硬的阻断（上一轮已取证，本轮复核仍成立）

```java
// ActivityLauncher.java:97
type.getMethod("startFromHistory", Activity.class, com.fongmi.android.tv.bean.History.class,
                String.class, int.class)
```

`getMethod(...)` 把 `History.class` 写死。把上游参数收窄成 `HistoryView` 会在这里抛
`NoSuchMethodException`——**运行时才炸，编译期发现不了**。

### 上一轮的 javac 取证（仍有效）

```
HistoryResumeCoordinator.java:52: 错误: 不兼容的类型: HistoryView无法转换为History
    TmdbDetailActivity.startFromOriginHistory(activity, history);
```

## 五、结论

`bean_history 57 → ≤45` 需要的不是「找更多叶子文件」，而是**改 `History` 的角色**：
把 DAO 返回类型、事件载荷、`VideoActivity` 入口签名三处一起换成 `HistoryView`。
这三处横跨 `db` / `event` / `ui` / `playback` 四个包，是一次独立的重构，
不是本轮剩余预算能覆盖的。

**建议**：下一轮单独立项，先改 `HistoryDao` 的返回类型为 `List<HistoryView>`，
再逐层向上推；不要按文件收窄（已证明 0 可行解）。

---

## 六、按 §7 指令逐文件实测（第六次尝试）

按指令要求，把成员访问最少的 7 个文件的 `History` 参数/局部变量类型改为 `HistoryView`，
**逐个编译并抓 javac 首行**。结果：**1 个成功，6 个失败**。

### 6.1 成功的：`ReceiveDialog`（57 → 56）

```java
// 改前
History item = event.history();
// 改后
HistoryView item = event.history();
```

`CastEvent.history()` 返回 `History`，赋给 `HistoryView` 是向上转型，**编译通过**。
随后 `import bean.History` 不再被任何符号引用，换成 `HistoryView` 后
`bean_history_files` 从 57 降到 **56**——这是本轮该指标唯一的真实下降。

### 6.2 失败的六个（javac 首行逐字）

**① `PlaybackActivity`**

```
PlaybackActivity.java:341: 错误: 找不到符号
        return MpvDiscMenuPolicy.canSaveHistory(history.canSave(), navigationStarted);
                                                       ^
  符号:   方法 canSave()
```

处置：把 `canSave()` 加进 `HistoryView`（它是纯只读，`getPosition() > 0`），
签名收窄**编译通过**。但 `metrics.sh` 的 `HISTORY_RX = \bHistory\b` 会匹配
**整个文件文本**（含注释），该文件第 235 行注释里有「History 行」，
所以指标仍计它。**不为迎合口径改注释**，接受它不计入下降。

**② `SearchActivity`**

```
SearchActivity.java:114: 错误: 不兼容的类型: HistoryView无法转换为History
        ActivityLauncher.startCollectFromHistory(activity, history, keyword, targetCid);
```

`ActivityLauncher.java:97` 用 `getMethod("startFromHistory", Activity.class,
History.class, String.class, int.class)` **反射写死**类型。

**③ `PlaybackApi`**

```
PlaybackApi.java:34: 错误: 不兼容的类型: HistoryView无法转换为History
        if (!PlaybackRecord.canCreate(history)) return null;
PlaybackApi.java:36: 错误: 找不到符号
        PlayerManager player = PlaybackRuntime.playerFor(history.getKey());
                                                                ^
  符号:   方法 getKey()
PlaybackApi.java:37/38: 错误: 不兼容的类型: HistoryView无法转换为History
```

`getKey()` 是 `HistoryView` **刻意不暴露**的（存储键是持久化细节）。

**④ `ControlDialogTv`**

```
ControlDialogTv.java:300: 错误: 找不到符号
        if (history != null) history.setUserSpeed(player.getSpeed());
                                    ^
  符号:   方法 setUserSpeed(float)
ControlDialogTv.java:321: 错误: 找不到符号
        return history != null && history.getScale() != -1 ? ...
                                         ^
  符号:   方法 getScale()
```

`setUserSpeed` 是**写操作**，`HistoryView` 无 setter。

**⑤ `ControlDialogPhone`**

```
ControlDialogPhone.java:395: 错误: 找不到符号 方法 setUserSpeed(float)
ControlDialogPhone.java:416: 错误: 找不到符号 方法 getScale()
```

同 ④。

**⑥ `CollectActivity`**

```
CollectActivity.java:134: 错误: 找不到符号
        intent.putExtra("wallPic", history.getWallPic());
                                          ^
  符号:   方法 getWallPic()
CollectActivity.java:136: 错误: 不兼容的类型: HistoryView无法转换为History
        intent.putExtra("historyResumeKey", HistoryResumePayload.encode(history));
```

`getWallPic()` 可加进 `HistoryView`；`HistoryResumePayload.encode(History)` 是
**编码器要求实体**，需连整条 payload 链一起改。

### 6.3 一个度量口径缺陷（本轮发现）

```python
# scripts/arch/_archlib.py:81
HISTORY_RX = re.compile(r"\bHistory\b")
```

`metrics.sh` 用它扫**整个文件文本**，注释里的 "History" 也算。
因此「真的不再依赖 `History` 类型、但注释里提到这个词」的文件无法从指标上体现。

本轮不改这个口径（改它会重冻基线、影响历史可比性），但记录在此：
**`bean_history_files` 是「提及数」而非「类型依赖数」的上界**。

### 6.4 结论

`bean_history 57 → ≤45` 需要改的是**三处根因**，不是逐个文件收窄：

| 根因 | 位置 | 影响 |
|---|---|---|
| DAO 返回 `List<History>` | `HistoryDao` / `AppDatabase` | 9 个成员访问为 0 的文件被锁死 |
| 事件载荷字段是 `History` | `CastEvent.history()` | `ReceiveDialog` 之外还有 3 个消费者 |
| 反射签名写死 `History.class` | `ActivityLauncher.java:97` | 收窄会抛 `NoSuchMethodException` |

这三处横跨 `db` / `event` / `ui` / `playback`，是一次独立重构。
