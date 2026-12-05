# ADR-0030：`player → ui` 归零，`bidirectional_pairs` 23 → 22

- **状态**：已定稿
- **日期**：2026-12-01
- **批次**：T8-16
- **相关**：ADR-0028（指出 `player ↔ ui` 是最大一对）、ADR-0029（6 → 3，记录当时认为做不到的部分）

> 状态说明：批次 3 退出条件达成。

## Context

ADR-0029 把 `player → ui` 从 6 条降到 3 条，并判断剩下的 3 条「每条都要先做 View 拆分」。
本批证明那个判断只对了一半：**`LyricsOverlayView` 的两条确实卡在 layout XML，但那个卡点可以解**；
`CustomWebView` 的那条则是另一回事——它卡的是**反向**依赖（`ui.custom → ui.dialog`），而不是 View 的 API 面。

## Decision

### 1. `LyricsOverlayView`：layout 引用改为代码注入

ADR-0029 认为「3 处 layout XML 引用」是搬包的阻断。实测发现是 **10 处**（ADR 当时只数了
base 目录）：

| 目录 | 出现次数 |
|---|---:|
| `layout/activity_video_phone.xml` | 2 |
| `layout/activity_video_tv.xml` | 2 |
| `layout-land/activity_video_phone.xml` | 2 |
| `layout-sw600dp/activity_video_phone.xml` | 2 |
| `layout-sw600dp-land/activity_video_phone.xml` | 2 |
| **合计** | **10** |

做法：把 10 处 `<com.fongmi.android.tv.ui.custom.LyricsOverlayView>` 改成 `<FrameLayout>`
（`android:id` 与布局属性原样保留），然后在两个 Activity 的 `getBinding()` 里
inflate 后挂载真实实例：

```java
private LyricsOverlayView lyricsView;
private LyricsOverlayView audioLyricsView;

private void mountLyricsOverlays() {
    lyricsView = new LyricsOverlayView(this);
    audioLyricsView = new LyricsOverlayView(this);
    ((ViewGroup) mBinding.lyrics).addView(lyricsView, MATCH_PARENT_LP);
    ((ViewGroup) mBinding.audioLyrics).addView(audioLyricsView, MATCH_PARENT_LP);
}
```

15 处 `mBinding.lyrics` / `mBinding.audioLyrics` 调用改为字段引用（机械替换）。
之后把 `LyricsOverlayView` 从 `ui/custom` 移到 `player/lyrics`，`LyricsController`
与 `DesktopLyricsWindow` 的 import 自然消失。

**行为等价性**：`FrameLayout` 占位与真实 View 都是 `MATCH_PARENT`，挂载后视图树深度
多一层但不改变测量结果（`FrameLayout` 单子 View 时按子 View 的 LP 兜底）；
`android:id` 仍在 `FrameLayout` 上，databinding 字段类型从 `LyricsOverlayView` 变成 `View`，
代码里统一走新字段。

### 2. `CustomWebView`：先解反向依赖，再搬包

ADR-0029 说「`CustomWebView` 依赖 `ui.dialog.tv.WebDialog`，搬包只是换方向制造新边」。
这个观察是对的，但结论应是**先解那条反向依赖**，而不是放弃：

- `CustomWebView` 只用 `WebDialog` 的 3 处（`create(...)` ×2、`dismiss()` ×2）；
- 把「弹一个嗅探窗」提成 `:core` 的 `UiNavigationHooks.showWebSnifferDialog(View, boolean)`，
  返回 `Object`（只需 `show()`/`dismiss()`，字段本来就是 `Object dialog`）；
- `dismiss` 改为反射调用 `dismiss()`——比断言具体类型更稳，因为 TV/phone 两个实现
  没有公共父类；
- 然后 `CustomWebView` 移入 `player/extractor`，`ParseJob` 同域。

## 结果

```
player → ui import 条数:  3 → 0        （本轮起点是 6，ADR-0029 后是 3）
player ↔ ui 双向对:        已断开        （不再出现在 bidirectional 列表里）
bidirectional_pairs:      23 → 22      ← 批次 3 退出条件达成
ui_to_player_files:       49 → 47
edges:                   325 → 324
```

剩余与 `player` 相关的双向对（都还在 22 里）：`player↔setting` 103、`player↔utils` 63、
`api↔player` 13、`player↔service` 11、`player↔server` 8。

## Alternatives

- **A：继续按 ADR-0029 判断「做不到」。** 否决：本轮实测证明两个卡点都可解，
  而且第一个卡点的规模（10 处而非 3 处）说明 ADR-0029 当时的测量不完整。
- **B：把 `CustomWebView` 的 `WebDialog` 依赖用接口抽掉、但不动 XML。** 不够——
  只解一半，`player → ui` 仍是 2 条，指标不动。
- **C：把整个 `ui.custom` 下沉到 `player`。** 过度：`ui.custom` 有 60+ 个 View，
  绝大多数与播放无关。

## Consequences

- **`bidirectional_pairs ≤ 22` 达成**，这是阶段 5 里第一次真实下降。
- `LyricsOverlayView` 与 `CustomWebView` 都进了 `player`，`player` 的行数增加约 640 行
  （两个类搬入），但这是搬家不是新增——`totals.java_lines` 基本不变。
- `mBinding.lyrics` / `mBinding.audioLyrics` 现在是 `View` 类型，调用方一律改走
  `lyricsView` / `audioLyricsView` 字段。若将来有人直接 `mBinding.lyrics` 调
  `LyricsOverlayView` 的方法，会编译失败——这是期望的（提醒走字段）。
- `UiNavigationHooks` 现在有 4 个方法，全部是「`ui` 注册、下层调用」的形态。
  阶段 6 抽 `:player` 模块时可整体替换为构造注入。

## Rollback

`git revert` 本 ADR 的提交：恢复 10 处 layout XML 的类名、把两个类搬回原位、
删掉 `mountLyricsOverlays` 与 `showWebSnifferDialog`。回滚不涉及运行期行为变化。

## 验证

```
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac        # BUILD SUCCESSFUL
bash gradlew :app:assembleArm64_v8aDebug :app:assembleArmeabi_v7aDebug  # 双 ABI
bash scripts/arch/badging-gate.sh                           # 双 ABI OK（改了 layout）
bash scripts/arch/test-gate.sh                              # 6625 / 23 / 3 / 6599
bash scripts/arch/dep-graph.sh                              # bidirectional_pairs=22
grep -rn 'import com.fongmi.android.tv.ui\.' app/src/main/java/com/fongmi/android/tv/player | wc -l   # 0
```
