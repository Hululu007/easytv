# T4-35：`app_get_files` 真正归零 + `approved-drift` 回到 0 条

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

`T4-31` 把 `app_get_files` 从 4 降到 1，并给最后那个文件登记了 `new_item` 豁免。
但第八节的硬指标是「`approved-drift.json` 的条目只减不增」——**把它从 0 条加到 1 条
就是违例**，哪怕理由成立。本批把这个违例消掉：`app_get_files` **真正归零**，
豁免条目删除，drift 回到 0 条。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| `offenders.app_get_files` | **0** | **1 → 0 ✅** |
| `approved-drift.json` 条目 | 只减不增 | **1 → 0 ✅** |
| `deps.bidirectional_pairs` | ≤20 | **20**（保持） |
| `totals.java_lines` | 只减不增（对照基线） | 基线 577,102 → **577,060**（-42） |
| `totals.java_files` | ≤2701 | 2700 |
| `guard.sh` / `--self-test` | rc=0 | rc=0 / rc=0（6/6） |
| `test-gate` 双变体 | rc=0 | rc=0（mobile 6,229 过 / leanback 6,041 过） |
| 双变体 `assemble*Debug` | 通过 | mobile 1m22s / leanback 1m01s |

## 三、怎么做到真正归零

`AppContext.ApplicationAppContext.context()` 原本 `return App.get()`。改成反向注册：

```java
// App.attachBaseContext
com.fongmi.android.tv.core.AppContext.install(this);   // App 本身就是 Context
```

删掉整个 `ApplicationAppContext` 类。至此 `AppContext.java` 里**零处** `App.get()`，
`App.java` 只有它自己的 `public static App get()` 定义行。

## 四、过程中撞到一个真问题：Robolectric 不走 `attachBaseContext`

第一版只做了注册、没有回落，mobile 单测立刻红了 **14 个**：

```
LoaderFailureLoggingTest        11 个用例
SubtitleProviderRegistryTest     2 个
SubtitleSourceManagerTest        1 个
```

**而且不是 NPE，是「内容变成空」**：

```
org.junit.ComparisonFailure: expected:<[fixture stdout]> but was:<[]>
```

`current()` 在 `Holder.CONTEXT == null` 时返回了一个会 NPE 的 lambda，但那 14 个用例
在拿到 null context 后走的是「静默跳过」分支，于是产出空结果而**不报错**。

**这是本轮最难查的一类失败**：没有异常、没有堆栈，只有内容凭空少了一部分。
如果门禁只看「有没有红」，它们会被当成测试环境噪声。

### 修法：回落值由 `App` 注入到 `AppHooks`

```java
// AppContext.current()
Context registered = Holder.CONTEXT;
return registered != null ? registered::getApplicationContext : AppHooks::applicationContext;

// App.attachBaseContext
com.fongmi.android.tv.core.AppContext.install(this);
// AppHooks.Impl.applicationContext() 返回 App.this
```

回落函数在 `App` 一侧，`AppContext.java` 因此仍然零处 `App.get()`。
——**关键是「谁持有 App 的引用」和「谁定义回落」可以分开**。

## 五、踩过的两个小坑

1. `git checkout` 恢复 `AppContext.java` 时把已删的 `ApplicationAppContext` 又带回来了，
   导致 `app_get_files` 仍是 1。**回滚后必须重新测量，不能假设回滚是干净的。**
2. 删类时留下一个多余的 `}`，编译报「需要 class、interface、enum 或 record」。
   结构删除应当用 `delete-symbol.py`，不该手写截断。

## 六、当前位置

分支 `master`，改动已通过双门禁与双变体构建，待提交。

## 七、下一步（恰好一个）

批次 B 与批次 C 的具名标准都已达成。下一个是阶段 3，
但 `ADR-0013` + `ab1edfc` 已实测「按前缀口径的 6 个 slice 全部不成立」。
所以下一步是**按真实职责重新统计 `TmdbDetailActivity` 的可搬方法集合**
（纯测量，不改代码），产出阶段 3 首个可执行 slice 的准确清单。
