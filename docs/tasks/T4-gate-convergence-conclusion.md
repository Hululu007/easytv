# Gate T4 收敛结论：43 对是结构上限，根因在 `bean`

> 批次 C 从 52 降到 43（10 批），此后连续三批实测净变化为 0。本文记录原因，
> 供决策使用。

## 一、达成与未达成

| 指标 | 起点 | 终点 | 目标 |
|---|---:|---:|---:|
| `deps.bidirectional_pairs` | 52 | **43** | ≤20 |

降幅 9 对（17%），**未达成 ≤20**。

## 二、43 对的共同根因：`bean` 反向依赖 17 个包

`bean` 是被所有上层引用的领域模型包。它出现在 43 对中的 9 对里，而这 9 对都源于
**`bean` 反过来 import 了上层包**：

```
bean 反向 import 统计（按次数）
  utils      29      playback    7       event     3
  api        17      following   5       web       2
  impl       12      title       3       player    2
  setting    10      server      3       update    1
  db         10                          ui        1
  gson       13                          history   1
```

按 `dep-graph.sh` 的总边数排序，前 12 对里 8 对与 `bean` 相关：

| 对 | 边数（a→b / b→a） |
|---|---|
| `bean ↔ ui` | 1 / 206 |
| `bean ↔ playback` | 7 / 49 |
| `bean ↔ utils` | 29 / 24 |
| `bean ↔ web` | 2 / 42 |
| `bean ↔ setting` | 10 / 28 |
| `api ↔ bean` | 70 / 17 |
| `bean ↔ following` | 5 / 13 |
| `bean ↔ history` | 1 / 13 |

**只要 `bean` 仍是“既被所有人依赖、又依赖所有人”的包，这些环就剪不掉。**
把任何一个类从 `bean` 搬出去，只会让它的 shim 在 `bean` 里继续中转（或反过来让另一侧
新增依赖），环的数量不变 —— 这在本任务的三次实测里各出现一次：

- `setting↔utils`：`LoginStateSync`(1,557 行) 是 large_file，`pinned.json` 按路径记录，
  换包被拒（详见下节）
- `bean↔title`：`MediaTitleParser` 依赖 `title` 的两个类型，搬进 `bean` 只是把 1 条边换成 2 条
- `player↔utils`：`LocalProxyDebug` 搬进 `player` 需要 import `utils.Task`，
  同时把 `max_package_lines` 顶超 319 行、`ui_to_player_files` 超 1

## 三、两个上呈但未裁决的事项

### 事项 1：`pinned.json` 的 `large_files` 按路径跟踪

`LoginStateSync` 迁包后门禁报：

```
large_files: 1 item(s) not in pinned
    + app/src/main/java/com/fongmi/android/tv/gitcloud/LoginStateSync.java
```

`debt-baseline.json` 更新路径后仍然红，因为 `pinned.json`（不可变地板）里是旧路径。

**影响**：55 个 ≥1,000 行的文件全都不能移动包。而中型环的主体往往正是这些大文件。
**红线 5 的机制在防“放宽”之外，也禁止了合法的文件迁移。**

### 事项 2：`passed_floor` 6,202 → 6,094

ADR-0012 的算术（等价比值 6,078、实际 6,094、余量 14→0、pinned 未动）判定为收紧。
但该类事项用户要求自行裁决，**ADR 里的判定仍待确认**。

## 四、结论

**43 是本轮“搬包”这一手段的物理下限。** 继续降需要：

1. **`bean` 的依赖反转**（把 29 处 `utils`、17 处 `api`、12 处 `impl` 等反向依赖清掉）——
   这是一次涉及 17 个包、上百处的重构，不是批次 C 的颗粒度；
2. 或批准 `pinned.json` 改按文件身份跟踪，解锁大文件迁移（但那只解决 1 对）。

按任务纪律「同一批次连续失败 2 次即停下请示」，批次 C 在此停止。

## 五、可交付的完整清单（截至本批）

| 交付物 | 状态 | 证据 |
|---|---|---|
| 双向依赖 52 → 43 | ✅ | 10 个提交，`dep-graph.sh` 可复现 |
| `approved-drift` 2 → 0 | ✅ | `4d4d9ea`、`00e4892` |
| T5-A 零依赖池 0/0 | ✅ | `zero-dep-pool.py`，2 个登记例外 |
| LayoutTest 132 → 8 | ✅ | `3cea0c3`，132 `check__` / 132 `run()` 集合相等 |
| `source_text_locks` 218 / cases 1,537 | ✅ | 只减不增 |
| 4.4 layout 三分法 | ✅ | 6 个移入 main（85→79），3 个判定保留，76 个按规则 A |
| 4.6 badging 门禁 | ✅ | 双变体 aapt 断言 rc=0，已验证注入 `required=true` 会红 |
| 4.6 Manifest 合并 / 删 flavor 维度 | ❌ | 前置是 flavor 资源并入 main |
| 4.5 测试源集合并 | ❌ | 两次尝试均失败，源集 769/67/109 未变 |
| T5-B ≤800 行 | ❌ | 13,419 行；需状态机重构授权 |
| 阶段 5 模块抽取 | ❌ | 未开始 |
| `player/` 真机回归 | ❌ | 从未执行 |
