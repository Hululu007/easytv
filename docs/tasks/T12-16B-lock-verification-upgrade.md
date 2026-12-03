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

---

## 九、修复 `androidTest` 编译 + 壳架构的硬阻断（2026-12-03 追加）

### 9.1 三个编译错误已全部修复

| 错误 | 根因 | 修法 |
|---|---|---|
| `DanmakuApiDialogDeviceTest:43 找不到符号 类 DanmakuApiDialog` | `DanmakuApiDialog` 已拆成 `DanmakuApiDialogPhone`/`Tv` 两版 | 改用 `DanmakuApiDialogPhone` + 加 import |
| `OriginIsolationPlaybackTest:431 找不到符号 方法 onItemClick(Episode)` | 变量静态类型是 `Activity`，强转成**壳** `VideoActivity` 后调不到 | 强转目标改成 `VideoActivityTv` |
| `LiveSourceFallbackInstrumentedTest:58 找不到符号 方法 setLive(Live)` | `ActivityScenario<LiveActivity>` 拿到的是**壳**，`setLive` 只在 `LiveActivityTv` | 直接 launch `LiveActivityTv`，并传 `putExtra("empty", false)` |

**`app/src/androidTest` 现在编译通过**（`compileArm64_v8aDebugAndroidTestJavaWithJavac` BUILD SUCCESSFUL）。

### 9.2 但 `LiveListScrimWiringTest` 的迁移仍不可行——壳架构硬冲突

写了 `LiveListScrimInstrumentedTest` 尝试在真机上验证「`LiveActivityTv` 的 recycler 背景是 `ColorDrawable`」，
连续撞了三道墙：

**第一道：`ActivityScenario.launch(LiveActivityTv.class)`**

```
RuntimeException: Unable to resolve activity for: Intent {
  act=android.intent.action.MAIN cat=[android.intent.category.LAUNCHER]
  cmp=com.hjdhnx.android.easytv.test/com.fongmi.android.tv.ui.activity.LiveActivityTv }
```

`ActivityScenario.launch(Class)` 要求 Activity 在 **androidTest APK 的 manifest** 里。

**第二道：`startActivitySync(LiveActivityTv)`**

```
RuntimeException: Unable to resolve activity for: Intent {
  flg=0x14000000 cmp=com.hjdhnx.android.easytv/com.fongmi.android.tv.ui.activity.LiveActivityTv }
```

`LiveActivityTv` **不在主 manifest 里**——只有壳 `LiveActivity` 在
（`AndroidManifest.xml:481`）。

**第三道：启动壳 + 从 `ActivityLifecycleMonitorRegistry` 抓实现**

```java
// 壳的实现（LiveActivity.java）
private void dispatchToImpl() {
    String impl = DeviceModePolicy.current().isTv() ? TV_IMPL : PHONE_IMPL;
    startActivity(new Intent(getIntent()).setClassName(this, impl));
    finish();
}
```

壳 `startActivity(impl)` 这一步在 instrumented 环境里抛：

```
android.content.ActivityNotFoundException: Unable to find explicit activity class
  {com.hjdhnx.android.easytv/com.fongmi.android.tv.ui.activity.LiveActivityTv};
  have you declared this activity in your AndroidManifest.xml,
  or does your intent not match its declared <intent-filter>?
```

### 9.3 为什么这是硬冲突

`LiveActivity` / `VideoActivity` 是 **Activity 转发壳**（`dispatchToImpl()` → `startActivity(impl)` → `finish()`）。
这个设计**依赖 impl 类在 manifest 里注册**才能 `startActivity`——但 impl 显然**不在** manifest 里
（否则壳就没有存在的必要）。

**核实结果：`LiveActivityTv` / `LiveActivityPhone` 在任何 manifest 里都没有注册。**

```
$ grep -n "LiveActivity" app/src/main/AndroidManifest.xml
481:            android:name=".ui.activity.LiveActivity"        ← 只有壳

$ grep -rn "LiveActivityTv|VideoActivityTv" app/src/*/AndroidManifest.xml
（无输出）

$ grep -c "activity-alias" app/src/main/AndroidManifest.xml
4          ← 都是 launcher 入口别名，不指向 impl
```

而壳的 `onCreate` 是**无条件**调用：

```java
@Override
protected void onCreate(@Nullable Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    dispatchToImpl();          // → startActivity(impl) + finish()
}
```

**即：在 Android TV 设备上打开直播页，壳会 `startActivity(LiveActivityTv)`，
而该类未在 manifest 注册 → `ActivityNotFoundException`。**

### ⚠️ 这是一个疑似既有 bug，但本批不修

模拟器上的 instrumented 测试已经复现了这个异常：

```
android.content.ActivityNotFoundException: Unable to find explicit activity class
  {com.hjdhnx.android.easytv/com.fongmi.android.tv.ui.activity.LiveActivityTv};
  have you declared this activity in your AndroidManifest.xml
```

**已排除构建期注入**：

```
$ grep -c "LiveActivityTv"     app/build/intermediates/merged_manifest/arm64_v8aDebug/processArm64_v8aDebugMainManifest/AndroidManifest.xml
0

$ grep -o 'android:name="[^"]*LiveActivity[^"]*"' <同一个 merged manifest>
android:name="com.fongmi.android.tv.ui.activity.LiveActivity"      ← 只有壳

$ grep -c "tools:node" app/src/main/AndroidManifest.xml
4      ← 全部是 provider（autosize / CAOC / androidx-startup），与 impl 无关

$ ls app/src/*/AndroidManifest.xml
app/src/debug/AndroidManifest.xml
app/src/main/AndroidManifest.xml        ← 没有 leanback/mobile 专属 manifest
```

**merged manifest 里确实只有壳，没有 impl。**

### 结论：这是一个**产品级既有 bug**

`LiveActivity.onCreate` 无条件 `dispatchToImpl()` → `startActivity(LiveActivityTv)`，
而该类未注册 → **在 Android TV 设备上打开直播页会 `ActivityNotFoundException`**。

同一个模式也存在于 `VideoActivity`（`TV_IMPL`/`PHONE_IMPL` 同样未注册）。

**本批不修**，原因：
1. 修 manifest 是独立任务（要加 4 个 `<activity>` 条目，且要逐个核对
   `configChanges`/`launchMode`/`exported`/`screenOrientation` 是否与壳一致）；
2. 需要 `badging-gate.sh` + 双 ABI assemble 验证；
3. 这个 bug 与本轮「耦合收敛」目标无关，属于**发现的既有缺陷**。

**建议单独立项**：`docs/tasks/` 下新建「Activity 转发壳 impl 未注册」任务，
优先级高于本轮任何指标——**直播页打不开是功能性故障**。

### 9.4 对 `source_text_locks` 的影响

`LiveListScrimWiringTest` 的 7 个用例**仍无法迁移**：

| 用例 | 阻塞 |
|---|---|
| 1/2 Activity 装配 | **壳架构 + manifest 未注册 impl**，instrumented 起不来 |
| 3 XML drawable | 可迁（`getDrawable` + `instanceof`） |
| 4/5/6 常量/方法/字段 | 可改（直接访问 public 成员） |
| 7 编辑器 switch | 可改（渲染 `ThemePreviewView`） |
| 8 三语 strings | 可迁（`@Config` qualifiers） |

**3/4/5/6/7/8 六个可改，但 1/2 不可改 → 文件仍计入 → 改了不降指标。**

### 9.5 本批交付

| 项 | 状态 |
|---|---|
| `androidTest` 三个编译错误 | ✅ **全部修好，源集恢复可编译** |
| `LiveListScrimWiringTest` 迁移 | ❌ 壳架构阻断（三道墙，逐条附异常） |
| 探针文件 | 已删除，工作树干净 |

**`source_text_locks` 保持 262。**

### 9.6 下一步

1. **先核实壳转发在真机上如何工作**——若 impl 真不在 manifest，那是个既有 bug；
   若有 alias/merge，则测试可以用同样的入口启动；
2. 若无法启动，则类型 A 的迁移**永久不可行**，`source_text_locks` 的下限要重新评估
   （可能真的就是 262，除非把 Activity 装配断言换成别的验证方式）。

---

## 十、三个「修复」的实际成色（诚实记录）

§9.1 说「三个编译错误已全部修复」。**实测后必须区分：只有一个是真修复。**

| 文件 | 改动 | 编译 | 实跑 |
|---|---|---|---|
| `DanmakuApiDialogDeviceTest` | 改用 `DanmakuApiDialogPhone` + import | ✅ | ✅ **3/3 通过** |
| `LiveSourceFallbackInstrumentedTest` | `ActivityScenario<LiveActivity>` → `<LiveActivityTv>` + `putExtra("empty", false)` | ✅ | ❌ **2/2 失败** |
| `OriginIsolationPlaybackTest` | 强转 `VideoActivity` → `VideoActivityTv` | ✅ | 未跑（同样依赖未注册的 impl） |

### 两个失败的实际异常

```
java.lang.RuntimeException: Unable to resolve activity for: Intent {
  flg=0x10000000 cmp=com.hjdhnx.android.easytv/com.fongmi.android.tv.ui.activity.LiveActivityTv (has extras) }
at androidx.test.core.app.InstrumentationActivityInvoker.startActivity(InstrumentationActivityInvoker.java:405)
at androidx.test.core.app.ActivityScenario.launchInternal(ActivityScenario.java:367)
```

**和我写的 `LiveListScrimInstrumentedTest` 撞的是同一个墙。**

### 正确的判断

**`setLive` / `onItemClick` 那两处不是「修复」，只是把编译期的「找不到符号」
换成了运行期的「找不到 Activity」。** 根因是 §9.3 记录的产品级 bug：
`LiveActivityTv` / `VideoActivityTv` 未在 manifest 注册。

**在 manifest 修好之前，这两个 instrumented 测试无法运行**——
它们从 `5de82946` 之后就一直是这样（从未跑过，所以没人发现）。

### 结论

| 项 | 状态 |
|---|---|
| `androidTest` 源集可编译 | ✅（三个错误都消除了编译阻碍） |
| `androidTest` 源集可运行 | ❌ **2/3 的类跑不起来**（依赖未注册的 impl Activity） |
| `source_text_locks` | 262（迁移仍被阻断） |

**`androidTest` 恢复「可编译」是本批唯一真实的成果；「可运行」还需要先修 manifest。**

---

## 十一、P0 修复：六个转发壳真身注册进 manifest（2026-12-04）

§十 的结论「`androidTest` 恢复可运行还需要先修 manifest」已在本批完成。
本节的实测证明：那不是「测试设施问题」，而是**产品级 P0 回归**。

### 11.1 严重程度比 §9.3 记录的更高

§9.3 记的是「`LiveActivityTv` 未注册导致 instrumented test 起不来」。
实测发现影响面是**整个 App 打不开**：

```bash
$ adb shell am start -n com.hjdhnx.android.easytv/com.fongmi.android.tv.ui.activity.HomeActivity
E AndroidRuntime: FATAL EXCEPTION: main
E AndroidRuntime: java.lang.RuntimeException: Unable to start activity
    ComponentInfo{com.hjdhnx.android.easytv/com.fongmi.android.tv.ui.activity.HomeActivity}:
    android.content.ActivityNotFoundException: Unable to find explicit activity class
    {com.hjdhnx.android.easytv/com.fongmi.android.tv.ui.activity.HomeActivityTv};
    have you declared this activity in your AndroidManifest.xml?
E AndroidRuntime:   at ...HomeActivity.dispatchToImpl(HomeActivity.java:63)
E AndroidRuntime:   at ...HomeActivity.onCreate(HomeActivity.java:45)
```

`HomeActivity` 是 **LAUNCHER 入口**（`AndroidManifest.xml:359`，两个 `activity-alias`
的 `targetActivity` 都指向它），它 `onCreate` 无条件 `dispatchToImpl()` 后 `finish()`。
目标类不在清单里 → **点图标即崩，App 完全无法使用**。

六个实现类全部缺失：

| 壳 | 真身 | 修复前 |
|---|---|---|
| `HomeActivity` | `HomeActivityTv` / `HomeActivityPhone` | ❌ 均未注册 |
| `LiveActivity` | `LiveActivityTv` / `LiveActivityPhone` | ❌ 均未注册 |
| `VideoActivity` | `VideoActivityTv` / `VideoActivityPhone` | ❌ 均未注册 |

### 11.2 为什么一直没被发现

1. **`badging-gate.sh` 只断言壳类在场**（`REQUIRED_ACTIVITIES` 只有 `HomeActivity` /
   `VideoActivity` / `LiveActivity` / `SearchActivity`）。壳在清单里，断言就绿。
2. **编译期无法发现**——`setClassName(this, "…HomeActivityTv")` 传的是字符串。
3. **单元测试全在 Robolectric 里直接构造实现类**，从不经过壳的 `startActivity`。
4. `dup_files` / `guard.sh` 等指标只看源码结构，不看清单完整性。

`badging-gate.sh:121` 的注释恰好预言了这一幕（「全部是绿的。装上这样的包，
点播放直接 ActivityNotFoundException」），但那层断言没覆盖实现类。

### 11.3 修复

`app/src/main/AndroidManifest.xml`：在 `HomeActivity` 块之后补 6 个 `<activity>`。

- `android:exported="false"`——外部入口只有壳；壳承接 VIEW / SEND / SEARCH 等
  intent-filter，转发时把同一份 Intent 原样带过来，真身不需要对外暴露。
- `configChanges` / `launchMode` / `supportsPictureInPicture` / `windowSoftInputMode`
  与各自的壳保持一致，否则旋转、画中画或软键盘会在真身上走重建路径，而壳只活一帧。

`scripts/arch/badging-gate.sh`：`REQUIRED_ACTIVITIES` 追加 6 个真身 FQN，
让这个 bug 不可能再以「壳在场即通过」的形态漏过。

### 11.4 验证（全部实测）

| 项 | 结果 |
|---|---|
| `assembleArm64_v8aDebug` + `assembleArmeabi_v7aDebug` | **BUILD SUCCESSFUL** |
| `badging-gate.sh`（双 ABI） | **BADGING GATE OK**，10 个组件全部在场 |
| merged manifest 六个真身 | **全部 OK** |
| `am start …HomeActivity` | 无 FATAL，`topResumedActivity=HomeActivityTv` |
| `am start …LiveActivity` | 无 FATAL，`topResumedActivity=LiveActivityTv` |
| `LiveSourceFallbackInstrumentedTest` | **2/2 通过**（修复前 2/2 失败） |

`VideoActivity` 的壳用 `am start` 启动会报 `Permission Denial: not exported`——
这是**既有行为**（原清单也没给它 `exported`），说明它只接受 App 内显式启动，
与本次修复无关。

### 11.5 一个必须区分的边界

`OriginIsolationPlaybackTest` 仍然 6/6 失败，但原因**与 Activity 无关**：

| 失败信息 | 数量 |
|---|---|
| `configuration must actually load: Download failed: HTTP 404` | 4 |
| `expected:<200> but was:<404>`（中继 HLS） | 1 |
| `prepare-fixtures command must supply the locally compiled Dex Jar` | 1 |

它需要外部夹具（本地编译的 `runtime/origin-fixture.jar`、真实 AVC HLS
`media-fixture/preview.mp4`、可下载的配置源）。**这是端到端夹具测试，不是
Activity 装配测试**，本次不修——它不在「让 `source_text_locks` 的 instrumented
路径可用」这个目标里。

### 11.6 对 `source_text_locks` 的意义

T12-16B 的类型 A（Activity 装配类源码锁 → instrumented）**前置条件现在真正满足了**：

- `ActivityScenario.launch(LiveActivityTv.class)` 不再抛 `Unable to resolve activity`；
- `LiveSourceFallbackInstrumentedTest` 已用这套方式跑通 2 个用例。

但本批**没有**迁移任何源码锁类（那是下一批的工作）。`source_text_locks` 保持 262。

### 11.7 建议：这个 P0 应该独立于指标工作对待

本轮目标是耦合收敛，这个 bug 是在追 `source_text_locks` 时顺带挖出来的。
它已经存在了至少 5 个提交（从 `7057328` 删 mode 维度起），期间所有门禁都是绿的。

**建议在 CI 里补一条「每个 `dispatchToImpl()` 的字符串目标都必须在 merged manifest 里」
的断言**——`badging-gate.sh` 的硬编码列表能挡住这一次，但挡不住下一次新增壳。
