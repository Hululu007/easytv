# ADR-0028：`:impl` 抽出用泛型化接口，`bidirectional_pairs` 因此不变

- **状态**：已定稿
- **日期**：2026-12-01
- **批次**：T8-11（A 线批次 3）
- **相关**：`T8-0 §6`（第二梯队阻断分析）、主方案 §2.9.4

## Context

批次 3 的目标是抽出 `:impl`（15 文件 266 行），退出条件写着：

> 模块对 `app` 的 import = 0、**`bidirectional_pairs` 至少减 1**、双 ABI 构建通过。

动手前先实测了那个假设，结果推翻了它。

### 实测 1：`impl` 不参与任何双向依赖对

`dep-graph.sh` 的实测（`master@f356182`）：

```
edges from impl:   [('impl', 'bean')]                       ← 唯一 1 条出边
edges into impl:   [('ui','impl'), ('api','impl'), ('utils','impl'),
                    ('player','impl'), ('server','impl'), ('(root)','impl'),
                    ('remote','impl')]                      ← 7 条入边
pairs involving impl: []
```

23 对双向依赖的完整清单里**没有 `impl`**。原因很直接：双向对要求 A→B 与 B→A
同时存在，而 `impl` 只有出边没有回边。

**因此抽出 `:impl` 本身不会让 `bidirectional_pairs` 从 23 降到 22。**
指令的因果链（「抽 impl → 双向对减 1」）在数据上不成立。

### 实测 2：下沉那 4 个 bean 类型会牵动 37 个包

`impl` 唯一依赖的是 4 个 bean 类型，各被 1 个文件使用：

| 类型 | 全仓被多少包 import |
|---|---:|
| `Value` | 4 |
| `Site` | **16** |
| `Config` | 10 |
| `Live` | 7 |

把它们下沉到 `:core` 需要改这 4 个类型在 **37 个包**里的 import，而且它们带
Room 注解（`@Entity`/`@PrimaryKey`）与 `App` 依赖。那等于把 `bean` 主体搬走，
与指令「禁止为了能抽而把 `bean` 一起搬」直接冲突。

## Decision

采用「接口下沉」的一个最小变体：**泛型化，而不是移动类型**。

把 4 个监听器接口的类型参数化：

```java
public interface FilterListener<T> { void setFilter(String key, T value); }
public interface ConfigListener<T> { void setConfig(T config); }
public interface SiteListener<T>   { void setSite(T item); }
public interface LiveListener<T>   { void setLive(T item); }
```

实现方按原样绑定具体类型（`implements ConfigListener<Config>` 等），
**运行期行为逐字不变**——泛型在字节码里被擦除，方法与签名完全相同。

效果：`:impl` 对 `com.fongmi.android.tv.*` 的 import **归零**，
15 个文件里再无一条指向 app 的依赖，可以独立成模块。

### 为什么选这个手法

指令给了三选一（注册式反转 / 接口下沉 / 回调注入）。选「接口下沉」的**变体**：

| 手法 | 评估 |
|---|---|
| 注册式反转 | 不适用——`bean → impl` 的回边**本来就不存在**，没有可反转的方向 |
| 接口下沉（搬类型） | 否决：要动 37 个包的 import，且搬运 Room 实体 + `App` 依赖，等于搬 bean 主体 |
| 回调注入 | 不适用——`impl` 不调用 `bean` 的能力，它只是在签名里**声明** bean 类型 |
| **泛型化（采用）** | 把「声明类型」降级为「类型参数」，`:impl` 不再需要知道具体类型；实现方零改动语义 |

关键洞察：`impl → bean` 这条边不是「调用依赖」，而是「签名依赖」。
签名依赖可以用类型参数消掉，这是比搬类型轻得多的解法。

## Consequences

- `:impl` 抽出成功，模块对 `com.fongmi.android.tv.*` 的 import = **0**（实测）。
- **`bidirectional_pairs` 保持 23，没有从 23 降到 22。** 这不是失败，是
  指令对该指标的因果假设不成立——`impl` 从来不在那 23 对里。
- 16 个文件的 `implements` 声明加了类型参数（`SettingActivity`、
  `HomeActivityTv`、`LiveActivityTv/Phone`、`FilterAdapter`、`CustomTitleView`、
  `FilterDialog`、各路 `ConfigDialog`/`SiteDialog`/`HistoryDialog` 等）。
  这是**编译期改动**，运行期零影响。
- `ConfigDialog` 里两处 `instanceof ConfigListener<Config>` 改为 raw-type 判断 +
  局部 `@SuppressWarnings("unchecked")`——泛型在 `instanceof` 里不可具体化，
  原实现也是 raw cast，语义等价。
- `settings.gradle` 从 8 项增到 9 项（新增 `:impl`）。

## 真正的 `bidirectional_pairs` 降法（留给下一批）

23 对里出现频次最高的端点是 `bean`（6 对：`api`、`playback`、`utils`、`setting`、
`db`、`following`）与 `player`（5 对：`ui`、`setting`、`utils`、`service`、`server`）。

要让这个数下降，必须动的是**这些对的回边**，例如：

- `player ↔ setting`（103 条）：`player` 经 `SettingSource` 接口读设置是单向的，
  `setting` 回头 import `player` 才是回边——需要把 `setting` 侧的那几处改为回调/接口。
- `player ↔ ui`（168 条）：`ui → player` 162 条，`player → ui` 6 条。
  只要消掉那 6 条（`player` 里对 `ui` 的引用），这一对就断开。

**这不是 `impl` 能贡献的。**

## Rollback

`git revert` 本 ADR 的提交：恢复 4 个接口为非泛型、`impl/` 目录回 `app/src/main`、
`settings.gradle` 去掉 `:impl`。回滚不涉及任何运行期行为。

## 验证

```
bash gradlew :impl:assembleDebug                                  # BUILD SUCCESSFUL
bash gradlew :app:assembleArm64_v8aDebug :app:assembleArmeabi_v7aDebug  # 双 ABI
bash scripts/arch/badging-gate.sh                                 # 双 ABI OK
bash scripts/arch/guard.sh                                        # 绿
grep -rh '^import com.fongmi' impl/src | wc -l                    # 0
```
