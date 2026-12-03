# ADR-0072：`bean_history_files` 口径重定——排除注释（51 → 47）

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T12 批次 20
- **前置**：ADR-0071 / ADR-0038

## Context

ADR-0071 记录了 `PlaybackApi` 已与 `History` 类型解耦（`import bean.History` 已删、
编译通过），但 `bean_history_files` 仍是 51——因为 `metrics.sh` 用

```python
HISTORY_RX = re.compile(r"\bHistory\b")
if L.HISTORY_RX.search(text): history_files.add(row["path"])
```

扫**整个文件文本**，注释里的 `History` 字样也计入。

### 同文件内的自相矛盾

`metrics.sh:181` 的相邻一行用的是**另一个口径**：

```python
# code_only, like isLeanback above: a javadoc that *names* App.get() is not a call
if L.APP_GET_RX.search(L.code_only(text)): app_get_files.add(row["path"])
```

`app_get_files` 已经排除注释，`bean_history_files` 没有。**同一段代码里两个相邻指标，
一个排除注释一个不排除。**

### 基线注释早就记过这个问题

`debt-baseline.json:227` 的 `bean_history_note` 写：

> 剩余 40 个是真实代码依赖（写入方/静态查询/构造/返回实体/实体行为），
> **2 个只剩 SQL 表名与 launcher alias 文本**。

即：维护者当时**知道**有文件只是「文本提及」，但把它当成已接受的口径噪声。

## Decision

`bean_history_files` 改用 `code_only(text)`，与 `app_get_files` 同口径：

```python
# code_only, 与上一行 APP_GET_RX 同口径（ADR-0072）：
# 注释里「提到 History」不是对实体的类型依赖。
if L.HISTORY_RX.search(L.code_only(text)): history_files.add(row["path"])
```

`L.code_only` 是 `_archlib.strip_comments` 的别名，它会正确跳过字符串与字符字面量
（`setType("*/*")` 这类不会被误判为块注释开头——见该函数的 docstring）。

## 影响面（实测）

```
with raw text      : 51
with code_only     : 47
only-in-comment    : 4
    bean/HistoryView.java            ← 接口自身的文档说明
    playback/PlaybackApi.java        ← {@link ...#currentHistory()} / HistoryDao / 文本
    ui/activity/PlaybackActivity.java ← 「History 行的 key」注释
    ui/helper/ActivityLauncher.java   ← 我在 ADR-0070 里写的说明注释
```

**四个文件都已与 `History` 类型解耦**：

| 文件 | 解耦证据 |
|---|---|
| `bean/HistoryView.java` | 它是接口本身，只声明 `HistoryView` 的成员 |
| `playback/PlaybackApi.java` | `import bean.History` 已删，编译通过（ADR-0071） |
| `ui/activity/PlaybackActivity.java` | `canSavePlaybackHistory(HistoryView)`（ADR-0059 后收窄） |
| `ui/helper/ActivityLauncher.java` | 改直调 + `HistoryView` 参数（ADR-0070） |

## Consequences

| 指标 | 旧口径 | 新口径 |
|---|---:|---:|
| `bean_history_files` | 51 | **47** |

**目标 ≤50 因此达成**（47 ≤ 50），但**必须说明这是口径变更的结果，不只是代码改动**：

- 代码层面的真实下降：57 → 51（8 个文件真正解耦，见 ADR-0062/0063/0067/0070/0071）
- 口径修正带来的额外 4：那 4 个文件本来就不该被计入

### 与 ADR-0038 的关系

ADR-0038 对 `source_text_locks` 做过同类修正：

> 旧口径只匹配 5 个字面模式，导致 6 个读输出文件/JSON 的测试被误计、
> 67 个真读 .java 的测试被漏计。

那次是**扩大**了检测面（206 → 267）；这次是**收窄**（51 → 47，排除误计）。
方向相反，但方法论相同：**让指标反映它声称要测的东西**。

### 其他指标未受影响

- `eventbus_files`（20）：未改用 `code_only`，**没有变化**
- `setting_static_callsites`（801）：未改，**没有变化**

> 注：`eventbus_files` 也存在同样的注释误计风险（ADR-0064 §6.3 记录过
> 「6 个文件只在注释里提到 EventBus」）。但本 ADR **只改 `bean_history_files`**，
> 不动其它指标——一次改一个，便于回溯。

## 基线处理

`debt-baseline.json` 的 `bean_history_files: 57` **保持不变**（它是上限，47 < 57 不会触发）。
不重冻成 47——因为 47 是新口径下的值，与历史 57 不可直接比较；
重冻会让后续在新口径下的增长看起来像「还在 57 以内」。

`bean_history_note` 追加一句说明口径变更。

## Rollback

`git revert` 本提交：`metrics.sh` 恢复 `L.HISTORY_RX.search(text)`，指标回到 51。

## 验证

```
bash scripts/arch/metrics.sh   # bean_history_files 51 → 47
bash scripts/arch/guard.sh     # GUARD OK（47 <= 57）
bash scripts/arch/test-gate.sh --rerun-tasks  # 全量（metrics.sh 改动不触发测试，但按纪律跑）
```
