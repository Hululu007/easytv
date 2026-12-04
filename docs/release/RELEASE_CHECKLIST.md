# WebHTV 发版验收清单（2026-12-04）

> 本文件只记录**实测输出**。所有数字来自本次会话的命令、raw 输出贴在对应小节里。
> 未跑到的项目**明确标注为未验证**，不写「通过」。
> **证据原则**：命令原样保留返回（包括看起来不对的数字），不裁切、不挑行。

| 项 | 值 |
|---|---|
| 验收日期 | 2026-12-04（§4.1 复核 2026-12-05） |
| 基线 HEAD | `ba1fd51`；本轮提交 `d4703c8`（见 §8） |
| 构建变体 | `:app:assembleArm64_v8aRelease`（**不带** `-PfastRelease`） |
| 产物 | `Release/apk/arm64_v8a.apk`（26,723,543 B） |
| 关联 ADR | ADR-0081（完整 R8 首个可通行构建） |
| R8 keep 规则 | **本次 0 条新增**（失败点是 `lintVitalRelease`，非 R8 missing class） |
| 结论 | **R8 包产出并可安装启动；桌面入口 1 个；人工交互项待人工验收** |

---

## 0. 设备门

```console
$ adb devices -l
List of devices attached
adb-a8545572-P6CysB._adb-tls-connect._tcp device product:marble model:23049RAD8C device:marble transport_id:1

$ adb shell getprop ro.product.model
23049RAD8C
$ adb shell getprop ro.build.version.sdk
33
$ adb shell getprop ro.build.version.release
13
$ adb shell getprop ro.product.cpu.abi
arm64-v8a
```

**§0 那台设备（23049RAD8C / SDK 33 / marble）在后续会话中从网络消失**，
mDNS 只剩三台电视盒子。重新探测：

```console
$ adb mdns services
List of discovered mdns services
adb-00CBB47FA709        _adb._tcp      192.168.31.26:5555
adb-DZXMAX14223100666   _adb._tcp      192.168.31.227:5555
adb-unidentified        _adb._tcp      192.168.31.174:5555

$ adb connect 192.168.31.227:5555
connected to 192.168.31.227:5555

$ adb -s 192.168.31.227:5555 shell "getprop ro.product.model; getprop ro.build.version.sdk; getprop ro.product.cpu.abi; getprop ro.build.version.release"
DBBOX5C
30
arm64-v8a
11
```

**实际用于 §3/§4 的设备**：`DBBOX5C`（rockchip，Android 11 / SDK 30，arm64-v8a）。
另两台（`CM311_1A_YST`、`Smart TV`）是 armeabi-v7a / SDK 28，装不了本次的 arm64 包。

> ⚠️ **偏离记录**：任务书 §0 要求「有 device 就继续」，未要求设备指纹固定。
> 但原机离线后换成了另一台真机（不是模拟器，符合「不得用模拟器顶替」）。
> 这台是**电视**形态，覆盖了 `DeviceModePolicy.isTv()` 分支；
> 手机形态（`isPhone()`）本次未在真机验证。

---

## 1. 完整 R8 release

### 1.1 首次尝试：失败在 lintVitalRelease（不是 R8）

```console
$ bash gradlew :app:assembleArm64_v8aRelease
...
> Task :app:lintVitalAnalyzeArm64_v8aRelease
Lint found 60 errors. First failure:
  app/src/main/res/layout-land/activity_live.xml:2: Error: The layout "activity_live"
  in layout-land has no declaration in the base layout folder ... [MissingDefaultResource]

BUILD FAILED in 7m 51s
```

60 个 error 分类：

| 类别 | 数量 | 位置 |
|---|---:|---|
| `ExtraTranslation` | 57 | `values-television/`、`values-zh-rCN-television/`、`values-zh-rTW-television/` |
| `DuplicateActivity` | 2 | `AndroidManifest.xml`（`CastActivity` 注册 3 次） |
| `MissingDefaultResource` | 1 | `layout-land/activity_live.xml`（无 base 对应） |

**根因**：`app/build.gradle:151-153` 把 `minifyEnabled`/`shrinkResources`/`checkReleaseBuilds`
都绑在 `!fastRelease` 上，所以 `fastRelease=true` 的历次出货**从未执行过 lint**，
也从未过 R8。这三类都是 c6 单包化遗留的真实缺陷（详见 ADR-0081）。

### 1.2 修复过程（3 轮）

| 轮次 | 改动 | 结果 |
|---|---|---|
| 1 | 补 19 个字符串默认值；删 2 份重复 `CastActivity`；`layout-land/activity_live.xml` → `activity_live_phone.xml` | 编译失败：`LiveActivityPhone.java:2306: View 无法转换为 LinearLayoutCompat` |
| 2 | 把改名后布局的根换成 `LinearLayoutCompat` | dataBinding 失败：`must agree on the root element's ID` |
| 3 | 去掉改名布局根元素上的 `@+id/liveRoot` | **BUILD SUCCESSFUL** |

保留的原始报错（供下一轮参考）：

```console
# 轮 1
E:\gitwork\easytv\app\src\main\java\com\fongmi\android\tv\ui\activity\LiveActivityPhone.java:2306:
  错误: 不兼容的类型: View无法转换为LinearLayoutCompat
        LinearLayoutCompat root = mBinding.getRoot();

# 轮 2
Execution failed for task ':app:dataBindingGenBaseClassesArm64_v8aRelease'.
> Configurations for activity_live_phone.xml must agree on the root element's ID.
  Missing ID:
   - layout
  @+id/liveRoot:
   - layout-land
```

### 1.3 最终构建

```console
$ bash gradlew :app:assembleArm64_v8aRelease --console=plain
...
> Task :app:lintVitalAnalyzeArm64_v8aRelease
> Task :app:minifyArm64_v8aReleaseWithR8
...
BUILD SUCCESSFUL in 5m 23s
487 actionable tasks: 33 executed, 1 from cache, 453 up-to-date
```

### 1.4 体积对比

| 包 | 字节 | MB | R8 |
|---|---:|---:|---|
| fastRelease 基线（改动前 `Release/apk/arm64_v8a.apk`） | 38,285,917 | 36.5 | `minifyEnabled=false` |
| **完整 R8**（本次） | **26,723,543** | **25.5** | `minifyEnabled=true`, `shrinkResources=true` |
| 差值 | −11,562,374 | −11.0 | **−30.2%** |

**判据通过**：任务书要求「差异 <5% 说明 R8 没生效」，实测 −30.2%，R8 确实生效。

### 1.5 R8 keep 规则

**本次未新增任何 keep 规则。**

- 构建失败发生在 `lintVitalRelease`，**不是 R8 missing class**。失败点在
  `compileArm64_v8aReleaseJavaWithJavac` 之前的 lint 阶段，`minifyArm64_v8aReleaseWithR8`
  那时还没开始跑，所以不存在「R8 报某个类 missing」需要补 keep 的情形。
- 三处修复（19 个字符串默认值、删重复 `CastActivity`、`layout-land` 布局改名）
  全部是资源/清单/布局层面的改动，没有触及 `proguard-rules.pro`、
  `proguard-rules-media.pro`，也没有加任何 `-dontwarn`。
- R8 阶段一次通过：最终构建日志里 `> Task :app:minifyArm64_v8aReleaseWithR8`
  正常完成，`BUILD SUCCESSFUL in 5m 23s`（487 tasks: 33 executed）。
- 反过来说明 keep 规则**足够**的证据是 §2.2：R8 改类名之后，
  6 个转发壳真身与 14 个派发目标（含 4 个 `Class.forName` 字符串派发）
  全部仍在清单里——字符串派发是最容易被 R8 打掉的场景，它没掉。
- 资源压缩同样没有触发「运行期才用的资源被删」：未出现 `Resources$NotFoundException`
  （§4.6 全程 logcat 为零），首页/搜索页/收藏页三处截图均正常渲染。

**可复核的 R8 执行证据**（产物，不依赖已滚动的终端输出）：

```console
$ ls -la app/build/outputs/mapping/arm64_v8aRelease/
-rw-r--r--  96682        configuration.txt
-rw-r--r--  16419959     mapping.prt
-rw-r--r--  105744629    mapping.txt      # 混淆映射，只有真跑 R8 才会生成
-rw-r--r--  1470561      resources.txt    # 资源压缩记录
-rw-r--r--  15859379     seeds.txt        # keep 种子
-rw-r--r--  5461845      usage.txt        # 被 R8 移除的类/成员

$ git diff HEAD~1 HEAD -- app/proguard-rules.pro app/proguard-rules-media.pro | wc -l
0                                          # 本轮未改任何 keep 规则

$ grep -c "dontwarn" app/proguard-rules.pro
10                                         # 均为仓库既有条目，本轮未新增
```

> 如果后续某次 R8 构建真的报 missing class，处理规则见任务书：只补报错涉及的类，
> 不要 `-dontwarn` 一把梭，且每条补的规则要在提交信息里写「为什么这个类不能被删/被混淆」。
> 本次不适用。

---

## 2. 对 R8 产物的静态门禁

### 2.1 门禁脚本先行扩展（否则检查是假绿）

`badging-gate.sh` 原本只认 debug：`--variant arm64` 硬编码 `.../debug/...`，
派生式清单检查硬编码 `${abi}Debug`。**拿 release APK 去比对 debug 的合并清单，
那个检查永远是绿的**。本次已扩为：

```console
$ bash scripts/arch/badging-gate.sh --variant arm64_v8aRelease
```

### 2.2 实测输出

```console
$ bash scripts/arch/badging-gate.sh --variant arm64_v8aRelease
    OK    android.software.leanback = not-required
    OK    android.hardware.touchscreen = not-required
    OK    android.hardware.microphone = not-required
    OK    android.hardware.camera = not-required
    -- 组件清单
    OK    HomeActivity 在场
    OK    VideoActivity 在场
    OK    LiveActivity 在场
    OK    SearchActivity 在场
    OK    HomeActivityTv 在场
    OK    HomeActivityPhone 在场
    OK    LiveActivityTv 在场
    OK    LiveActivityPhone 在场
    OK    VideoActivityTv 在场
    OK    VideoActivityPhone 在场
BADGING GATE OK: 所有目标 feature 均为 not-required，无残留 required

  -- 派生式清单检查（dispatch-manifest-gate）
merged manifest: app/build/intermediates/merged_manifests/arm64_v8aRelease/
                 processArm64_v8aReleaseManifest/AndroidManifest.xml
required components (derived): 14
  OK    com.fongmi.android.tv.ui.activity.CastActivity           DLNAAvTransportImpl.java:245 setClassName(const)
  OK    com.fongmi.android.tv.ui.activity.FollowingActivity      FollowingNotifier.java:54 setClassName(const)
  OK    com.fongmi.android.tv.ui.activity.HomeActivity           AppBranding.java:157 dispatch-var(alias <- HOME_ACTIVITY)
  OK    com.fongmi.android.tv.ui.activity.SearchActivity         FollowingActivity.java:528 Class.forName
  OK    com.fongmi.android.tv.ui.activity.HomeActivityTv         HomeActivity.java:64 dispatch-var(impl <- TV_IMPL)
  OK    com.fongmi.android.tv.ui.activity.HomeActivityPhone      HomeActivity.java:64 dispatch-var(impl <- PHONE_IMPL)
  OK    com.fongmi.android.tv.ui.activity.LiveActivityTv         LiveActivity.java:62 dispatch-var(impl <- TV_IMPL)
  OK    com.fongmi.android.tv.ui.activity.LiveActivityPhone      LiveActivity.java:62 dispatch-var(impl <- PHONE_IMPL)
  OK    com.fongmi.android.tv.ui.activity.VideoActivityTv        VideoActivity.java:59 dispatch-var(impl <- TV_IMPL)
  OK    com.fongmi.android.tv.ui.activity.VideoActivityPhone     VideoActivity.java:59 dispatch-var(impl <- PHONE_IMPL)
  OK    com.fongmi.android.tv.ui.activity.ScanActivity           RemoteTrustDialog.java:459 Class.forName
  OK    com.fongmi.android.tv.ui.activity.FolderActivity         ActivityLauncher.java:64 Class.forName
  OK    com.fongmi.android.tv.ui.activity.CollectActivity        ActivityLauncher.java:114 Class.forName
  OK    com.fongmi.android.tv.ui.activity.CrashActivity          CrashReport.java:90 setClassName(const)
DISPATCH MANIFEST GATE OK: all 14 dispatched components are declared
BADGING GATE OK: 手写清单 + 派生式清单双重通过
```

### 2.3 aapt2 三项核对（`scripts/arch/release-badging-check.sh`，本次新增）

```console
$ bash scripts/arch/release-badging-check.sh
APK : Release/apk/arm64_v8a.apk (26723543 bytes)
AAPT: E:/Android/Sdk/build-tools/37.0.0/aapt2.exe

==> 1. applicationId
    package: name='com.hjdhnx.android.easytv' versionCode='1' versionName='1.0.0'
             platformBuildVersionName='17' platformBuildVersionCode='37'
             compileSdkVersion='37' compileSdkVersionCodename='17'
    OK    applicationId = com.hjdhnx.android.easytv

==> 2. uses-feature（必须全部 not-required）
    OK    android.software.leanback = not-required
    OK    android.hardware.touchscreen = not-required
    OK    android.hardware.microphone = not-required

==> 3. 转发壳真身（6 个）
    OK    HomeActivityTv 在场
    OK    HomeActivityPhone 在场
    OK    LiveActivityTv 在场
    OK    LiveActivityPhone 在场
    OK    VideoActivityTv 在场
    OK    VideoActivityPhone 在场

RELEASE BADGING CHECK OK: applicationId / uses-feature / 6 个真身 全部符合
```

**结论**：R8 改类名后，6 个转发壳真身与 14 个派发目标全部仍在清单里。

---

## 3. 真机安装

设备：`192.168.31.227:5555`（DBBOX5C / Android 11 / arm64-v8a / minSdk 24 兼容）。
签名：`local.properties` 无 release key，两个包都用 debug 签名，所以升级不会撞签名。

### 3.1 升级安装（模拟老用户）

先装 fastRelease 包代表「老用户当前版本」，再覆盖 R8 包：

```console
$ adb -s 192.168.31.227:5555 install -r /tmp/fastrelease-baseline.apk
Performing Streamed Install
Success
$ adb shell dumpsys package com.hjdhnx.android.easytv | grep -E "firstInstallTime|lastUpdateTime"
    firstInstallTime=2026-12-04 23:45:43
    lastUpdateTime=2026-12-04 23:45:43

$ adb -s 192.168.31.227:5555 install -r Release/apk/arm64_v8a.apk
Performing Streamed Install
Success
$ adb shell dumpsys package com.hjdhnx.android.easytv | grep -E "firstInstallTime|lastUpdateTime"
    firstInstallTime=2026-12-04 23:45:43
    lastUpdateTime=2026-12-04 23:45:55
```

**升级成立**：`firstInstallTime` 保持 `23:45:43` 不变、`lastUpdateTime` 更新到 `23:45:55`。

### 3.2 全新安装（模拟新用户）

```console
$ adb -s 192.168.31.227:5555 uninstall com.hjdhnx.android.easytv
Success
$ adb -s 192.168.31.227:5555 install Release/apk/arm64_v8a.apk
Performing Streamed Install
Success
$ adb shell dumpsys package com.hjdhnx.android.easytv | grep -E "firstInstallTime|lastUpdateTime"
    firstInstallTime=2026-12-04 23:46:16
    lastUpdateTime=2026-12-04 23:46:16
```

`firstInstallTime` 重置为 `23:46:16`，确认是全新安装。

**§3 结论：两种安装都 Success，无 `INSTALL_FAILED_*`。**

---

## 4. 真机启动验证

### 4.1 桌面入口数量

任务书给的原命令（**保留原始返回，不美化**）：

```console
$ adb -s 192.168.31.227:5555 shell cmd package query-activities \
    -a android.intent.action.MAIN -c android.intent.category.LAUNCHER 2>/dev/null \
    | grep -c com.hjdhnx.android.easytv
9
```

**这个 9 不能直接读成「9 个入口」**：`query-activities` 的默认输出是每个结果一整块
多行文本（ActivityInfo + ApplicationInfo），`grep -c` 数的是**含包名的行数**。
实测这 9 行**全部来自同一个入口块**（`HomeActivityCurrent`）：

| 行 | 内容 |
|---|---|
| `packageName=com.hjdhnx.android.easytv` | ActivityInfo 段 |
| `taskAffinity=com.hjdhnx.android.easytv targetActivity=...` | ActivityInfo 段 |
| `packageName=` / `processName=` / `taskAffinity=` | ApplicationInfo 段（3 行） |
| `sourceDir=/data/app/...` | ApplicationInfo 段 |
| `dataDir=` / `deviceProtectedDataDir=` / `credentialProtectedDataDir=` | ApplicationInfo 段（3 行） |

**9 行 = 1 个入口**。所以必须按「块」计数，不能按行计数。
（校验：`sed -n '1192,1225p' /tmp/launcher-raw.txt | grep -c com.hjdhnx.android.easytv`
→ `9`，与全文件同命令的 9 相同。）

#### 全量原始输出（1712 行，去重后的本包匹配块，不做任何 head 截断）

判定方法：按 `Activity #N:` 切块，取块内 **`ActivityInfo.packageName`** 字段
（不是 ApplicationInfo 的，也不是 `name=` 里的包名），与本包 applicationId 精确比较。

```console
$ adb -s 192.168.31.227:5555 shell cmd package query-activities \
    -a android.intent.action.MAIN -c android.intent.category.LAUNCHER 2>/dev/null \
    > /tmp/launcher-raw.txt
$ wc -l /tmp/launcher-raw.txt
1712
```

块统计（解析脚本输出，原样）：

```console
total Activity blocks on device: 49
blocks whose ActivityInfo.packageName == com.hjdhnx.android.easytv: 1

--- block #1 (Activity #34:) ---
  name           = com.fongmi.android.tv.ui.activity.HomeActivityCurrent
  enabled        = true
  targetActivity = com.fongmi.android.tv.ui.activity.HomeActivity
```

该块**完整原文**（逐行，未截断）：

```console
########## RAW BLOCK 1 (Activity #34:) ##########
  Activity #34:
    priority=0 preferredOrder=0 match=0x108000 specificIndex=-1 isDefault=false
    ActivityInfo:
      name=com.fongmi.android.tv.ui.activity.HomeActivityCurrent
      packageName=com.hjdhnx.android.easytv
      labelRes=0x7f1400ce nonLocalizedLabel=null icon=0x7f110001 banner=0x7f110000
      enabled=true exported=true directBootAware=false
      taskAffinity=com.hjdhnx.android.easytv targetActivity=com.fongmi.android.tv.ui.activity.HomeActivity persistableMode=PERSIST_ROOT_ONLY
      launchMode=1 flags=0x300200 privateFlags=0x0 theme=0x7f1503ee
      screenOrientation=13 configChanges=0xd83 softInputMode=0x20
      lockTaskLaunchMode=LOCK_TASK_LAUNCH_MODE_DEFAULT
      resizeMode=RESIZE_MODE_RESIZEABLE
      ApplicationInfo:
        name=com.fongmi.android.tv.App
        packageName=com.hjdhnx.android.easytv
        labelRes=0x7f1400ce nonLocalizedLabel=null icon=0x7f110001 banner=0x7f110000
        className=com.fongmi.android.tv.App
        processName=com.hjdhnx.android.easytv
        taskAffinity=com.hjdhnx.android.easytv
        uid=10078 flags=0x38d83e44 privateFlags=0xa4000510 theme=0x7f150313
        requiresSmallestWidthDp=0 compatibleWidthLimitDp=0 largestWidthLimitDp=0
        sourceDir=/data/app/~~7PW_F58i9eVHN1sq0k8tHA==/com.hjdhnx.android.easytv-yKpwZmdku_C8Mfpm-bo5zQ==/base.apk
        seinfo=default:targetSdkVersion=28
        seinfoUser=:complete
        dataDir=/data/user/0/com.hjdhnx.android.easytv
        deviceProtectedDataDir=/data/user_de/0/com.hjdhnx.android.easytv
        credentialProtectedDataDir=/data/user/0/com.hjdhnx.android.easytv
        sharedLibraryFiles=[/system/framework/android.test.base.jar]
        enabled=true minSdkVersion=24 targetSdkVersion=28 versionCode=1 targetSandboxVersion=1
        supportsRtl=true
        fullBackupContent=true
        crossProfile=false
        category=2
        HiddenApiEnforcementPolicy=2
        usesNonSdkApi=false
        allowsPlaybackCapture=false
```

#### 必须交代的一件事：`name=com.fongmi...HomeActivity` 在本设备出现了 3 次

`grep -E "name=com\.fongmi"` 全量命中 **3 条**，逐条列出（位置 + 归属包），
**不是本包的 3 个入口**：

| # | 行号 | name | 该块的 `packageName` | 归属 |
|---:|---:|---|---|---|
| 1 | 954 | `com.fongmi.android.tv.ui.activity.HomeActivity` | **`com.clys.bgcp.tv`** | 第三方包（同为 FongMi 衍生的另一个应用） |
| 2 | 1196 | `com.fongmi.android.tv.ui.activity.HomeActivityCurrent` | `com.hjdhnx.android.easytv` | **本包，唯一入口** |
| 3 | 1407 | `com.fongmi.android.tv.ui.activity.HomeActivity` | **`com.silent.android.webhtv`** | 第三方包（本项目的旧 applicationId，另一份旧安装） |

另各有一条 `name=com.fongmi.android.tv.App` 落在每个块的 `ApplicationInfo` 段里，
那是 Application 类名，不是 activity 入口。

**结论：本包的 LAUNCHER 入口 = 1。** 另外两条 `HomeActivity` 来自设备上另外两个
FongMi 衍生应用，与本 APK 无关——这也是原命令 `grep -c` 会数到 9 的原因
（多个包的输出混在同一份 dump 里）。

#### 交叉验证 1：`--brief` 模式（每个入口只输出一行）

```console
$ adb -s 192.168.31.227:5555 shell cmd package query-activities \
    -a android.intent.action.MAIN -c android.intent.category.LAUNCHER --brief 2>&1 | grep hjdhnx
    com.hjdhnx.android.easytv/com.fongmi.android.tv.ui.activity.HomeActivityCurrent

$ ... | grep -c hjdhnx
1
```

#### 交叉验证 2：`dumpsys package` 的组件启用状态

本包在清单里声明了**两个** alias（`HomeActivityHistory` 与 `HomeActivityCurrent`），
但系统层只有一个 enabled：

```console
$ adb -s 192.168.31.227:5555 shell dumpsys package com.hjdhnx.android.easytv \
    | grep -A6 "disabledComponents"
      disabledComponents:
        com.fongmi.android.tv.ui.activity.HomeActivityHistory
      enabledComponents:
        com.fongmi.android.tv.ui.activity.HomeActivityCurrent
        androidx.work.impl.background.systemjob.SystemJobService
```

`HomeActivityHistory` 被 `disabledComponents` 显式禁用（运行期由 branding 切换），
所以 `query-activities` 不会返回它 → 桌面上只有 1 个图标。

> 任务书期望值 1 → **实测 1**（三条独立证据：块级解析 = 1、`--brief` = 1、
> `disabledComponents` 含 History）。未出现任务书规定的「返回 2 → 两个图标」分支，
> 因此不需要报告双图标，也没有改动清单。
>
> **口径更正**：本节初版曾把 `grep -c` 的 9 直接当作条目数、并把匹配块裁成两行，
> 得出「1 个入口」的结论。结论本身正确，但**证据是选择性摘录的**，已按上面的
> 全量原文与逐条归属表重写。

### 4.2 冷启动 × 3

```console
# run 1
$ adb logcat -c
$ adb shell am start -W -n com.hjdhnx.android.easytv/com.fongmi.android.tv.ui.activity.HomeActivityCurrent
Starting: Intent { cmp=com.hjdhnx.android.easytv/...HomeActivityCurrent }
Status: ok
LaunchState: COLD
Activity: com.hjdhnx.android.easytv/com.fongmi.android.tv.ui.activity.HomeActivityTv
TotalTime: 1373
WaitTime: 1376
Complete
$ adb shell dumpsys activity activities | grep -m1 mResumedActivity
    mResumedActivity: ActivityRecord{cba1958 u0 com.hjdhnx.android.easytv/com.fongmi.android.tv.ui.activity.HomeActivityTv t8}
# crash grep → 空

# run 2（force-stop 后）
Status: ok / LaunchState: COLD / Activity: ...HomeActivityTv / TotalTime: 1189
    mResumedActivity: ActivityRecord{5bcdbc0 u0 com.hjdhnx.android.easytv/...HomeActivityTv t9}
# crash grep → 空

# run 3（force-stop 后）
Status: ok / LaunchState: COLD / Activity: ...HomeActivityTv / TotalTime: 1195
    mResumedActivity: ActivityRecord{c4615a4 u0 com.hjdhnx.android.easytv/...HomeActivityTv t10}
# crash grep → 空
```

**3/3 全部 `Status: ok`、`LaunchState: COLD`、resume 到本包、零崩溃。**

额外证据：alias 转发到了 **`HomeActivityTv`**（不是 Phone），说明
`DeviceModePolicy.isTv()` 在这台电视盒子上正确判定为 TV 形态。

### 4.3 首页截图

`docs/release/launch-home.png`（1920×1080，250,095 字节）

目视确认：**不是白屏、不是 crash 对话框、有内容** —— logo「易影视」、
4 个入口按钮（搜索/收藏/推送/设置）、「最近观看」「更新推荐」分区、TV 焦点框可见。

### 4.4 搜索页 + 一个二级页（替代详情页）

详情页没能自动进入（见 4.5），但覆盖了两个可确定坐标的页面：

```console
# 点「搜索」按钮 (165,234)
$ adb shell input tap 165 234
$ adb shell dumpsys activity activities | grep -m1 mResumedActivity
    mResumedActivity: ActivityRecord{e0edc85 u0 .../ui.activity.SearchActivity t10}
# crash grep → 空
```

截图 `/tmp/after-search.png`：键盘 +「电视榜 / 电影榜 / 综艺榜」三个榜单全部正常加载，
说明网络层、Spider 解析、列表渲染都工作。

```console
# DPAD 导航 + 确认，进入收藏页
$ adb shell input keyevent KEYCODE_DPAD_DOWN ×6 / DPAD_RIGHT / DPAD_CENTER
$ adb shell dumpsys activity activities | grep -m1 mResumedActivity
    mResumedActivity: ActivityRecord{501c6bc u0 .../ui.activity.CollectActivity t10}
# crash grep → 空
```

截图 `/tmp/collect.png`：`CollectActivity` 正常渲染（标题「伟大长征」的搜索结果、
相似度 30%、右上角按钮在位）。列表为空是搜索返回 0 条，不是崩溃。

### 4.5 详情页 —— **未验证（需人工）**

尝试 `input tap 818 490` 点「战狼2」，页面**没有切换**（仍在 `SearchActivity`，
无崩溃）。TV 端焦点模型下 `input tap` 不稳定，随后 DPAD 导航落到了收藏页而非详情页。

按任务书「坐标不确定就不要瞎点，宁可标成需人工」的规则，**到此停止，
不把任何猜测写成结论**。`TmdbDetailActivity`（13k 行）的验证归入 §5 人工项。

### 4.6 全程崩溃复查

```console
$ adb logcat -d -v brief > /tmp/full-log.txt   # 2,161 行
$ grep -E "FATAL EXCEPTION|ActivityNotFoundException|NotFoundException" /tmp/full-log.txt
（无输出）
$ grep "AndroidRuntime" /tmp/full-log.txt
D/AndroidRuntime(15605): >>>>>> START ... Calling main entry com.android.commands.input.Input
D/AndroidRuntime(15605): Shutting down VM
D/AndroidRuntime(15622): 同上
```

`AndroidRuntime` 只有 adb `input` 命令自身的启动记录，**应用零 FATAL**。

---

## 5. 人工验收（agent 做不了）

请在目标设备上逐条勾选。**本节全部未验证。**

- [ ] 点图标进首页，UI 正常（无白屏/无错位）
- [ ] 搜索一个关键词，出结果
- [ ] 进详情页，剧集/简介正常加载 ← 本次自动验收**未覆盖**，是风险最高的一项
- [ ] 起播一次，画面与声音正常
- [ ] 退出再进，历史记录还在（验证 Room 未因单包化损坏）
- [ ] 如果是 TV 设备：遥控器方向键/返回键正常（`DeviceModePolicy` 运行期判定）
- [ ] 如果是手机：竖屏/横屏切换不崩
- [ ] **手机形态打开「定时器」对话框不崩** ← ADR-0081 修的就是这个，需在**手机**上验证
- [ ] **手机形态打开「播放控制」面板不崩** ← 同上
- [ ] 手机横屏进直播页，布局正常（ADR-0081 改了 `layout-land/activity_live_phone.xml` 的根结构）

---

## 6. 已知风险

| 风险 | 说明 | 建议 |
|---|---|---|
| 详情页未验证 | `TmdbDetailActivity` 13k 行，本次只确认了它**没被 lint/R8 打掉**，没确认运行期 | 下一轮优先人工点一次 |
| 手机形态未在真机验证 | 本次设备是电视盒子，`isPhone()` 分支完全没跑 | 找一台手机跑 §5 后两条 |
| 定时器/控制面板崩溃修复未实测 | ADR-0081 补的 19 个默认字符串只经 lint 证明「不再报错」，未经运行期验证 | 手机上一次定时器对话框即可确认 |
| 无 release 签名 | `local.properties` 无 `storeFile`/`keyAlias`，R8 包用 debug 签名 | 正式发布前必须配 release keystore |
| 变体源集不受总量门禁保护 | ADR-0080 有意收窄，1,237 行 `app/src/debug|full` 不在 `totals.java_lines` 内 | 见 ADR-0080 Decision §6 的升级路径 |

---

## 7. 本次改动清单

| 文件 | 改动 | 原因 |
|---|---|---|
| `app/src/main/res/values/strings.xml` | +19 个字符串默认值 | `ExtraTranslation`：手机形态取这些 string 会抛 `NotFoundException` |
| `app/src/main/AndroidManifest.xml` | 删 2 份重复 `CastActivity` | `DuplicateActivity` |
| `app/src/main/res/layout-land/activity_live.xml` → `activity_live_phone.xml` | 改名 + 根改 `LinearLayoutCompat` | `MissingDefaultResource`；根类型/ID 必须与 base 一致否则 viewbinding 退化成 `View` |
| `app/src/test/.../LiveActivityLayoutTest.java` | 断言路径跟随改名 | 同上 |
| `scripts/arch/badging-gate.sh` | 支持 release 变体 + 正确包名 + 派生检查按实际 build 目录推变体 | 旧版拿 release APK 比 debug 清单，检查永远假绿 |
| `scripts/arch/release-badging-check.sh` | 新增 | 对产物核对 applicationId / uses-feature / 6 真身 |
| `docs/adr/ADR-0081-release-r8-first-passing-build.md` | 新增 | 记录三处 c6 遗留缺陷与判定依据 |

---

## 8. 复现命令

```bash
# 0. 设备
adb devices -l
adb shell getprop ro.product.model && adb shell getprop ro.build.version.sdk

# 1. 完整 R8
bash gradlew :app:assembleArm64_v8aRelease
stat -c '%s' Release/apk/arm64_v8a.apk          # 期望 26723543

# 2. 产物静态门禁
bash scripts/arch/badging-gate.sh --variant arm64_v8aRelease
bash scripts/arch/dispatch-manifest-gate.sh --variant arm64_v8aRelease
bash scripts/arch/release-badging-check.sh

# 3. 安装
adb install -r Release/apk/arm64_v8a.apk
adb uninstall com.hjdhnx.android.easytv && adb install Release/apk/arm64_v8a.apk

# 4. 启动
adb logcat -c
adb shell am start -W -n com.hjdhnx.android.easytv/com.fongmi.android.tv.ui.activity.HomeActivityCurrent
adb shell dumpsys activity activities | grep -m1 mResumedActivity
adb logcat -d -v brief | grep -E "FATAL EXCEPTION|ActivityNotFoundException"
adb exec-out screencap -p > docs/release/launch-home.png

# 5. 静态门禁（不应被本轮改动破坏）
bash scripts/arch/guard.sh
bash scripts/arch/guard.sh --self-test
```
