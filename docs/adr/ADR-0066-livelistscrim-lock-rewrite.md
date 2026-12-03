# ADR-0066：`LiveListScrimTest` 源码断言改写为行为断言（`source_text_locks 267 → 266`）

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T12 批次 8
- **前置**：ADR-0065

## Context

ADR-0065 的结论是「`source_text_locks` 停在 267」，理由是三条筛法（256 / 0 / 1）
都指向「锁的都是行为测试覆盖不到的不变量」。

但其中有一类**例外**：断言的对象是**返回类型的可观察属性**，而不是实现细节的文本。

`LiveListScrimTest` 就是这种：

```java
// 改前（第 7 个用例，也是全文件唯一读源码的用例）
assertTrue(source.contains("new ColorDrawable("));
assertFalse(source.contains("GradientDrawable"));
```

`LiveListScrim.create(Context)` 返回 `Drawable`，实现是
`new ColorDrawable(withAlpha(opacity))`。**`ColorDrawable` 与 `GradientDrawable`
在 `Drawable` 类型层面可区分**——所以这条断言可以用 `instanceof` 表达，
比源码文本更强（源码文本能骗过「写了 `new ColorDrawable(` 但实际用了渐变」的情况）。

## Decision

把该用例从「读源码 + 文本断言」改写为「调 `create()` + 类型/取值断言」：

```java
@Test
public void theScrimIsOneFlatColourNotAGradient() {
    Drawable scrim = LiveListScrim.create(RuntimeEnvironment.getApplication());
    assertNotNull("an unset theme slot must still produce a scrim", scrim);
    assertTrue("the scrim must be a flat colour drawable, got " + scrim.getClass().getName(),
            scrim instanceof ColorDrawable);
    assertFalse("the scrim must never be a gradient drawable",
            scrim instanceof GradientDrawable);
    assertEquals("a flat scrim is uniform: the default alpha covers the whole rect",
            0xCC000000, ((ColorDrawable) scrim).getColor());
}
```

要点：

1. **加了 `@RunWith(RobolectricTestRunner.class)`** —— 同包已有 5 个 Robolectric 测试，
   基础设施现成；
2. **新增了一条原测试没有的断言**：`((ColorDrawable) scrim).getColor() == 0xCC000000`，
   把「默认 80% 黑」从纯函数层（`withAlpha`）提升到了 `create()` 的返回对象上；
3. **删掉了 `read()` helper 与三个 `java.nio.file` import** ——
   否则文件里仍有 `Files.readString`，指标口径仍会把它算作源码锁。

`ThemeController.profile` 默认 `null` → `configuredLiveListScrimOpacity` 返回 `null`
→ `resolveOpacity` 用 `DEFAULT_OPACITY`（0.80f）→ `withAlpha(0.80f) = 0xCC000000`。
这条链路在 Robolectric 下可完整跑通。

## Consequences

| 指标 | 前 | 后 |
|---|---:|---:|
| `source_text_locks` | 267 | **266** |
| `source_text_lock_cases` | 1,905 | **1,898**（−7，该文件 7 个用例全部不再计入） |
| `ui_to_player_files` | 17 | 17 |
| `bidirectional_pairs` | 13 | 13 |
| `bean_history_files` | 54 | 54 |
| `setting_static_callsites` | 801 | 801 |
| `approved-drift` | 0 | **0** |

保护强度**没有下降**：原断言只证明源码里有 `new ColorDrawable(` 且没有
`GradientDrawable`；新断言证明运行时产出的对象**确实是** `ColorDrawable`
且**不是** `GradientDrawable`，并额外验证了色值。

## 为什么只改了 1 个（不是 3–5 个）

按同一形态（「行为用例占多数 + 仅 1 个源码用例 + 断言可换成类型观察」）
把 267 个类全扫了一遍：

```
single-source-case locks whose assertions are ALL type-ish: 0
```

除 `LiveListScrimTest` 外**没有第二个**。同批考察过的其它候选：

| 候选 | 为什么不可同型改写 |
|---|---|
| `theme/PlaybackMenuScrimTest` | 有 **2 个**源码用例；且 `PlaybackMenuScrim` 是**渐变**（`GradientDrawable.Orientation.TOP_BOTTOM`），`instanceof` 只能验「是 GradientDrawable」～验不了「方向是 TOP_BOTTOM」 |
| `androidx/media3/mpvplayer/MpvHlsAdblockGateTest` | 2 个用例全是源码断言，锁的是**调用顺序**（`notify` 必须在 `mpvReturn` 之前）与**参数传递**——没有行为用例 |
| `setting/UiScaleContractTest` | 2 个用例都读源码（`Setting.java` + 三个 `strings.xml`） |
| `bean/VodTmdbParcelableTest` | 锁 Parcelable 实现行；Robolectric 的 `Parcel` 支持有限，真实往返测不出 |

## Rollback

`git revert` 本提交：`LiveListScrimTest` 恢复为读源码的 7 用例版本。

## 验证

```
bash gradlew :app:testArm64_v8aDebugUnitTest \
  --tests 'com.fongmi.android.tv.theme.LiveListScrimTest'   # BUILD SUCCESSFUL（7 用例）
bash gradlew :app:testArm64_v8aDebugUnitTest --rerun-tasks  # 全量
bash scripts/arch/metrics.sh                                # source_text_locks 267→266
bash scripts/arch/guard.sh                                  # GUARD OK
```
