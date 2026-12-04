# ADR-0079：把「装上去能不能开」变成门禁 —— 派生式清单检查 + instrumented 编译门禁

- **状态**：已定稿
- **日期**：2026-12-04
- **批次**：封版 · 可靠性门禁

## Context

2026-12 出现过一次 P0：`HomeActivity`（LAUNCHER 入口）点开即崩
`ActivityNotFoundException`。根因是三个转发壳（`HomeActivity`/`LiveActivity`/
`VideoActivity`）用 `setClassName(...)` 跳到 `*Tv`/`*Phone` 真身，而六个真身
**从未注册进任何清单**。

当时四个门禁全绿：

| 门禁 | 为什么没拦住 |
|---|---|
| `assemble<Abi>Debug` | 壳类在清单里，编译不需要真身 |
| `test-gate.sh`（6,628 用例） | 全是 JVM 单测，不启动 Activity |
| `guard.sh` | 只查代码指标 |
| `badging-gate.sh` | `REQUIRED_ACTIVITIES` 是**手写数组**，四个壳在里面，六个真身不在 |

这件事的本质不是「漏了 6 行 XML」，而是**没有任何机制维持「代码里的字符串目标」
与「清单里的声明」之间的对应关系**。手写数组能补一次，补不了下一次。

同一时期还有第二个问题：`app/src/androidTest` 源集**无法编译**（三个文件引用
已不存在的 API），而没有任何门禁编译它。`test-gate.sh` 只跑 JVM 单测，
`badging-gate.sh` 只看主 APK。这个源集烂了几个月没人发现，直到真要跑设备测试。

## Decision

新增两道门禁，都**不需要设备**。

### 1. `scripts/arch/dispatch-manifest-gate.sh` —— 派生式清单检查

从源码里的**字符串派发目标**反推「必须存在于合并清单的组件」。

**扫四种形态**（含间接形态）：

| 形态 | 例子 |
|---|---|
| `setClassName` | `Intent().setClassName(context, CAST_ACTIVITY)` |
| `Class.forName` | `Class.forName("com.fongmi...ScanActivity")` |
| `new ComponentName` | `new ComponentName(pkg, "FQN")` |
| `setComponent` | `Intent().setComponent(new ComponentName(...))` |
| **常量 → 局部变量 → 派发** | `String impl = isTv() ? TV_IMPL : PHONE_IMPL;` 然后 `setClassName(this, impl)` |

最后一种**必须支持**——它正是 P0 的形态。第一版实现只查「常量直接出现在派发点」，
结果 `required = 0`、门禁空转（假绿）。补上「变量回溯」后派生集变成 14 个组件，
六个壳真身全部在列。

**判定链**：只查本包 FQN（第三方 `com.miui.*` 等不查，它们不可能在我们的清单里）；
沿 `extends` 链上溯，命中 `Activity`/`Service`/`BroadcastReceiver`/`ContentProvider`
或已知框架基类（`AppCompatActivity`/`FragmentActivity`/`MediaLibraryService`…）
即认定是组件。

**关键取舍：解析不出类型的不算失败。** 那是「派发到一个源码里不存在的类」，
编译期/运行期另有机制报错，本门禁不越界。它们列在 `unresolved` 分区供人看一眼
（当前 5 条，多为已重命名的历史类名）。

### 2. `scripts/arch/androidtest-compile-gate.sh` —— instrumented 编译门禁

跑 `assemble<Abi>DebugAndroidTest`，断言：
1. 命令成功；
2. 测试 APK 存在；
3. APK **比 androidTest 源码新**（防「编译被跳过但残留旧产物」）；
4. APK 体积正常（> 100 KB）。

**只证明源集能编译，不证明用例在设备上跑过**——脚本最后一行会把这个区别打出来。

## 双向自测（都已真实执行，不是模拟）

### `dispatch-manifest-gate --self-test`（内置三项）

```
self-test 1/3: baseline must be GREEN
  OK (14 required components all declared)
self-test 2/3: dropping HomeActivityTv must turn RED
  OK (removing HomeActivityTv produces a miss)
self-test 3/3: a nonexistent probe FQN must be reported as unresolved
  OK (probe unresolved AND not declared -> would fail if required)
SELF-TEST OK: 3/3
```

### 真实删清单验证（不是模拟删除集合）

1. 从 `app/src/main/AndroidManifest.xml` 删掉 `HomeActivityTv` 的 `<activity>` 块（9 行）；
2. `rm -rf app/build/intermediates/merged_manifest*` 后重建合并清单
   （**必须**，否则 Gradle 用缓存，合并清单不变、门禁仍绿——第一次试的时候就是这样踩坑的）；
3. 门禁输出：

```
FAIL  com.fongmi.android.tv.ui.activity.HomeActivityTv   app/src/main/java/.../HomeActivity.java:64  dispatch-var(impl <- TV_IMPL)
DISPATCH MANIFEST GATE FAILED: 1 component(s) dispatched but not declared
```

4. 恢复源清单 → 重建 → `DISPATCH MANIFEST GATE OK`，`git diff` 归零。

### 偏离记录：未使用 `ActivityScenario.launch`，改用 `PackageManager.resolveActivity`

**这一条是主动偏离指令原文的，必须显式记下来。**

指令批次 2 原文要求：「对 `HomeActivity` / `LiveActivity` / `VideoActivity` 三个壳写
`ActivityScenario.launch` 用例」，并给出备选：「若 Robolectric 不校验清单导致仍绿，
改用 `ShadowPackageManager` 显式断言组件可解析」。

**实际交付走的是第三条路**：既不是 `ActivityScenario.launch`，也不是
`ShadowPackageManager`，而是直接调 `PackageManager.resolveActivity(intent, 0)`。

**为什么不用 `ActivityScenario.launch`：**

`launch` 会真的把 Activity 拉起来，因此在 Robolectric 下要连带满足：

1. 完整 `Application` 初始化（本项目的 `App` 在 `attachBaseContext` 里做 Chaquopy、
   Node、MPV 原生库的初始化，JVM 环境没有这些 `.so`）；
2. 播放服务绑定（`PlaybackActivity` 一 `onCreate` 就要 `bindService`）；
3. 一个可用的配置源（`LiveActivity`/`VideoActivity` 都要读站点配置才能继续）。

这三样任意一条不满足，`launch` 抛出的异常都**与「清单里有没有声明」无关**——
测试会因为环境缺失而红，而不是因为 P0。那样它就抓不到 P0，反而制造噪声。

更关键的是：**`launch` 要到"已经 startActivity 之后"才可能暴露问题**，
而 P0 的失败点就在 `startActivity` 那一刻。用 `resolveActivity` 是在**同一个判据**
（组件是否可解析）上提前问，且不需要真的走完启动链路。

**为什么也不用 `ShadowPackageManager`：**

`ShadowPackageManager` 是在 Robolectric 的 `PackageManager` 上做桩，用来**伪造**
组件表。本测试要的恰好相反——要读**真实的**、从合并清单构建出来的组件表。
用 Shadow 去断言「我塞进去的组件存在」是自证，没有意义。

`resolveActivity` 读的正是 Robolectric 依据合并清单构建的真实组件表，
所以它同时满足「真实判据」和「能在 JVM 跑」。

**这条偏离是否降低了验收强度？**

没有。已做真实删清单实验（不是模拟）：

1. 从 `app/src/main/AndroidManifest.xml` 删掉 `HomeActivityTv` 的 `<activity>` 块；
2. 重建合并清单；
3. 跑测试 → `tests=3 failures=1`，失败信息精确到
   `HomeActivity -> com.fongmi.android.tv.ui.activity.HomeActivityTv`；
4. 恢复清单 → 3/3 通过。

也就是说：**它真的能抓到 P0，这正是指令要求验证的那件事。**
指令给出 `ShadowPackageManager` 备选的前提是「Robolectric 不校验清单」，
而实测表明 Robolectric **会**校验（`resolveActivity` 走的是真实组件表），
所以既不需要备选，也不需要 `launch`。

**附件：这个测试最初放错了源集**

它第一次被放在 `app/src/testLeanback/`，而单包化后该源集**已不在任何
`build.gradle` 的 `sourceSets` 里**。结果：测试根本不编译、`--tests` 过滤到 0 个类、
Gradle 报 `BUILD SUCCESSFUL`。**假绿。** 移到 `app/src/test/` 才真正跑起来。

这与 androidTest 腐坏是同一类问题：**没有门禁覆盖的源集可以静默失效**，
而且失效方式是「构建成功」，比报错更难发现。

### Robolectric 启动冒烟能抓 P0（ADR-0079 §2 的验证）

`app/src/test/java/.../ForwardingShellManifestSmokeTest.java`（3 个用例）：
用 `PackageManager.resolveActivity` 断言 6 个真身都能被解析、壳自身能解析、
真身都是 `exported="false"`。**这与系统 `startActivity` 时走的解析是同一条路径。**

同样的删清单实验下：

```
tests=3 failures=1
everyForwardingTargetResolvesToADeclaredActivity:
  这些转发目标在清单里不存在（装到设备上点开就会 ActivityNotFoundException）：
    HomeActivity -> com.fongmi.android.tv.ui.activity.HomeActivityTv
```

**结论：Robolectric 能抓到 P0，不需要退到 `ShadowPackageManager` 显式断言。**

> 一个必须记下的坑：这个测试最初放在 `app/src/testLeanback/`，而**单包化后
> 该源集已不在任何 build.gradle 的 sourceSets 里**，于是测试根本不编译、`--tests`
> 过滤到 0 个类、构建"成功"。移到 `app/src/test/` 才真正跑起来。
> 这与 androidTest 腐坏是同一类问题：**没有门禁的地方，源集可以静默失效。**

### `androidtest-compile-gate` 验证

故意删掉 `LiveListScrimInstrumentedTest` 的 `import static org.junit.Assert.assertNull;`
→ 门禁红（exit 1）；恢复 → 绿。

## Consequences

### 正向

- **新增一组壳/真身对时忘了注册清单，现在会红。** 这是本轮的核心目标。
- androidTest 源集再腐坏会立刻红，不会再烂几个月。
- 两道门禁都**不需要设备**，能进 CI 的 required check。
- `badging-gate.sh` 现在是「手写清单 + 派生清单」双重检查：
  手写的管已知关键组件（含 `SearchActivity` 这类无字符串派发的），
  派生的管「下次新加的那对」。

### 代价

- `dispatch-manifest-gate.sh` 依赖**合并清单产物**。首次跑需要先
  `gradlew :app:process<Abi>DebugMainManifest`。`badging-gate.sh` 已把这一步
  隐含在流程里（它从 APK 路径推变体名后调用）。
- 门禁是启发式的：它扫字符串，不做数据流分析。若派发目标经过两跳以上的变量
  中转（常量 → 变量 A → 字段 B → 派发），会漏检。当前的 6 个壳形态是一跳，
  已覆盖；**新增更绕的写法时需要同步扩展 `collect_targets`**。
- `[unresolved]` 分区会长期有 5 条噪声（历史类名 `ControlDialog` 等）。
  它们不算失败，但每次跑都会打印。

### 未解决

**instrumented 用例从未在设备上跑过。** 本机无设备，只能验证「能编译 + 能打包」。
有设备时必须补三条冒烟：

| # | 冒烟 | 断言什么 |
|---|---|---|
| 1 | 启动 | 冷启动到 `HomeActivityTv` 不崩；`topResumedActivity` 是 `HomeActivityTv` 而非壳 |
| 2 | 详情页 | `TmdbDetailActivity` 拉起后能显示剧集列表（依赖配置源） |
| 3 | 播放页 | `VideoActivityTv` 能进播放状态（依赖可播放媒体） |

`OriginIsolationPlaybackTest` 仍 6/6 失败，缺三样夹具：
`runtime/origin-fixture.jar`、真实 AVC HLS 的 `media-fixture/preview.mp4`、
可下载的配置源（当前地址 HTTP 404）。

## Alternatives considered

| 方案 | 否决理由 |
|---|---|
| 继续维护手写 `REQUIRED_ACTIVITIES` | 这正是 P0 的根因；补一次补不了下一次 |
| 用反射在运行期枚举组件 | 需要设备/模拟器，且 `assemble` 阶段查不出 |
| 用 Android Lint 自定义规则 | 能力更强，但要引入 lint 开发与 CI 集成，成本高于本轮的字符串扫描；且 lint 规则本身也要维护 |
| 让 Robolectric 直接 `ActivityScenario.launch` 三个壳 | 要拉起完整 `Application` + 播放服务 + 配置源，Robolectric 下不稳定；`PackageManager.resolveActivity` 走的是同一条解析路径，更窄也更可靠 |
| 把 androidTest 编译塞进 `test-gate.sh` | 会让 JVM 单测门禁依赖 Android 构建产物，职责混淆；独立脚本更好定位 |

## Rollback

- `dispatch-manifest-gate.sh` / `.py` 删除，`badging-gate.sh` 里那段派生检查删掉即可；
- `androidtest-compile-gate.sh` 删除；
- `ForwardingShellManifestSmokeTest` 删除（它是纯新增，无其他依赖）。

三道都是纯新增，不动生产代码，回滚无风险。

## 相关

- `scripts/arch/dispatch-manifest-gate.sh` / `.py`
- `scripts/arch/androidtest-compile-gate.sh`
- `scripts/arch/badging-gate.sh`（新增派生检查段）
- `app/src/test/java/com/fongmi/android/tv/ui/activity/ForwardingShellManifestSmokeTest.java`
- `docs/adr/ADR-0073-activity-impl-manifest-registration.md`（P0 的修复记录）
- `docs/refactoring/FINAL_REPORT.md`
