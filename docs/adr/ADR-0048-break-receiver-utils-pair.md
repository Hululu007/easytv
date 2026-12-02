# ADR-0048：断开 `receiver ↔ utils` —— 内联 3 行工厂 + 直接用 Toast

- **状态**：已定稿
- **日期**：2026-12-02
- **批次**：T10-2（批次 2 第一对）
- **相关**：`T9-summary` §三 第五条判据（出边条数 ≠ 解耦工作量）

## Context

`bidirectional_pairs = 22`，其中 `receiver ↔ utils` 是**最小的一对**（各 1 条边）：

```
receiver -> utils    ShortcutReceiver: Notify.show(R.string.shortcut)
utils  -> receiver   PiP: ActionReceiver.getPendingIntent(activity, action)
```

按指令的优先级「先做出边最少的那几对」，这一对是第一个目标。

## Decision

两条边各自用最轻的手法断开：

### 1. `utils → receiver`：内联 `getPendingIntent`

原实现是 3 行的纯工厂：

```java
public static PendingIntent getPendingIntent(Context context, String action) {
    return PendingIntent.getBroadcast(context, 0, new Intent(action).setPackage(context.getPackageName()),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
}
```

`PiP` 是它唯一的调用方。把一个 3 行纯函数内联进 `PiP`（命名 `actionIntent`），
`utils` 就不再 import `receiver`。**广播接收方仍是 `ActionReceiver`，行为不变**。

### 2. `receiver → utils`：`Notify.show(int)` → `Toast`

原实现 `Notify.show(R.string.shortcut)` 最终是
`Toast.makeText(AppContext.current().context(), ResUtil.getString(resId))`。
`ShortcutReceiver` 直接改用：

```java
Toast.makeText(context, R.string.shortcut, Toast.LENGTH_SHORT).show();
```

**行为等价性**：两者都是短 Toast、都在主线程。差异只有「是否复用单例 Toast」——
广播接收器存活周期短，持有一个静态 Toast 实例只会延长 Context 引用，**复用没有收益**。
`receiver` 本来就已经 import `R`，所以这只新增了 `android.widget.Toast` 一个 import。

## Alternatives

- **A（采纳）：内联 3 行工厂 + 直接用 Toast。** 两条边各 1 处改动，零语义变化。
- **B：把 `Notify` / `ActionReceiver` 下沉到 `:core`。** 否决。`Notify` 依赖
  `ResUtil`（`utils` 内），下沉它要连带搬 `ResUtil`；`ActionReceiver` 依赖
  `PlaybackService`（`service`），下沉会造 `:core → service` 的新边。
  **为了断 1 条边而制造更深的依赖，不划算。**
- **C：把两个包合并。** 指令明令禁止（「那只是把双向依赖变成一个大包」）。

## Consequences

- `bidirectional_pairs`：**22 → 21**，`receiver ↔ utils` 从列表消失。
- `deps.bidirectional_pairs` 基线从 22 项剪到 21 项（pinned 54 → 53），`*_max` 22 → 21。
- `ActionReceiver.getPendingIntent` 现在**没有调用方**（`PiP` 是唯一消费者）。
  它被保留而不是删除：`ActionReceiver` 是公开的广播接收器，
  这个 static 方法是它对外契约的一部分，删它属于另一件事。
- 风险：极低。两处都是纯等价替换，且改动局限在 2 个文件。

## Rollback

`git revert` 本 ADR 的提交即可：`PiP` 恢复 `ActionReceiver.getPendingIntent` 调用、
`ShortcutReceiver` 恢复 `Notify.show`、还原 `deps.bidirectional_pairs` 基线。
无运行期行为变化。

## 验证

```
bash scripts/arch/dep-graph.sh --json-out /tmp/d.json
  bidirectional_pairs: 21        # 22 → 21
bash scripts/arch/guard.sh        # GUARD OK
bash scripts/arch/guard.sh --self-test  # SELF-TEST OK
bash gradlew :app:assembleArm64_v8aDebug  # BUILD SUCCESSFUL
bash gradlew :app:testArm64_v8aDebugUnitTest --tests 'com.fongmi.android.tv.receiver.*'
```
