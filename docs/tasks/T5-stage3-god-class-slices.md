# T5 · 阶段 3 上帝类垂直切片（执行锚点）

> 主方案依据：§4.6.1（拒绝 Delegate 横切）、§4.6.2（S1–S7 蓝图）、§4.6.4（VideoActivity）、
> §2.9.4（源码文本断言 A/B/C 分类）、§5 阶段 3、§6.1（≤800 行阶梯）。
> 前置阶段：阶段 0/1、4.2b、4.3 已完成；批次 A/B 完成；批次 C 停在 46 对（结构性依赖已登记，见下）。

## 恢复锚点（Recovery anchor）

- **目标**：`TmdbDetailActivity` 14,365 行 → 6 个 slice + facade（各 ≤800，facade ≤600）；`VideoActivity` 两侧合并为共享内核 + 两个 ≤600 薄壳。
- **验收（Gate T5）**：两个上帝类都 ≤800 行；`TmdbDetailActivityLayoutTest` 用例 132 → ≤15；无新增失败。
- **当前位置**：HEAD `8c6e370` + 本批（S1 状态搬迁第 1/3 子批）。`TmdbDetailActivity` 14,365 行；`inline*` 字段 50 → 39。
- **下一步（恰好一个）**：S1 状态搬迁第 2/3 子批 —— 再搬 12 个中频字段（`inlinePlaybackEpisode`/`Key`/`Flag`/`FlagKey`、`inlineStartPosition`、`inlineSearchKeyword` 等，约 76 处引用）。

## 阶段 3 之前遗留的结构性依赖（已如实登记，不假装完成）

批次 C 把双向依赖从 52 降到 **46**，其中 4 对由本任务关闭（`cache↔utils`、`playback↔service`、
`player↔subtitle`、`cache↔service`）。剩余 26 对中，本任务实测过 5 对，**全部是真实双向依赖**：

| 对 | 性质 | 结论 |
|---|---|---|
| `setting ↔ web`（1/5） | setting 需读 web 的内联站点注册表 | 结构性；随阶段 3 的 `ui` 切片或配置下沉关闭 |
| `api ↔ web`（2/6） | `VodConfig` 与 `WebHomeExtensionRegistry` 互相通知 | 同上 |
| `server ↔ web`（2/2） | 双向真实调用（HTTP 工具 / 服务器地址） | 结构性 |
| `history ↔ ui`（2/2） | `ui.helper.EpisodeSeasonPolicy` 错位但 185 处引用 | 代价不成比例 |
| `node ↔ playback`（2/1） | `OriginSessionService` 真用 NodeRuntime 生命周期方法 | 结构性 |

**结论**：其余 26 对不是"搬个类"能解决的，需要在阶段 3 之后做配置模型下沉（`api.config` → 中立层）。
Gate C 的 ≤20 目标本任务**未达成**，这是如实状态，不是遗漏。

## S1 状态搬迁的分批计划

按实际引用频次把 34 个纯值字段分成三批（方案要求"状态先动"，但一次搬 34 个会涉及 295 处
读写点，超出单批可控范围）：

| 子批 | 字段数 | 引用数 | 状态 |
|---|---:|---:|---|
| 1 | 11 | 46 | **本批完成** |
| 2 | 12 | ≈76 | 待做 |
| 3 | 11 | ≈173 | 待做 |

剩下 16 个字段**不能进状态容器**，各有硬约束：

| 类别 | 数量 | 为什么留下 |
|---|---:|---|
| UI/组件引用（`VodPlayerControlController`、`PlayerOsdController`、`PiP`、`View`…） | 13 | 有生命周期，要被 `initFusionPlayer` 创建与释放，属"会话"不是"状态" |
| `ActivityResultLauncher` | 2 | 与 `registerForActivityResult` 绑定，必须在 Activity |
| `Runnable`（`inlineHideControls` 等） | 3 | 是方法引用，绑定 Activity 实例方法 |

## 方案原文的一处笔误（已核实）

方案 §5 批次 3.2 的验收正则写作：

```bash
grep -cE "^\s{4}(private|protected|public)\s+.*\binline[a-z]\w*\s*(=|;)" TmdbDetailActivity.java
```

两处问题：①GNU grep 的 BRE/ERE 不认 `\s`，需 `[[:space:]]` 或 `-P`；②`inline[a-z]` 只匹配
**小写**开头的字段名，而实际字段全是 `inlinePlayback*`（驼峰大写），所以该正则恒为 0。

等价可用的口径（本任务使用）：

```bash
grep -cE "^[[:space:]]{4}(private|protected|public)[^;={(]*[[:space:]]inline[A-Za-z][A-Za-z0-9_]*[[:space:]]*(=|;)" \
  app/src/main/java/com/fongmi/android/tv/ui/activity/TmdbDetailActivity.java
```

修正后精确得到 50（与方案表格一致），搬迁后为 39。
