# ADR-0050：`bean_history_files ≤ 45` 需要改跨包签名 —— 本轮不达成

- **状态**：已定稿
- **日期**：2026-12-02
- **批次**：T10-4（批次 4）
- **相关**：`HistoryView`（21 成员只读接口）、ADR-0015（`bean_history_files` 地板 42）

> 状态说明：不可达，附两次实测取证。

## Context

目标是 `bean_history_files 57 → ≤45`，需减 12。

指标的构成：

```python
HISTORY_RX = re.compile(r"\bHistory\b")     # 裸词 History
# 统计 app/src/main/java 下命中该正则的文件数
```

指令给的思路是：「`HistoryView` 已存在（21 成员）。剩余 57 个文件里有三类：
读、写、既是类型又调静态方法。按三分类处理，能收窄的收窄，写回的保留并记账。」

本批按这条思路做，做了两轮，都失败，并测出了根因。

## 一、第一轮：只筛「无 setter / 无 new / 无静态调用」

筛出 25 个「纯只读」文件，批量把 `History` 改成 `HistoryView`：

```
rewritten: 17
bean_history_files: 57 -> 40     # 指标看起来达标了
```

**但编译失败，100 个错误。** 典型：

```
HistoryResumeCoordinator.java:272: 错误: 找不到符号
    ... Objects.equals(expected.getKey(), current.getKey())
  符号: 方法 getKey()
  位置: 类型为HistoryView的变量 current
```

**根因**：`HistoryView` **刻意不暴露 `getKey()`**（类注释写明「契约刻意不暴露
`getKey()`——存储键是持久化细节，消费方要的是身份」）。而 `getKey()` 恰恰是
这类代码最常用的成员。第一轮的判据「没有 setter」太宽——`getKey()` 是 getter，
但它不在接口里。

**17 个文件全部回退。**

## 二、第二轮：严格判据（每一次成员访问都必须在接口内）

改成：该文件对 `History` 对象的**每一次**成员访问，都必须是 `HistoryView`
声明过的 21 个成员之一；出现任何一个接口外成员就跳过。

```
HistoryView 成员: 21
rewritten: 6
    CastEvent / OriginSessionService / FollowingActivity
    SearchActivity / VideoActivity / ReceiveDialog
skipped: 41
bean_history_files: 57 -> 51     # 只降 6，距 ≤45 还差 6
```

**又编译失败，28 个错误。** 典型：

```
VideoActivity.java:289: 错误: 不兼容的类型: HistoryView无法转换为History
    VideoActivityPhone.startDirectTmdb(..., resumeHistory);
HomeActivityTv.java:1171: 错误: 找不到符号
    VideoActivity.cast(this, event.history().save(VodConfig.getCid()));
  符号: 方法 save(int)
  位置: 接口 HistoryView
```

**根因**：改一个文件的**局部**参数类型会把收窄传染给下游——`VideoActivity` 的
`resumeHistory` 参数被放宽成 `HistoryView` 后，调用 `VideoActivityPhone.startDirectTmdb`
（它仍要求 `History`）就编译不过；`CastEvent.history()` 变成 `HistoryView` 后，
`HomeActivityTv` 就不能再调 `.save(...)`。

**这是类型收窄的固有代价**：收窄一个接口的**边界**必须一次性收窄整条调用链，
否则中间任何一环都会断。而这条链横跨 `playback` / `ui` / `service` 多个包。

**6 个文件全部回退。** 指标回到 57。

## 三、为什么 ≤45 需要「改跨包签名」

要真正降 12 个文件，必须选中 12 个文件并把它们的 `History` 引用**连同所有
上下游签名**一起收窄。实测这条链的规模：

| 障碍 | 文件数 | 说明 |
|---|---:|---|
| `List<History>` / `Map<...,History>` 泛型容器 | **11** | 改成 `List<? extends HistoryView>` 后，下游任何 `list.get(i).save(...)` 都会断 |
| `History.静态调用` | 4 | `History.buildKey(...)` 等，接口没有 static 方法 |
| `new History(...)` | 1 | 构造，必须是实体 |
| `getKey()` / `save()` / `copy()` / `setXxx()` 等接口外成员 | 15 | `HistoryView` 刻意不含写入面与存储键 |
| 其余（已可收窄的） | 6 | 单独收窄会传染下游 |

**只有 6 个文件在「孤立看」时可收窄，而这 6 个的改动各自都会让下游断。**

## 四、决议

**`bean_history_files ≤ 45` 本轮不达成，卡点已量化。**

1. 指标统计的是「文件是否出现裸词 `History`」——**这是对领域模型的正常依赖**，
   不是耦合缺陷。57 个文件里 51 个把 `History` 当类型用（读它的数据），
   只有 6 个是纯粹的方法调用。
2. 要降这个数，唯一的路是**把 `HistoryView` 的边界一次性推到整条调用链**，
   涉及 `playback` / `ui` / `service` 多个包的公开签名。那是独立的重构工程，
   不是一批能完成的。
3. **不建议为了指标而降它**：`History` 是应用的核心领域实体，51 个文件引用它
   是合理的。`HistoryView` 的价值在于「新代码优先依赖接口」，
   而不是「存量一次性改完」——它的类注释也是这么写的。

### 若将来要做，正确的前置条件

1. 先把 `HistoryView` 补齐到「只读消费方真的需要」的完整面（类注释说扩展成员
   是「因为消费方真的需要」才加的，但 `getKey()` 被刻意排除——需要重新评估
   这个决定是否适用于存量代码）；
2. 或把 `History` 的写入面拆成独立的 `HistoryWriter`，让 `HistoryView` 只读、
   `HistoryWriter` 只写，两者都实现于实体；
3. 无论哪条，都必须**一次改完一条完整调用链**，不能分批。

## Alternatives

- **A（采纳）：不做，记录卡点。** 单独收窄会传染下游，实测两次均编译失败。
- **B：硬做，一次改完整条链。** 否决于本轮：涉及 `playback`/`ui`/`service`
  多个包的公开签名，规模超出预算，且指标语义（引用领域实体）并不构成缺陷。
- **C：改指标口径，把 `\bHistory\b` 改成「只在方法调用位置计数」。**
  否决。那是为了达标而改度量，不是真降耦合——ADR-0025/0038 已经吃过一次
  「口径漂移冒充回收」的教训。
- **D：删 `HistoryView`，改为统一用实体。** 否决。接口的方向是对的，
  只是存量迁移的代价高。

## Consequences

- `bean_history_files` 保持 **57**。这是本轮四条指标里**唯一未达成**的一条。
- 两次失败的实测数据（17 个文件 → 100 错误；6 个文件 → 28 错误）已记录，
  后续不必重复尝试同样的路径。
- `HistoryView` 接口本身不改（21 成员）。
- 风险：无。本批净改动为 0（全部回退）。

## Rollback

本批无净改动（两轮都完整回退），无需回滚。

## 验证

```
$ bash scripts/arch/metrics.sh
bean_history_files: 57            # 未变

$ bash gradlew :app:compileArm64_v8aDebugJavaWithJavac
BUILD SUCCESSFUL                  # 回退后恢复

$ git status --short
（clean —— T10-4 无净改动）
```

两次失败的取证（已记录，勿重试）：

| 轮次 | 判据 | 改写文件 | 错误数 | bean_history |
|---|---|---:|---:|---:|
| 1 | 无 setter / 无 new / 无静态调用 | 17 | **100** | 57→40（假达成） |
| 2 | 每次成员访问都在 `HistoryView` 的 21 成员内 | 6 | **28** | 57→51（假达成） |
