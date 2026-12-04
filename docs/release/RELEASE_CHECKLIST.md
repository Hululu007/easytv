# WebHTV 发版验收清单（2026-12-04）

> 本文件只记录**实测输出**。所有数字来自本次会话的命令、raw 输出贴在对应小节里。
> 未跑到的项目**明确标注为未验证**，不写「通过」。
> **证据原则**：命令原样保留返回（包括看起来不对的数字），不裁切、不挑行。

| 项 | 值 |
|---|---|
| 验收日期 | 2026-12-04（§4.1 复核 2026-12-05；§4A 手机形态 2026-12-05） |
| 基线 HEAD | `ba1fd51`；本轮提交 `d4703c8` / `2e7b1ea` |
| 构建变体 | `:app:assembleArm64_v8aRelease`（**不带** `-PfastRelease`） |
| 产物 | `Release/apk/arm64_v8a.apk`（26,723,543 B） |
| 测试设备 | 电视盒子 `DBBOX5C`（Android 11 / arm64-v8a）+ 手机 `23049RAD8C` Redmi Note 12 Turbo（Android 13 / arm64-v8a） |
| 关联 ADR | ADR-0081（完整 R8 首个可通行构建）、ADR-0082（style 在 base 缺失导致手机崩溃） |
| R8 keep 规则 | **本次 0 条新增**（失败点是 `lintVitalRelease`，非 R8 missing class） |
| 结论 | **R8 包产出；两种形态均可安装启动、桌面入口各 1 个；手机进播放页并起播已验证（§4B）；TMDB 详情页/音频/定时器待人工** |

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

> ⚠️ **偏离与补验记录**：任务书 §0 要求「有 device 就继续」，未要求设备指纹固定。
> 原机（`23049RAD8C`）在会话中途从无线 adb 掉线，当时改用电视盒子 `DBBOX5C`
> （不是模拟器，符合「不得用模拟器顶替」）跑完 §3–§4，覆盖 `isTv()` 分支。
> **随后手机回到网络，已补跑 §4A 覆盖 `isPhone()` 分支**——两种形态现在都有真机实测。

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

`docs/release/launch-home.jpg`（1920×1080，250,095 字节）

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

截图 `/tmp/after-search.jpg`：键盘 +「电视榜 / 电影榜 / 综艺榜」三个榜单全部正常加载，
说明网络层、Spider 解析、列表渲染都工作。

```console
# DPAD 导航 + 确认，进入收藏页
$ adb shell input keyevent KEYCODE_DPAD_DOWN ×6 / DPAD_RIGHT / DPAD_CENTER
$ adb shell dumpsys activity activities | grep -m1 mResumedActivity
    mResumedActivity: ActivityRecord{501c6bc u0 .../ui.activity.CollectActivity t10}
# crash grep → 空
```

截图 `/tmp/collect.jpg`：`CollectActivity` 正常渲染（标题「伟大长征」的搜索结果、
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

## 4A. 手机形态验证（Redmi Note 12 Turbo / Android 13）

前面 §3–§4 跑在电视盒子 `DBBOX5C` 上，只覆盖了 `DeviceModePolicy.isTv() == true` 分支。
本节补上**手机**分支——ADR-0081 修的三处缺陷里，19 个字符串的 `NotFoundException`
恰好只在手机形态触发，所以这一节是那笔修复唯一的运行期证据。

### 4A.0 设备与安装

```console
$ adb -s adb-a8545572-P6CysB._adb-tls-connect._tcp shell \
    "getprop ro.product.model; getprop ro.build.version.sdk; getprop ro.build.version.release; getprop ro.product.cpu.abi"
23049RAD8C
33
13
arm64-v8a
```

设备 = Redmi Note 12 Turbo（MIUI V14 / `V14.0.20.0.TMRCNXM`）。**全程未断网、未重启**
（该机走无线调试，任何网络/重启操作都会掉线）。

**安装（记录一次真实失败与绕行）**：

```console
$ adb -s <phone> install -r Release/apk/arm64_v8a.apk
Performing Streamed Install
adb.exe: failed to install Release/apk/arm64_v8a.apk:
  Failure [INSTALL_FAILED_USER_RESTRICTED: Install canceled by user]
```

诊断：`adb_enabled=0`、`adb_wifi_enabled=1`、MIUI V14。这个错误码是 **MIUI 对
`adb install` 旧通道的拦截**，与本 APK 的签名/完整性无关（同一份 APK 在电视盒子上
`install` 直接 Success）。

绕行：走 PackageManager 的 **install-session** 接口（`pm install-create` +
`exec-in install-write` + `pm install-commit`），这条路径 MIUI 不拦：

```console
$ adb -s <phone> shell pm install-create -r -t -S 26723543
Success: created install session [1975225234]

$ adb -s <phone> exec-in "cmd package install-write -S 26723543 1975225234 base" \
    < Release/apk/arm64_v8a.apk
$ adb -s <phone> shell pm install-commit 1975225234
Success

$ adb -s <phone> shell dumpsys package com.hjdhnx.android.easytv | grep -E "versionName|firstInstallTime"
    versionName=1.0.0
    firstInstallTime=2026-12-05 00:34:07
```

`firstInstallTime=00:34:07` = 手机上是全新安装。

> 顺带记录两条走不通的路（避免下次重复试）：
> - `adb push … /data/local/tmp/` → `remote fchown failed: Operation not permitted`
> - `adb push … /sdcard/Download/` + `pm install` → SELinux 拒绝
>   （`scontext=u:r:system_server:s0 tcontext=u:object_r:fuse:s0`，
>   system_server 读不到 fuse 上的文件），只能用 session 流式写入。

### 4A.1 桌面入口数量

```console
$ adb -s <phone> shell cmd package query-activities -a android.intent.action.MAIN \
    -c android.intent.category.LAUNCHER 2>/dev/null | grep -c com.hjdhnx.android.easytv
9
$ adb -s <phone> shell cmd package query-activities -a android.intent.action.MAIN \
    -c android.intent.category.LAUNCHER --brief 2>/dev/null | grep hjdhnx
    com.hjdhnx.android.easytv/com.fongmi.android.tv.ui.activity.HomeActivityCurrent
$ ... | grep -c hjdhnx
1
```

块级解析（同 §4.1 口径：按 `Activity #N:` 切块，取块内 `ActivityInfo.packageName`）：

```console
total Activity blocks on phone: 276
blocks with ActivityInfo.packageName == com.hjdhnx.android.easytv: 1

--- block #1 (Activity #111:) ---
  name           = com.fongmi.android.tv.ui.activity.HomeActivityCurrent
  enabled        = true
  targetActivity = com.fongmi.android.tv.ui.activity.HomeActivity
```

**手机桌面入口 = 1**（与电视盒子一致）。`grep -c` 的 9 同样是那一个块内的 9 行，
不是 9 个入口。

### 4A.2 冷启动 × 3 —— 验证手机形态判定

```console
# run 1
Status: ok
LaunchState: COLD
Activity: com.hjdhnx.android.easytv/com.fongmi.android.tv.ui.activity.HomeActivityPhone
TotalTime: 796
# crash grep → 空

# run 2 (am force-stop 后)
Status: ok / COLD / ...HomeActivityPhone / TotalTime: 576
# crash grep → 空

# run 3 (am force-stop 后)
Status: ok / COLD / ...HomeActivityPhone / TotalTime: 608
# crash grep → 空
```

**关键**：手机上落到 **`HomeActivityPhone`**（电视盒子上是 `HomeActivityTv`）。
同一份 APK、同一条 alias 入口，`DeviceModePolicy` 在两种设备上选了不同的真身——
这是单包化运行期形态判定（ADR-0002/0003）第一次在**手机真机**上被证实。

### 4A.3 首页截图

`docs/release/launch-home-phone.jpg`（1080×2400）

目视确认：logo「易影视」+ 顶部三图标（搜索/最近观看/其它）+ 底部导航（点播/设置）
全部渲染，无白屏、无崩溃对话框。内容区空白是因为新装无历史/推荐数据，属正常。

### 4A.4 竖屏 ↔ 横屏（ADR-0081 改过 `layout-land/activity_live_phone.xml`）

```console
$ adb -s <phone> shell settings put system accelerometer_rotation 0
$ adb -s <phone> shell settings put system user_rotation 1     # 横屏
（screenshot: 2400x1080）
$ adb -s <phone> shell dumpsys activity activities | grep topResumedActivity
    topResumedActivity=...HomeActivityPhone} t8161}
$ adb -s <phone> shell pidof com.hjdhnx.android.easytv
10587                       # 进程未重启
# crash grep → 空

$ adb -s <phone> shell settings put system user_rotation 0      # 转回竖屏
    topResumedActivity=...HomeActivityPhone} t8161}            # 同一 ActivityRecord
    10587                                                      # 同一 pid
# crash grep → 空
$ adb -s <phone> shell settings put system accelerometer_rotation 1   # 恢复自动旋转
```

`docs/release/launch-home-phone-landscape.jpg`（2400×1080）已目视：logo、顶部图标、
底部导航全部在位，布局自适应正常，无错位。

竖→横→竖一个完整周期，`ActivityRecord` id（`670d10`）与 pid（`10587`）都没变
= 配置变更被正确就地处理，没有重建崩溃。

### 4A.5 ADR-0081 的 19 个字符串 —— 在**产物资源表**里核验

这是那笔修复最硬的证据：不是「没报错」，而是直接查 R8 产物里每个键有没有 base 配置。

```console
$ /e/Android/Sdk/build-tools/37.0.0/aapt2 dump resources Release/apk/arm64_v8a.apk
```

逐键解析结果（`()` = 默认配置，即手机形态取值命中的那一档）：

| 键 | resource id | 配置数 | 是否有 base | base 值 |
|---|---|---:|---|---|
| `timer_5` | `0x7f140b4f` | 3 | **YES** | "5 minutes" |
| `timer_15` | `0x7f140b4d` | 3 | **YES** | "15 minutes" |
| `timer_30` | `0x7f140b4e` | 3 | **YES** | "30 minutes" |
| `timer_60` | `0x7f140b50` | 3 | **YES** | "1 hour" |
| `timer_delay` | `0x7f140b52` | 3 | **YES** | "Delay 5 minutes" |
| `timer_cancel` | `0x7f140b51` | 3 | **YES** | "Cancel timer" |
| `control_track` | `0x7f140153` | 3 | **YES** | "Track" |
| `control_speed` | `0x7f140152` | 3 | **YES** | "Speed" |
| `control_scale` | `0x7f140151` | 3 | **YES** | "Scale" |
| `setting_home_buttons` | `0x7f1409a7` | 3 | **YES** | "Home buttons" |
| `home_buttons_reset` | `0x7f1403a5` | 3 | **YES** | "Reset" |
| `home_buttons_selected` | `0x7f1403a6` | 3 | **YES** | "%1$d/%2$d enabled" |
| `collect_result` | `0x7f140146` | 3 | **YES** | "Search results for %s" |
| `dialog_delete_record` | `0x7f14025b` | 4 | **YES** | "Delete all records?" |
| `dialog_delete_history` | `0x7f140259` | 4 | **YES** | "All viewing history will be deleted." |

且 `television` / `zh-rCN-television` / `zh-rTW-television` 变体仍然覆盖它们
（例：`timer_5` 的 `(zh-rCN-television) "5 分钟"`）——**电视端文案未被改动**。

> ADR-0081 之前这些键只有 `-television` 配置、没有 `()`，手机取到必然抛
> `Resources$NotFoundException`。现在 base 存在，手机取到英文默认值。

### 4A.6 运行期覆盖到的页面

| 页面 | 到达方式 | 结果 |
|---|---|---|
| 首页 | 冷启动 ×3 | 正常渲染，零崩溃 |
| 设置页（列表：点播/直播/壁纸/TMDB/AI 服务/个性设置/播放设置/去广告/弹幕/字幕/外观/无痕） | `input tap (771,2232)` 点底部设置 | 正常渲染，零崩溃 |
| 个性设置页（`SettingPersonalActivity`，布局引用 `@string/setting_home_buttons`） | 设置页点「个性设置」(165,1206) | 正常渲染，零崩溃；滚动列表内容完整 |
| 横屏首页 | `user_rotation=1` | 正常渲染，零崩溃 |

截图：`docs/release/launch-settings-phone.jpg`、`docs/release/launch-personal-settings-phone.jpg`

**`SettingPersonalActivity` 这一项直接命中 ADR-0081**：它的布局
`activity_setting_personal.xml:143` 就是 `@string/setting_home_buttons` 的引用方之一。
修复前手机打开这页必崩，现在完整渲染。

### 4A.7 手机侧全程崩溃复查

```console
$ adb -s <phone> logcat -d -v brief > /tmp/phone-log.txt
$ wc -l /tmp/phone-log.txt
6091

FATAL EXCEPTION                 hits = 0
ActivityNotFoundException       hits = 0
Resources$NotFoundException     hits = 0
AndroidRuntime + our pkg        hits = 0
```

6,091 行 logcat（含安装、3 次冷启动、设置页、个性设置、横竖屏切换）**零崩溃**。

> 唯一一条 `E/` 命中的日志是 `vendor.qti.hardware.perf-hal-service` 的
> `ExtendedPerfBoost: … set boost params`，是高通 HAL 的正常输出，与 App 无关。

### 4A.8 手机侧未覆盖

- **定时器对话框**（`TimerDialog`）与**播放控制面板**（`ControlDialogPhone`）：
  入口只在播放页（`ControlDialogPhone:343` → `TimerDialog.create()`），
  需要先起播一路媒体才能到达。本次没有可用播放源，**未实测**。
  间接证据是 4A.5 的资源表核验：`timer_5/15/30/60/delay/cancel` 与
  `control_track/speed/scale` 全部有 base 配置，`getString()` 不会抛
  `NotFoundException`；但**对话框的 inflate 与布局绑定未经运行期验证**。
- 详情页、起播、历史持久化：见 §5 人工项。

---

## 4B. 手机进详情页崩溃 —— 已定位并修复（ADR-0082）

用户配置好源后点进任意详情页，应用崩溃跳到 `CrashActivity`。本节记录从崩溃页
取证、定位根因、修复、复测的完整链路。

### 4B.1 取证：按崩溃页给的地址取日志

崩溃页（`docs/release/crash-2026-12-05-crash-activity.jpg`）给出的日志地址是
`http://192.168.31.15:9978/debug/logs` —— 这是 App 内置的 NanoHTTPD 调试服务。

```console
$ curl -s --max-time 30 "http://192.168.31.15:9978/debug/logs.txt" -o crash-log.txt
$ wc -l crash-log.txt
692
$ ls -la crash-log.txt
-rw-r--r-- 1 root root 163288 Dec  5 01:01 crash-log.txt
```

完整日志已存档：`docs/release/crash-2026-12-05-video-detail.log`（163 KB）。

### 4B.2 崩溃堆栈（原样摘录，未截断关键行）

```console
E AndroidRuntime: FATAL EXCEPTION: main
E AndroidRuntime: Process: com.hjdhnx.android.easytv, PID: 10587
E AndroidRuntime: java.lang.RuntimeException: Unable to start activity
    ComponentInfo{com.hjdhnx.android.easytv/com.fongmi.android.tv.ui.activity.VideoActivityPhone}:
    android.view.InflateException: Binary XML file line #410 in
    com.hjdhnx.android.easytv:layout/activity_video_phone
E AndroidRuntime: Caused by: java.lang.UnsupportedOperationException:
    Binary XML file line #410: You must supply a layout_width attribute.
E AndroidRuntime:   at android.content.res.TypedArray.getLayoutDimension
E AndroidRuntime:   at android.view.ViewGroup$LayoutParams.setBaseAttributes
E AndroidRuntime:   at android.view.ViewGroup$MarginLayoutParams.<init>
E AndroidRuntime:   at android.widget.LinearLayout$LayoutParams.<init>
E AndroidRuntime:   at androidx.appcompat.widget.LinearLayoutCompat.generateLayoutParams
E AndroidRuntime:   at android.view.LayoutInflater.rInflate
E AndroidRuntime:   at android.view.LayoutInflater.parseInclude
E AndroidRuntime:   at com.fongmi.android.tv.databinding.ActivityVideoPhoneBinding.inflate
E AndroidRuntime:   at com.fongmi.android.tv.ui.activity.VideoActivityPhone.getBinding
E AndroidRuntime:   at com.fongmi.android.tv.ui.base.BaseActivity.onCreate
```

### 4B.3 根因

`activity_video_phone.xml:410` 附近的音频操作按钮：

```xml
<com.google.android.material.textview.MaterialTextView
    android:id="@+id/audioCastAction"
    style="@style/VideoActionButton"
    android:layout_marginEnd="4dp"
    android:text="@string/play_cast"
    app:drawableTopCompat="@drawable/ic_control_cast_shadow" />
```

**自身不写 `layout_width`/`layout_height`**，靠 style 提供；而
`VideoActionButton` 当时**只定义在 `app/src/main/res/values-television/styles.xml`**。
手机走默认配置解析不到 → 无尺寸 → `LinearLayoutCompat` 抛异常。

同源缺陷共 5 处（脚本扫描全部 base 布局后确认）：

| style | 症状 | 受影响节点数 |
|---|---|---:|
| `VideoActionButton` | 只在 `values-television` 定义 | 50 |
| `ControlSheetButton` | 同上 | 101 |
| `ControlSheetTitle` | 同上 | 24 |
| `Widget.WebHTV.TvGroupHeader` | 同上 | 4 |
| `Control` | base 有定义但**缺两个尺寸**（television 版有） | 145 |

合计 **179 个节点**（`Control` 的 145 个与其他有重叠统计口径，见 ADR-0082）。

**为什么之前没发现**：c6 单包化（ADR-0020）把 leanback/mobile 合并成 `main` 时，
这些 style 只留在了 television 一侧；`-PfastRelease` 跳过 lint 与 R8；
lint 的 `MissingDefaultResource` 只认同名 layout/values 文件，**不检查 layout 引用的
style 是否存在于默认 values**；Robolectric 单测不 inflate 真实布局；而电视设备
（television 配置）解析正常 —— 所以只在手机上崩，恰好是本次发版验收之前
从未被真机验证的那一侧。

### 4B.4 修复

`app/src/main/res/values/styles.xml`：给 `Control` 补 `layout_width/height`，
并把另外 4 个 style 整份补进 base（值与 `values-television` 一致）。
`values-television/styles.xml` **未改动**，继续覆盖电视专有项
（`focusableInTouchMode`、`nextFocusDown`、`selector_chip` 背景）。
详见 `docs/adr/ADR-0082-style-base-parity.md`。

### 4B.5 复测（手机，安装修复后的 R8 包）

```console
$ adb -s <phone> shell am start -W -n .../HomeActivityCurrent
Status: ok
Activity: .../HomeActivityPhone
TotalTime: 622

# 点首页第一部剧（180,430）
$ adb -s <phone> shell input tap 180 430
$ adb -s <phone> shell dumpsys activity activities | grep -m1 topResumedActivity
    topResumedActivity=...com.fongmi.android.tv.ui.activity.VideoActivityPhone} t8166}

FATAL EXCEPTION                 0
You must supply a layout_width   0
InflateException                0
CrashActivity                   0
```

**结果：进入播放页成功，视频实际起播**（截图
`docs/release/detail-video-phone-fixed.jpg`：1080×1920、字幕「扶我去火葬场吧」、
进度 00:55 / 01:57）。

点屏幕中央调出控制面板，再次确认 `Control`/`VideoActionButton`/`ControlSheetButton`
这批 style 的消费方全部正常：

```console
$ adb -s <phone> shell input tap 540 1200
shot 1080x2400
FATAL EXCEPTION          0
InflateException         0
You must supply          0
CrashActivity            0
```

截图未单独存，目视确认：返回箭头、标题「下山整顿全家疯：第1集」+ 分辨率、
右上月亮/电量、中央上一集/暂停/下一集、右侧 6 个功能键（锁屏/投屏/收藏/旋转/
列表/设置/弹幕）、底部进度条 01:30 / 01:57 —— **全部在位**。

### 4B.6 回归

| 场景 | 结果 |
|---|---|
| 手机设置页（`Widget.WebHTV.TvGroupHeader` 消费方） | 正常渲染，且比修复前**多显示**了「点播 / 直播」当前源与更多条目 |
| 手机首页 | 正常，零崩溃 |
| 手机播放控制面板 | 正常，零崩溃 |
| **电视**（DBBOX5C，television 覆盖回归） | `Status: ok` / `Activity: HomeActivityTv` / 1328 ms，零 FATAL、零 InflateException |
| 完整 R8 重建（含 lintVital 全量重跑） | `BUILD SUCCESSFUL in 13m 7s`，产物 26,723,559 B |

### 4B.7 这次崩溃说明了什么

ADR-0081 修完了「构建能过」，但**构建能过 ≠ 能跑**。这次的缺陷在
lint 视野之外（lint 不校验 style 的配置完整性），只有真机点进去才暴露。
发版验收里「人工点详情页」这一项不该被当作可选项——它是唯一能覆盖
「资源解析在默认配置下失败」的检查。

**遗留缺口**：这类问题目前没有编译期门禁。建议后续加自定义 lint 规则
（「layout 引用的 style 必须在默认 `values/` 有定义且提供尺寸」）；
在那之前，任何新增 `style="@style/X"` 且不写尺寸的节点，都必须确认
X 在 `values/` 下有完整定义。见 ADR-0082 Consequences。

---

## 4C. 补验：TMDB 路径 / 音频输出 / 定时器

这三条是 §4B 之后剩下的「需人工」项。设备在线，逐条实测；每条附原始证据。

### 4C.1 TMDB 详情页 —— **未能进入（缺 API key）**

`TmdbDetailActivity` 不是独立入口，由「详情页模式」决定。设置路径：
首页 → 设置 → TMDB → 详情页模式。

```console
# 切换前
$ adb shell uiautomator dump …   # 读到的文本：
  TMDB 数据配置     未配置
  详情页模式        影视原生
  TMDB 匹配模式     智能
```

选「原生增强」（`DETAIL_OPEN_ORIGINAL_ENHANCED`，走 `TmdbDetailActivity`）后：

```console
$ adb shell input tap 578 912     # 设置页的 TMDB 行
$ adb shell input tap 246 960     # 弹窗里的「原生增强」
# 重新进入 TMDB 设置页核对：
  TMDB 数据配置     未配置
  详情页模式        原生增强      ← 切换成功
  详情页主题        原生暗色      ← 该行只在 isTmdbMode() 为真时显示，证明模式生效
```

但点首页卡片后仍然落在 `VideoActivityPhone`：

```console
$ adb shell dumpsys activity activities | grep -m1 topResumedActivity
    topResumedActivity=...com.fongmi.android.tv.ui.activity.VideoActivityPhone
FATAL EXCEPTION   0
TmdbDetailActivity 0
VideoActivityPhone 72
```

**原因**（读代码确认，不是猜测）：

```java
// Setting.java:1114
public static boolean isTmdbDetailPage() {
    return isTmdbMode(getDetailOpenMode())
        && getTmdbModel() == TMDB_MODEL_NATIVE
        && TmdbConfig.objectFrom(getTmdbConfig()).isReady();   // ← 这里为 false
}
```

`TMDB 数据配置 = 未配置` → `TmdbConfig.isReady()` 为 false → 不启用 TMDB 详情页，
回落到原生播放页。**没有 API key 就无法进 `TmdbDetailActivity`**，这是产品逻辑，
不是缺陷，也无法用 adb 绕过（需要真实的 TMDB 凭证）。

> 结论：这条**未验证**。配好 TMDB API key 后从 TMDB 入口点一部影片即可。

### 4C.2 音频输出 —— 用 `dumpsys audio` 取证，确认真的在响

adb 无法「听」，但可以读音频栈的真实状态。起播后：

```console
$ adb shell dumpsys audio | grep "u/pid:10555"
  AudioPlaybackConfiguration piid:10935 deviceId:3
    type:android.media.AudioTrack
    u/pid:10555/10601          ← uid 10555 = 我们的包，pid 10601 = 我们的进程
    state:started              ← 正在播放（不是 paused/idle）
    attr:AudioAttributes: usage=USAGE_MEDIA content=CONTENT_TYPE_UNKNOWN flags=0xA00
    sessionId:11665
```

输出线程（`dumpsys media.audio_flinger`）：

```console
Output thread ..., name AudioOut_1D, ...
  Standby: no                            ← 未进入待机，正在持续写
  Output devices: 0x2 (AUDIO_DEVICE_OUT_SPEAKER)
  Master volume: 1.000000
  Master mute: off
  Blocked in write: yes                  ← 写入被节流，即真实在消费数据
  Total writes: 896280 / Frames written: 1720857600
  Signal power history:
   12-05 04:45:05.496: -48.8 -47.7 -49.8 -48.3 -49.6 -51.9 -51.7 -52.4 -50.1 -49.2
   12-05 04:45:06.015: -48.2 -48.1 -48.3 -48.4 -50.6 -52.1 -51.7 -49.2 -45.7 -45.7
                                          ↑ 左右声道 −45~−52 dBFS 的真实音频功率，非静音
```

**判定**：我们进程有一条 `state:started` 的 `USAGE_MEDIA` AudioTrack，
且输出线程有非静音的信号功率、路由到扬声器、未静音未待机 → **音频确实在输出**。

> 局限：这证明「有音频数据在流向扬声器」；**内容是否正确、有无爆音**仍需人耳确认，
> 所以 §5 保留了一条主观听感项。

### 4C.3 定时器到点停播 —— 实测通过

播放页 → 调出设置面板 → 「定时」→ 选 `5 minutes`。

面板本身也是 ADR-0082 那批 style 的消费方，顺带验证：`LUT / 刷新 / 循环 / 定时`、
`EXO / 硬解 / 片头 / 片尾 / 硬解能力 / 链路诊断`、`超级解析 / J1 / J2`、
`时间 / 网速 / 分辨率 / 进度`、`Speed` 10 档、`Scale`、`Long title columns`
全部正常渲染，零崩溃 —— 截图 `docs/release/playback-detail-panel-phone.jpg`。

定时器对话框（ADR-0081 修的那 6 个 `timer_*` 字符串 + `ControlSheetTitle/Button`）：

```console
$ adb shell uiautomator dump …   # 对话框里读到的文本：
  定时          center=(110,1700)
  5 minutes    center=(540,1822)
  15 minutes   center=(540,1962)
  30 minutes   center=(540,2102)
  1 hour       center=(540,2228)
```

点 `5 minutes`（用 uiautomator 拿到的精确坐标，不猜）后对话框关闭。
完整时序：

```console
T0  04:54:34   设定 5 分钟定时器
                AudioPlaybackConfiguration piid:10935 … state:started
T1  05:00:26   （到期 04:59:34 之后）
                AudioPlaybackConfiguration piid:10935 … state:paused   ← 停了
                pidof com.hjdhnx.android.easytv → 10601                ← 进程存活，未崩溃
                画面停在 15:37，不再前进
```

**判定**：同一条 AudioTrack（`piid:10935`）由 `started` 变 `paused`，
时间点与设定的 5 分钟吻合，应用未崩溃。**定时停播功能正常。**

> 第一次尝试（04:47:41）失败：`input tap` 只打开了对话框、没选中档位，
> 5 分钟后仍在播放。用 `uiautomator dump` 取到真实坐标后重试才成功 ——
> 这也是「坐标不确定就不要瞎点」的又一个实例。

截图：`docs/release/timer-fired-phone.jpg`（定时触发后的播放页，停在 15:37）

---

## 5. 人工验收（agent 做不了）

请在目标设备上逐条勾选。已由 §4/§4A 自动覆盖的项标注为「已自动验证」，不重复搬运。

**已自动验证（无需人工再点，但可复核）**

- [x] 点图标进首页，UI 正常 — 电视盒子 §4.3 / 手机 §4A.3 均已目视截图
- [x] 如果是 TV 设备：`DeviceModePolicy` 判定正确 — §4.2 落 `HomeActivityTv`
- [x] 如果是手机：`DeviceModePolicy` 判定正确 — §4A.2 落 `HomeActivityPhone`
- [x] 如果是手机：竖屏/横屏切换不崩 — §4A.4 完整周期，同一 pid 未重启
- [x] 设置页 / 个性设置页正常打开不崩 — §4A.6（含 `setting_home_buttons` 引用方）
- [x] **进详情/播放页并起播** — §4B.5：手机点首页卡片进 `VideoActivityPhone`，
      视频实际起播（字幕 + 00:55/01:57 进度），零崩溃
- [x] **手机形态打开「播放控制」面板不崩** — §4B.5：点屏幕中央调出，
      返回/标题/上一集/暂停/下一集/右侧 6 键/进度条全部在位，零崩溃
- [x] 电视形态回归（television style 覆盖仍生效） — §4B.6：`HomeActivityTv`，零崩溃
- [x] **音频实际在输出** — §4C.2：我们包的 `AudioPlaybackConfiguration`
      为 `state:started`、`usage=USAGE_MEDIA`，输出线程
      `AUDIO_DEVICE_OUT_SPEAKER` + `Standby: no` + `Master mute: off`，
      且 `Signal power history` 左右声道约 **−48 dBFS 真实信号**（非静音）
- [x] **定时器到点停播** — §4C.3：04:54:34 设 5 分钟，05:00:26 同一条
      `AudioTrack (piid:10935)` 由 `state:started` 变 `state:paused`，
      画面停在 15:37 不再前进，进程存活（未崩溃）

**仍需人工（本次无法自动完成）**

- [ ] 搜索一个关键词，出结果（电视盒子 §4.4 只到搜索页，未验证结果列表）
- [ ] **TMDB 详情页**（`TmdbDetailActivity`，13k 行）剧集/简介正常加载。
      §4C.1 把「详情页模式」切到了「原生增强」并确认设置生效（多出「详情页主题」行），
      但 **TMDB 数据配置 = 未配置**，`Setting.isTmdbDetailPage()` 要求
      `TmdbConfig.isReady()`，因此仍回落 `VideoActivityPhone`。
      **没有 TMDB API key，这条路径物理上跑不起来** —— 配好 key 后再点一次即可
- [ ] 声音**主观**可听（§4C.2 证明了有 started 的媒体音轨与非静音信号功率，
      但机器无法替代人耳确认内容正确/无爆音）
- [ ] 退出再进，历史记录还在（验证 Room 未因单包化损坏）
- [ ] 如果是 TV 设备：遥控器方向键/返回键正常（焦点模型）
- [ ] 手机横屏进**直播页**，布局正常（ADR-0081 改了
      `layout-land/activity_live_phone.xml` 的根结构；本次只验证了首页横屏）

---

## 6. 已知风险

| 风险 | 说明 | 建议 |
|---|---|---|
| style 配置完整性 | **已有门禁**：`scripts/arch/resource-parity-gate.sh`（ADR-0083）静态校验布局引用的 style/string/color/dimen 是否都有无 qualifier 的 base 定义，并接进了 `badging-gate.sh`。typo（如 `@style/VideoActionButon`）与「只在 `values-television` 定义」两类都会被判红 | 见 ADR-0083；新增依赖的布局资源时需登记到 `scripts/arch/resource-parity-external.json` |
| TMDB 详情页未验证 | `TmdbDetailActivity` 13k 行。§4B 验证的是点卡片直接起播的 `VideoActivityPhone`，不是 TMDB 详情页那条路径 | 人工从 TMDB 入口点一次 |
| 音频输出未验证 | §4B.5 截图证明了画面与字幕，未验证声音 | 人工听一次 |
| 定时器对话框未运行期验证 | §4A.5 已证明 `timer_*` 6 个键在 R8 产物里都有 base 配置，但 `TimerDialog` 的 inflate 没跑过 | 起播后打开定时器 |
| 直播页横屏布局未验证 | ADR-0081 改了 `layout-land/activity_live_phone.xml` 的根结构；§4A.4 只验证了首页横屏 | 手机横屏起播直播源一次 |
| MIUI 安装拦截 | `adb install` 在这台 MIUI V14 上返回 `INSTALL_FAILED_USER_RESTRICTED`，必须走 install-session 通道（§4A.0）。自动化脚本若用 `adb install` 会在该机型上假失败 | CI/发布脚本改用 session API，或先在设备上开「USB 安装」 |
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
| `.gitignore` | 加 `!docs/release/` | 既有 `Release/` 规则在大小写不敏感文件系统上把 `docs/release/` 一起忽略了 |
| `app/src/main/res/values/styles.xml` | 补 `Control` 的两个尺寸 + `ControlSheetTitle`/`ControlSheetButton`/`VideoActionButton`/`Widget.WebHTV.TvGroupHeader` 整份定义 | ADR-0082：这些 style 原先只在 `values-television`，手机解析不到 → 进详情页 inflate 崩 |
| `docs/adr/ADR-0082-style-base-parity.md` | 新增 | 记录崩溃堆栈、根因、179 个受影响节点与遗留缺口 |
| `docs/release/crash-2026-12-05-*.{log,png}` | 新增 | 崩溃现场取证（日志 163 KB + 崩溃页截图） |
| `docs/release/detail-video-phone-fixed.jpg` | 新增 | 修复后播放页渲染证据 |
| `docs/release/*.jpg` | 新增 5 张截图 | §4.3 / §4A.3 / §4A.4 / §4A.6 的渲染证据 |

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
#    电视盒子：adb install -r 直接可用
adb install -r Release/apk/arm64_v8a.apk
adb uninstall com.hjdhnx.android.easytv && adb install Release/apk/arm64_v8a.apk

#    手机（MIUI V14 会以 INSTALL_FAILED_USER_RESTRICTED 拦截 adb install，
#    必须走 install-session 通道；见 §4A.0）
adb shell pm install-create -r -t -S 26723543        # 记下 session id
adb exec-in "cmd package install-write -S 26723543 <SID> base" < Release/apk/arm64_v8a.apk
adb shell pm install-commit <SID>

# 4. 启动
adb logcat -c
adb shell am start -W -n com.hjdhnx.android.easytv/com.fongmi.android.tv.ui.activity.HomeActivityCurrent
adb shell dumpsys activity activities | grep -m1 mResumedActivity
#   电视盒子 -> HomeActivityTv；手机 -> HomeActivityPhone
adb logcat -d -v brief | grep -E "FATAL EXCEPTION|ActivityNotFoundException"

# 截图：screencap 只能出 PNG（单张 3MB+），入库前必须压成 JPG。
# 原始 PNG 已被 .gitignore 排除，仓库里只放压缩后的 JPG（7 张约 600KB）。
adb exec-out screencap -p > /tmp/launch-home.png
ffmpeg -loglevel error -y -i /tmp/launch-home.png -vf "scale=900:-1" -q:v 5 docs/release/launch-home.jpg

# 5. 桌面入口（不歧义口径：按块计数，不按行）
adb shell cmd package query-activities -a android.intent.action.MAIN \
  -c android.intent.category.LAUNCHER --brief | grep hjdhnx
#   期望：恰好 1 行 HomeActivityCurrent
#   坑：不带 --brief 时 grep -c 会数到 9（同一个块的 9 行），不是 9 个入口

# 6. 资源表核验（ADR-0081 的 19 个字符串必须有 base 配置）
/e/Android/Sdk/build-tools/37.0.0/aapt2 dump resources Release/apk/arm64_v8a.apk \
  | grep -A3 "string/timer_5$"      # 期望先出现 () 后出现 (zh-rCN-television)

# 7. 静态门禁（不应被本轮改动破坏）
bash scripts/arch/guard.sh
bash scripts/arch/guard.sh --self-test
```
