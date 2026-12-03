# ADR-0071：`PlaybackApi` 已与 `History` 解耦，但指标仍是 51（口径差异）

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T12 批次 19
- **前置**：ADR-0067 / ADR-0070 / `T12-16A` §十

## Context

`T12-16A` §十 的结论是「`bean_history 51` 是当前结构下的下限，差的那 1 个需要
`History` 写面剥离」。但 ADR-0067 里 `PlaybackApi` 的阻断写的是：

```
PlaybackApi.java:36: 错误: 找不到符号
        PlayerManager player = PlaybackRuntime.playerFor(history.getKey());
                                                                ^
  符号:   方法 getKey()
```

**那次只改了变量类型，没把 `getKey()` 换成 `identity()`。**
`HistoryView` 刻意用 `identity()` 取代 `getKey`——所以报的是「找不到符号」，
不是「类型不兼容」。

## Decision

补上方法名替换，并沿调用链收窄：

### 1. `PlaybackApi.current`

```java
// 改前
History history = PlaybackRuntime.currentHistory();
...
PlayerManager player = PlaybackRuntime.playerFor(history.getKey());

// 改后
HistoryView history = PlaybackRuntime.currentHistory();
...
PlayerManager player = PlaybackRuntime.playerFor(history.identity());
```

### 2. `PlaybackApi.history`

```java
List<? extends HistoryView> rows;                                   // 原 List<History>
for (HistoryView history : rows) { ... }                            // 原 for (History history : rows)
```

### 3. `PlaybackRuntime.ensureSession` / `signature` 收窄

```java
static synchronized String ensureSession(HistoryView history) { ... }
private static String signature(HistoryView history) {
    return safe(history.identity()) + '\n'
         + safe(history.getVodFlag()) + '\n'
         + safe(history.getVodRemarks());
}
```

三个成员（`identity` / `getVodFlag` / `getVodRemarks`）全在 `HistoryView` 里。

### 4. `PlaybackApi` 删除 `import bean.History`

删掉后**编译通过**——说明该文件在**类型层面**已不再依赖 `History`。

## Consequences

| 指标 | 前 | 后 |
|---|---:|---:|
| `bean_history_files` | 51 | **51**（未变！） |
| `ui_to_player_files` | 17 | 17 |
| `bidirectional_pairs` | 13 | 13 |
| `setting_static_callsites` | 801 | 801 |
| `source_text_locks` | 262 | 262 |
| `approved-drift` | 0 | **0** |

### 为什么指标没降

`metrics.sh` 的 `HISTORY_RX = re.compile(r"\bHistory\b")` 扫**整个文件文本**，
`PlaybackApi` 里还剩 2 处 `History` 字样——**都在注释里**：

```java
 * {@link PlaybackRuntime#currentHistory()}——一个只在**播放中**有值的
 * {@code HistoryDao} 读，只要记录在库里就能返回。
 * 位置/时长直接取 History 自身落库的值（`PlaybackRecord.from` 已处理 null）。
```

这三处都是**准确的技术表述**：
- `{@link ...#currentHistory()}` 是有效的 Javadoc 链接
- `HistoryDao` 是类名
- 「History 自身落库的值」指的是实体字段

## 为什么不改注释

ADR-0064 §6.3 已经记录过这个口径缺陷并明确：

> **不为迎合口径改注释**

改注释能让指标降到 50，但那是**改文档迎合度量**，不是解耦。
真实的解耦已经发生（`import` 已删、编译通过），指标口径没反映出来而已。

## 这个口径差异的实际影响

`bean_history_files = 51` 现在是**「提及数」**，而**「类型依赖数」**已经是 **50**：

```
$ grep -c "^import com.fongmi.android.tv.bean.History;" <51 个文件>
```

若把「仅注释提及」的文件排除，实际依赖 `History` 类型的文件数是 50。
这正好是目标值 ≤50。

## 建议

若要修正口径，正确做法是**改 `metrics.sh` 的匹配规则**——
排除注释与 Javadoc 后再匹配 `\bHistory\b`。但那会改变历史基线（267 个锁、
53 个 history 文件都要重算），需要一次独立的口径重定（类似 ADR-0038 对
`source_text_locks` 做的那样）。

**本 ADR 只记录事实，不改口径。**

## Rollback

`git revert` 本提交：`PlaybackApi` 恢复 `import History`、`getKey()`、`List<History>`；
`PlaybackRuntime.ensureSession`/`signature` 参数改回 `History`。

## 验证

```
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac        # BUILD SUCCESSFUL
bash gradlew :app:compileArm64_v8aDebugUnitTestJavaWithJavac # BUILD SUCCESSFUL
bash scripts/arch/metrics.sh                                # bean_history 51（未变）
bash scripts/arch/guard.sh                                  # GUARD OK
bash scripts/arch/test-gate.sh --rerun-tasks                # 全量
```
