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
