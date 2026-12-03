# T12-16B：`source_text_locks 262 → ≤250` 的验证手段升级立项

- **状态**：**立项，未实施**
- **日期**：2026-12-03
- **来源**：ADR-0066 五批尝试 / ADR-0069 第三批分类
- **前置**：ADR-0066 / ADR-0068 / ADR-0069

## 一、前置纠正：`androidTest` 基础设施**已存在**

ADR-0066 第四批把「Activity 装配类源码锁」判为不可改，依据是 Robolectric 无法 inflate：

```
android.view.InflateException: Binary XML file line #44: Binary XML file line #21:
You must supply a layout_width attribute.
```

**这个结论只在 Robolectric 下成立。** 本轮核查发现仓库已有完整的 instrumented test 设施：

| 项 | 现状 |
|---|---|
| `testInstrumentationRunner` | `androidx.test.runner.AndroidJUnitRunner`（`app/build.gradle:49`） |
| `androidTestImplementation` | `libs.androidx.test.runner` / `junit` / `room.testing` / `work.testing` |
| 已有测试目录 | `app/src/androidTest/java/com/fongmi/android/tv/{following,gitcloud,playback,player,plugin,theme,tts,ui}` |
| `ActivityScenario` 使用 | 至少 5 个文件，含 **`LiveSourceFallbackInstrumentedTest`（直播页）** |

即：`LiveListScrimWiringTest` 的用例 1/2（断言 `LiveActivityTv`/`Phone` 调了
`LiveListScrim.create(this)`）**可以用 `ActivityScenario` 在 androidTest 里验证**——
起 Activity 后读 `recycler.getBackground()`，断言 `instanceof ColorDrawable`。

## 二、目标状态

`source_text_locks` 计的是**单元测试里读源码的类**。目标是让一部分锁的**不变量**
改由 instrumented test 承担，然后删掉对应的单测源码断言。

**注意：删掉单测源码断言 = `source_text_locks` 下降，但保护强度不能降**——
必须先在 androidTest 里写出等价的（或更强的）行为断言，再删。

## 三、可迁移的三类 + 不可迁移的一类

### 类型 A：Activity 装配断言（可迁移，约 15–20 个类）

**特征**：断言「某 Activity 里调了某个 API」。

**代表**：

| 测试 | 断言 |
|---|---|
| `theme/LiveListScrimWiringTest` 用例 1/2 | `LiveActivityTv`/`Phone` 调 `LiveListScrim.create(this)` |
| `utils/HlsAdblockNoticeTest` | 多个 Activity 都调 `HlsAdblockNotice.message(...)` |
| `ui/dialog/SiteDialogSelectionScrollSourceTest` | `SiteDialogPhone.onGroupClick` 里 `recycler.post(...scrollToPosition(...))` |
| `ui/activity/VideoActivityDanmakuNullSafetyTest` | 弹幕入口在每套 flavor 里都处理 null episode |
| `cache/CacheFullCleanupTest` | 每个清理调用点都用共享规则 |

**迁移方式**：

```java
// androidTest 侧新增
@RunWith(AndroidJUnit4.class)
public class LiveListScrimInstrumentedTest {
    @Test
    public void leanbackLiveActivityPaintsItsDrawerFromTheThemeSlot() {
        try (ActivityScenario<LiveActivityTv> scenario = ActivityScenario.launch(LiveActivityTv.class)) {
            scenario.onActivity(activity -> {
                Drawable bg = activity.findViewById(R.id.recycler).getBackground();
                assertTrue(bg instanceof ColorDrawable);
                assertFalse(bg instanceof GradientDrawable);
            });
        }
    }
}
```

**前提**：该 Activity 能在 instrumented 环境下启动（`LiveSourceFallbackInstrumentedTest`
已经证明了直播页可以，但它可能做了额外 stub——需先读它怎么准备 `LiveConfig`）。

**验收**：单测里的对应源码断言删除 → `source_text_locks` −1；
androidTest 新增的类**不计入**该指标（指标只扫 `app/src/test/java`）。

### 类型 B：实现规范断言（**不可迁移到测试**，需 lint 规则）

**特征**：断言「代码里**不得**用某种写法」——这是**静态规范**，不是运行时行为。

**代表**：

| 测试 | 断言 |
|---|---|
| `theme/ThemeBinderFocusRingTest` | 禁止反射读私有字段；环宽必须引用 token、不得写死 1.5dp/2dp/3dp |
| `api/loader` 相关 | 必须走公开 API |
| 各类「不得出现 `GradientDrawable`」「不得写死尺寸」 | |

**为什么测试替代不了**：运行时行为完全可能正确，而写法违规（例如用反射拿到了正确的值）。
**这类应由 lint 规则承担**：

```kotlin
// 自定义 lint：禁止 app 源码里出现 GradientDrawable（除白名单）
class NoGradientDrawableDetector : Detector(), SourceCodeScanner { ... }
```

**工作量**：每条规则约 1–2 天（Detector + 测试 + 文档）。这不是「改测试」，
是**引入静态分析基建**。

### 类型 C：私有实现细节（**不可迁移，也不该迁移**）

**特征**：断言 private 字段名、switch 分支、调用顺序。

ADR-0069 第三批分类里的 41 个（private 字段 6 + 分支 12 + 实现链 6 + 其它 17）。

**为什么不该迁移**：要行为化必须先把 `private` 改 `public`——那是为测试污染 API。
**这类应该保留源码断言。** 它们是本仓库「实现契约」的记录方式。

### 类型 D：资源/本地化断言（可迁移）

**特征**：断言三语 `strings.xml` 的数组长度与顺序。

**代表**：`setting/FullscreenMenuKeyTest` 用例 1、`ui/dialog/PlaybackWebhookFieldConfigTest` 用例 2。

**迁移方式**：androidTest 里用 `Resources` + `@Config` 或 `Configuration.setLocale` 逐语言读 `getStringArray`。
或者更简单：Robolectric 的 `@Config(qualifiers = "zh-rCN")`（**已在
`RuntimeDeviceModePolicyTest` 用过 `@Config(qualifiers=...)`**，locale qualifier 同样支持）。

**验收**：每迁移一个 → `source_text_locks` −1。

## 四、可达性估算

| 类型 | 数量（估） | 迁移后 locks 下降 | 工作量 |
|---|---:|---:|---|
| A（Activity 装配） | 15–20 | −15~−20 | 每类 2–4 小时（起 Activity + stub 依赖） |
| D（资源/本地化） | 5–8 | −5~−8 | 每类 1 小时 |
| B（实现规范） | ~10 | 0（需 lint，指标不变） | 每条规则 1–2 天 |
| C（私有细节） | ~41 | 0（应保留） | 0 |

**若只做 A + D，`262 − 20 = 242`，已超过 250 的目标。**
但 A 类的每一条都要先确认 Activity 能在 instrumented 下启动——
`LiveSourceFallbackInstrumentedTest` 证明了直播页可行，其余待验。

## 五、第一步（最小可验证切片）

**只做一个**：`theme/LiveListScrimWiringTest` 用例 1/2。

1. 读 `LiveSourceFallbackInstrumentedTest` 看它怎么准备 `LiveConfig`（起直播页的前置条件）；
2. 写 `LiveListScrimInstrumentedTest`，用 `ActivityScenario.launch(LiveActivityTv.class)`，
   断言 `recycler.getBackground() instanceof ColorDrawable`；
3. 在设备/模拟器上跑通（`gradlew :app:connectedArm64_v8aDebugAndroidTest`）；
4. 删掉 `LiveListScrimWiringTest` 的用例 1/2 与其源码读取；
5. `metrics.sh` 应报 `262 → 261`（该文件仍有 3/4/5/6/7/8 六个源码用例 → **不整文件退出**）。

> ⚠️ **注意**：`LiveListScrimWiringTest` 有 7 个用例，删掉 1/2 后仍有 5 个读源码，
> **整个文件仍计入指标**。所以这一步的指标收益是 **0**。
>
> 要让它整文件退出，必须把 7 个用例**全部**迁移：
> 1/2 → androidTest，3 → `getDrawable` + `instanceof`，4/5/6 → 直接访问 public 成员，
> 7 → 渲染 `ThemePreviewView`，8 → `getStringArray`。
>
> 即：**单个文件要整体迁移才有指标收益**，这是本项工作量的真实单位。

## 六、为什么不现在做

- A 类每一条都要解决「Activity 依赖的配置/服务 stub」，`LiveSourceFallbackInstrumentedTest`
  用了 100+ 行准备代码（本地 socket server、`LiveConfig` stub）；
- instrumented test 需要**真机或模拟器**，且每次运行约 10–20 分钟；
- 20 个类 × 2–4 小时 = 40–80 小时。

本文件作为交接立项书。第一步（`LiveListScrimWiringTest` 整体迁移）建议单独排一批。

## 七、验证计划（实施时）

```
# 每迁移一个类
bash gradlew :app:connectedArm64_v8aDebugAndroidTest --tests '<新 instrumented 类>'
bash gradlew :app:testArm64_v8aDebugUnitTest --tests '<被删断言的类>'
bash scripts/arch/metrics.sh | grep source_text_locks
bash scripts/arch/guard.sh

# 每批（≤10 类）
bash scripts/arch/test-gate.sh --rerun-tasks
```

**红线**：删源码断言前，对应的行为断言必须已在 androidTest 里跑绿。
不许「先删后补」。

---

## 八、实测：`androidTest` 源集已腐坏（2026-12-03 追加）

§一 的结论是「instrumented test 设施已存在，`LiveListScrimWiringTest` 的用例 1/2
可以用 `ActivityScenario` 验证」。**本批实际执行后，这个结论需要修正。**

### 8.1 环境是通的

```
$ android_preflight
  Android SDK root : E:\Android\Sdk
  emulator         : E:\Android\Sdk\emulator\emulator.exe  (37.1.11.0)
  AVDs             : pay30 / tv34 / tv36
  ADB devices      : 0 → 启动 tv36 后
  emulator-5554    : device  product:sdk_google_atv64_x86_64
```

**TV 模拟器（Android TV API 36, x86_64）启动成功**，正适合 `LiveActivityTv`。

### 8.2 但 `androidTest` 源集编译不过

写了探针 `LiveListScrimInstrumentedTest`（`ActivityScenario.launch(LiveActivityTv.class)`
+ 断言 `recycler.getBackground() instanceof ColorDrawable`），编译时撞到**三个既有错误**：

```
DanmakuApiDialogDeviceTest.java:43: 错误: 找不到符号
    private DanmakuApiDialog fragment;
            ^
  符号:   类 DanmakuApiDialog

OriginIsolationPlaybackTest.java:431: 错误: 找不到符号
    ((VideoActivity) activity).onItemClick(flag.getEpisodes().get(0));
                              ^
  符号:   方法 onItemClick(Episode)

LiveSourceFallbackInstrumentedTest.java:58: 错误: 找不到符号
    scenario.onActivity(activity -> activity.setLive(middle));
                                            ^
  符号:   方法 setLive(Live)
```

### 8.3 这是既有问题，不是本批引入

三个文件的最后改动提交：

| 文件 | 最后改动 |
|---|---|
| `DanmakuApiDialogDeviceTest` | `3029dd0 refactor(4.6-c6): merge the flavour test source sets into test` |
| `OriginIsolationPlaybackTest` | `a442d45d refactor(deps): cut bean<->ui, setting<->ui, setting<->web` |
| `LiveSourceFallbackInstrumentedTest` | `5de82946 chore: repository snapshot` |

主代码在那之后持续演进（`DanmakuApiDialog` 被删/改名、`VideoActivity.onItemClick`
签名变了、`LiveActivityTv.setLive` 被移除），而 `androidTest` 从没被编译过——
否则这些错误早就暴露了。

**结论：`androidTest` 源集名义上存在，实际已与主代码脱节，当前不能用来承载任何验证。**

### 8.4 对 T12-16B 路线的影响

| 原计划 | 修正后 |
|---|---|
| 类型 A（Activity 装配 15–20 个）迁 androidTest | **前置工作：先修复 `androidTest` 源集**（至少让那 3 个文件编译通过，或删除/重写它们） |
| 类型 D（资源/本地化 5–8 个）迁 androidTest | 同上 |
| 类型 B（实现规范）用自定义 lint | 不受影响（lint 不依赖 androidTest） |

**修复 `androidTest` 是这条路线的前置条件**，工作量包含：

1. 确认 `DanmakuApiDialog` 是被删了还是改名了（`git log --diff-filter=D`）
2. 确认 `VideoActivity.onItemClick(Episode)` 迁到哪了
3. 确认 `LiveActivityTv.setLive(Live)` 的替代 API
4. 逐个修好或标记 `@Ignore`（但 `@Ignore` 一个坏文件不如先删——它们本来就没跑过）

### 8.5 本批交付

- ✅ 确认 TV 模拟器可启动（`tv36` → `emulator-5554`）
- ✅ 确认 `ActivityScenario` 可用（`androidx.test.core.app` 在 classpath 上）
- ❌ `androidTest` 源集编译失败（3 个既有错误，逐条附 javac 首行）
- ❌ `LiveListScrimWiringTest` 的迁移**未做**（探针文件已删除，工作树干净）

**`source_text_locks` 保持 262。** 迁移的前置条件是先修复 `androidTest` 源集。
