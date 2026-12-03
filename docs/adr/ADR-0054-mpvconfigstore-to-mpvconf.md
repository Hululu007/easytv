# ADR-0054：`MpvConfigStore` 下沉到 app 新顶层包 `mpvconf`（而非 `:core`）

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T11-1（批次 1 第一单元）

## Context

`ui_to_player_files` 卡在 47 两轮未动。上一轮（`T11-summary` §四）尝试把
`mpv.MpvConfigStore` 搬进 `:core`，卡在 27 处 `R.string.mpv_config_*`
（18 个唯一键）——`:core` 是 library module，**没有 `res/`**。
那次搬迁被完整回退，并在 §五 留下建议「先做资源下沉」。

本轮重新测量后发现：**「搬去 `:core`」这个目标本身就是错的前提。**

### 实测：47 个文件的类型分布

```
引用 PlayerManager    30 个文件   ← 纯搬类动不了
不引用 PlayerManager  17 个文件   ← 可搬类的全部空间
```

A 组 17 个文件里，按「搬掉某类型能让多少文件退出 `ui_to_player`」排序：

| 类型 | A 组文件数 | 搬走后的净收益 |
|---|---:|---:|
| `mpv.MpvConfigStore` | 6 | **4**（另 2 个还引用别的 player 类型） |
| `Source` | 2 | 2 |
| `IntroSkipKinds` | 2 | 2 |
| 其余 | 各 1 | 1 |

**`MpvConfigStore` 是唯一有杠杆的类型。** 而引用它的 4 个文件
（`MpvConfigProfileAdapter` / `MpvConfigCreateDialog` / `MpvConfigDialog` /
`MpvCustomButtonDialog`）**全部只 import 它一个 player 类型**——搬走即退出。

## Decision

**新建 app 内顶层包 `com.fongmi.android.tv.mpvconf`，把三个类型搬进去：**

| 类型 | 原位置 | 理由 |
|---|---|---|
| `MpvConfigStore`（1,444 行） | `player.mpv` | mpv 配置的存取，不是播放引擎 |
| `MpvSubtitleStylePolicy`（9 行） | `player.mpv` | 只有 `ASS_OVERRIDE` 一个常量，store 用到 |
| `MpvConfigSync`（329 行） | `utils` | 备份/恢复 store 的目录，与它同生共死 |

### 为什么不是 `:core`

`:core` 是独立 Gradle 模块，**没有 `res/`**。`MpvConfigStore` 用了 15 处
`ResUtil.getString(R.string.mpv_config_*)`，搬进 `:core` 就必须连带搬 18 个字符串
（× 3 个 locale = 54 条）并改写 R 类引用。

而 **app 内的新顶层包与 `:app` 共享同一个 R 类**（`com.fongmi.android.tv.R`），
18 个字符串**一个都不用动**。这是本轮相对上一轮的关键修正。

### 为什么必须带上 `utils.MpvConfigSync`

若只搬 store：`mpvconf → utils`（`ResUtil`）与 `utils → mpvconf`（`MpvConfigSync`）
会同时成立——**新增一对 `bidirectional_pairs`**，本轮记账规则明令禁止（任一指标上升即失败）。

把 `MpvConfigSync` 一起搬走，`utils → mpvconf` 这条边不存在，实测零新增对。

## Consequences

- `ui_to_player_files` **47 → 43**（−4），退出名单：
  `MpvConfigProfileAdapter` / `MpvConfigCreateDialog` / `MpvConfigDialog` / `MpvCustomButtonDialog`。
- `bidirectional_pairs` **17 → 17**（不升）。新包 `mpvconf` 与任何包都不构成双向对。
- `java_lines` 578,071 → 578,071（0，纯搬移），`main_java_lines` 404,262（0）。
- 新增顶层包 `mpvconf`，`package_count` 47 → 48。
- `large_files` 基线里 `MpvConfigStore` 的路径同步改到新位置（同一提交内），
  行数上限不变（1444）——**这是路径搬家，不是放宽阈值**。

## Alternatives

- **A（采纳）：app 内新顶层包 `mpvconf`。** R 类不变、零新增 bidir 对、编译通过。
- **B：`:core` + 下沉 res。** 上一轮已试并回退；成本是 54 条字符串 + R 类改写 +
  `catvod`/`ResUtil`/`MpvSubtitleStylePolicy` 一串依赖。**收益与 A 相同**，成本高一个数量级。
- **C：`player` 包内拆子包（`player.mpv.conf`）。** 无效——指标按**顶层包**计数，
  子包仍在 `player` 下，`ui_to_player_files` 不动。
- **D：改成接口。** 这是批次 2 的工具，且 `ui` 对它的依赖是**类型依赖**
  （`MpvConfigStore.ConfigProfile` / `.CustomButton` 是 class，不是方法），接口帮不上。
  见 ADR-0053 的同一论证。

## Rollback

`git revert` 本提交：三个类回到 `player/mpv` 与 `utils`，基线路径改回原值。
无运行期行为变化（纯包移动）。

## 验证

```
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac   # BUILD SUCCESSFUL
bash gradlew :app:testArm64_v8aDebugUnitTest \
     --tests 'com.fongmi.android.tv.mpvconf.*'          # BUILD SUCCESSFUL
bash scripts/arch/dep-graph.sh                          # ui_to_player 47 → 43, bidir 17
bash scripts/arch/guard.sh                              # GUARD OK
```
