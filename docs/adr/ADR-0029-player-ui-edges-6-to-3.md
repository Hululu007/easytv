# ADR-0029：`player → ui` 从 6 条降到 3 条，`player ↔ ui` 仍未断开

- **状态**：已定稿
- **日期**：2026-12-01
- **批次**：T8-13（A 线，批次 3 的补齐）
- **相关**：ADR-0028（`:impl` 抽出时指出 `player ↔ ui` 是最大一对）、`T8-0` §6

> 状态说明：部分达成。

## Context

批次 3 的退出条件「`bidirectional_pairs` 至少减 1」未达成。ADR-0028 末尾指出
最可行的降点是 `player ↔ ui`（168 处引用，其中 `player → ui` 只有 6 条）。
本批尝试从这 6 条入手。

## Decision

用 `:core` 的 `UiNavigationHooks` 反转其中 3 条**向上导航**调用：

| 文件 | 原依赖 | 改法 |
|---|---|---|
| `player/extractor/Push.java` | `ui.activity.VideoActivity.start(...)` | `UiNavigationHooks.openPlayback(activity, url)` |
| `player/mpv/PlaybackRecoveryMonitor.java` | `new Intent(context, PlaybackRecoveryActivity.class)` | `UiNavigationHooks.openRecovery(context, token)` |
| `player/IntroSkipKinds.java` | `ui.dialog.LightDialog.apply(dialog)` | `UiNavigationHooks.applyDialogShell(dialog)` |

实现注册在 `App.attachBaseContext`，与 `AppHooks` / `AppContext` 同一位置——
`ui` 层知道具体 Activity，`player` 只依赖 `:core` 的接口。

## 结果：6 → 3，但 `bidirectional_pairs` 仍是 23

```
player → ui 条数:  6 → 3
player ↔ ui 引用:  168 → 164
bidirectional_pairs: 23 → 23（未变）
```

**为什么没降到 22**：双向对要求 `player → ui` 完全不剩。还剩 3 条：

| 残留 | 原因（实测） |
|---|---|
| `ParseJob → ui.custom.CustomWebView` | 用它的 7 个成员（`create`/`start`/`stop`/`destroy`/类型化 List/CompletableFuture）；而 `CustomWebView` 依赖 `ui.dialog.tv.WebDialog`，搬包会制造新的 `player → ui` 边 |
| `LyricsController → ui.custom.LyricsOverlayView` | API 面 4 个方法，接口化可行 |
| `DesktopLyricsWindow → ui.custom.LyricsOverlayView` | **同一类，但被当作 `View` 用**：`setOnTouchListener` / `performClick` / 加进 `WindowManager`，接口化后这些调用无法表达 |

`LyricsOverlayView` 还被 **3 处 layout XML 以全限定名引用**
（`activity_video_phone.xml` ×2、`activity_video_tv.xml` ×1），
搬包必须同步改 `ui` 的资源，databinding 会重新生成。

## 试过并回退的两条路

1. **把 `LyricsOverlayView` 搬到 `player/lyrics`。**
   `git mv` + 改 package 后编译失败：
   `ActivityVideoPhoneBinding.java: 错误: 找不到符号`（3 处）。
   根因是 layout XML 里的全限定类名。回退。

2. **抽 `LyricsOverlay` 接口 + 工厂 hook。**
   `LyricsController` 的 4 个方法能对上；但 `DesktopLyricsWindow` 需要
   `view.setOnTouchListener(...)`、`view.performClick()`、把 view 加进 `WindowManager`——
   这些都是 `View` 的 API，接口表达不了。连改两轮仍编译不过，回退。

## Consequences

- `player → ui` 降到 3 条，`player ↔ ui` 从 168 降到 164。
- **`bidirectional_pairs` 保持 23，批次 3 的退出条件仍未达成。**
- 新增 `:core` 的 `UiNavigationHooks`（3 个方法 + `Impl`）。`core/build.gradle` 加
  `compileOnly libs.appcompat`（`applyDialogShell` 形参是 `androidx.appcompat.app.AlertDialog`）。
- 未注册实现时三个方法都是安全的 no-op / false，降级路径与改动前一致。

## Alternatives

- **A：继续硬拆 `LyricsOverlayView`。** 否决于本批：需要先把它从 layout XML 里
  的静态引用改为代码注入（3 个 layout + databinding），再拆 `View` 的 API 面。
  那是独立的 View 重构，不是「断一条 import」。
- **B：把 `CustomWebView` 一起搬。** 否决：它依赖 `ui.dialog.tv.WebDialog`，
  搬了只是换个方向制造边。
- **C：接受 23 不变。** 本批即此结论——不是不想做，是剩下的 3 条每条都要求
  先做 View 层拆分。

## 下一批要做的（按成本排序）

1. **`LyricsController` 那条**：它只用 4 个方法，抽接口即可。但单独抽它不断开双向对
   （`DesktopLyricsWindow` 还在）。
2. **把 `LyricsOverlayView` 的 layout 引用改为代码注入**（3 处 XML），然后才能搬包，
   一次性消掉 2 条。
3. **`ParseJob` 的 `CustomWebView`** 最贵：要么先解 `CustomWebView → WebDialog`
   的依赖，要么把整个 `ui.custom` 的网络嗅探部分下沉到 `player`。

三条都做完，`player → ui` 才归零，`bidirectional_pairs` 才会 23 → 22。

## Rollback

`git revert` 本 ADR 的提交：恢复 3 个文件的原始 import、删掉
`core/.../UiNavigationHooks.java` 与 `App.java` 里的注册块、`core/build.gradle`
去掉 `compileOnly libs.appcompat`。回滚不涉及运行期行为变化。

## 验证

```
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac   # BUILD SUCCESSFUL
bash scripts/arch/guard.sh                             # GUARD OK
bash scripts/arch/test-gate.sh                         # 6625 / 24 / 3 / 6598
bash scripts/arch/dep-graph.sh                         # player→ui = 3 条
```
