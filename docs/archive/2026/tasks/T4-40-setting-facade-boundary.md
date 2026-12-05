# T4-40：批次 2.1 的边界——复合谓词必须留在门面，`bean/History` 零可迁

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。
> 本批**纯测量，零代码改动**。

## 一、目标

上一批（`T4-39`）判定的下一步是「`bean/History.java` 的 14 处 `Setting.*`，
其中 `isGlobalHistoryEnabled` / `isHistoryAggregationEffective` 是纯 `Prefers` 直通」。
本批落实这一步之前先逐条核实这个判断。

**核实结果：判断错了。这 14 处一处都不能迁。** 本批记录原因，并把 2.1 的边界写清楚。

## 二、`History` 用到的四个成员，逐个核实

| 成员 | 出现次数 | 实现 | 能否内联到 `bean` |
|---|---:|---|---|
| `isHistoryAggregationEffective` | 6 | `isHistoryAggregationByTmdb()` | **不能** |
| `isGlobalHistoryEnabled` | 3 | `getGlobalHistoryMode() != OFF` | **不能** |
| `getLanguage` | 1 | 读 + `isLanguage()` 校验 + 回落 | **不能** |
| `getTmdbMatchCache` | 1 | `AppCache` 反序列化 | **不能** |
| `PlayerSetting.*` | 7 | 与本批无关（播放器内核名） | 不涉及 |

### 2.1 `isHistoryAggregationEffective` 不是纯直通

```java
public static boolean isHistoryAggregationEffective() {
    return isHistoryAggregationByTmdb();
}
public static boolean isHistoryAggregationByTmdb() {
    return isTmdbReady() && Prefers.getBoolean("history_aggregation_by_tmdb", true);
}
public static boolean isTmdbReady() {
    return TmdbConfig.objectFrom(getTmdbConfig()).isReady();
}
```

**三段链**：TMDB 配置的 JSON 解析 → `isReady()` 判定 → 与偏好做 `&&`。
把它内联进 `bean.History` 意味着把 `TmdbConfig` 的解析整条搬进 `bean`——
而 `bean → setting` 的这条边正是 2.1 要消掉的东西，内联只会把它换成 `bean → TmdbConfig 解析`。

### 2.2 `isGlobalHistoryEnabled` 带遗留数据迁移

```java
public static int getGlobalHistoryMode() {
    Object value = Prefers.getPrefers().getAll().get("global_history_mode");
    if (value instanceof Boolean legacy) return legacy ? GLOBAL_HISTORY_AUTO : GLOBAL_HISTORY_OFF;
    if (value instanceof Number number) return clampGlobalHistoryMode(number.intValue());
    return GLOBAL_HISTORY_OFF;
}
```

它要处理「老版本存的是 `Boolean`，新版本存的是 `Integer`」这个迁移。代码里有明确注释
说明为什么必须读原始值（`Integer 0` 与 `Boolean false` 在类型擦除后无法区分）。

**把迁移逻辑复制到每个调用方是明确错误的**——迁移只该有一份，且它属于设置层的历史包袱。

### 2.3 另外两个同理

`getLanguage` 读了还要 `isLanguage()` 校验再回落；`getTmdbMatchCache` 要走 `AppCache`
反序列化。

## 三、由此得到的 2.1 边界

**`Setting` 的公开方法分三类，只有第一类能迁：**

| 类别 | 特征 | 能否改走 `SettingSource` | 例子 |
|---|---|---|---|
| **1. 纯读写直通** | 方法体只有一次 `Prefers.getX/put` | **能** | `isWebHomeFullscreen`、`getSyncPaths` |
| **2. 复合谓词** | 组合多个读取、或与其它状态做逻辑运算 | **不能** | `isHistoryAggregationEffective` |
| **3. 带迁移/副作用/反序列化** | 读原始值做类型迁移、写后触发 `apply()`、JSON 反序列化 | **不能** | `isGlobalHistoryEnabled`、`putShellProxy`、`getTmdbMatchCache` |

第 2、3 类留在门面不是「没做完」，而是**正确的归属**：它们的语义超出「读一个键」，
而 `SettingSource` 的接口契约（`getString/getInt/getLong/getFloat/getBoolean/contains/put/remove`）
明确只覆盖「键值存取」。

`SettingKeys` 自己的类注释也是这么写的：

> `SettingSource` 只认"键名 + 默认值"这一对参数，它不知道也不应该知道某个键属于哪个功能。

## 四、这修正了 2.1 的工作量估计

`T4-38` 估算「下层真实调用 173 处」，`T4-39` 后修正为 149 处。本批再修正：

| 层 | 数量 | 说明 |
|---|---:|---|
| `Setting.*` 总引用 | 549 | 门禁口径 |
| 常量/Class 字面量 | ~109 | 与门面化无关 |
| `ui/` 内 | ~359 | 方案豁免 |
| 下层真实调用 | 149 | |
| **其中属于第 1 类（可迁）** | **约 60–80** | 本批只做了抽样核实，未全量分类 |
| 其中属于第 2/3 类（不可迁） | 约 70–90 | 复合谓词、迁移、副作用 |

**「`setting_static_callsites` 归零」在 2.1 的语义下不可能达成**，因为第 2/3 类
按定义就该留在 `Setting`。这个指标只能降到「第 2/3 类的数量」，而不是 0。

`T4-36` 对阶段 3 的结论在这里重演了一次：**计划里的具名目标假设了一个不存在的简单性。**

## 五、`bean_history_files = 56` 是另一回事

阶段 3 的收尾条件同时要求关闭 `bean_history_files`。核实其口径：

```python
HISTORY_RX = re.compile(r"\bHistory\b")
if L.HISTORY_RX.search(text): history_files.add(row["path"])
```

它数的是**「有多少文件出现 `History` 这个词」**（含注释），不是「`History` 依赖了谁」。
当前 56 个文件。

这个指标衡量的是**使用广度**，不是耦合。要让它下降必须改 56 个文件的调用面
（例如把 `History` 的队伍换成更窄的接口），这与 `Setting` 门面化是两条独立的路线。

## 六、当前位置

分支 `master`，本批只新增本文档，待提交。
`setting_static_callsites` 549、`bean_history_files` 56，均未变。

## 七、下一步（恰好一个）

2.1 还剩约 60–80 处第 1 类可迁调用（本批只抽样，未全量分类）。下一步先做**全量分类**
——把 149 处逐条标成第 1/2/3 类，得到准确的「还能迁多少」，
再按包批量执行第 1 类。

在此之前不再假设某个方法是「纯直通」——本批就是因为上一批的假设错了才没有动代码。
