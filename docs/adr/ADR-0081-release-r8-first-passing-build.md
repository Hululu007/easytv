# ADR-0081：完整 R8 发布构建的首个可通行配置（三处 c6 遗留缺陷）

- **状态**：已定稿
- **日期**：2026-12-04
- **批次**：T13-0-release-acceptance
- **相关**：ADR-0073（转发壳清单注册）、ADR-0079（可靠性门禁）、ADR-0020（删除 mode 维度）

## Context

在本次发版验收之前，**完整 R8 release 构建从未通过**。`Release/apk/arm64_v8a.apk`
一直是 `-PfastRelease=true` 的产物（36.5 MB，`minifyEnabled=false`、
`shrinkResources=false`、`checkReleaseBuilds=false`）。

`app/build.gradle:151-153` 把这三个开关都绑在 `!fastRelease` 上，所以走完整路径时
`lintVitalRelease` 会真正执行——它一执行就报 **60 个 error**，构建中止在
`compileArm64_v8aReleaseJavaWithJavac` 之前。60 个 error 只有 3 类：

| 类别 | 数量 | 位置 |
|---|---:|---|
| `ExtraTranslation` | 57 | `values-television/`、`values-zh-rCN-television/`、`values-zh-rTW-television/` |
| `DuplicateActivity` | 2 | `AndroidManifest.xml` 的 `CastActivity` |
| `MissingDefaultResource` | 1 | `layout-land/activity_live.xml` |

这三类都不是「lint 太严」，而是 c6 单包化（ADR-0020，commit `7057328` / `3c110f3`）
遗留的真实缺陷。`fastRelease` 把它们一起跳过了，于是**发布包一直在带着崩溃风险出货**。

### 每个缺陷的真实后果

1. **`ExtraTranslation`（57 条，19 个键）——手机形态会崩。**
   这 19 个键只定义在 `values-television*`，但引用它们的是**基础布局**与**主源集 Java**：

   | 引用方 | 键 |
   |---|---|
   | `layout/dialog_control_phone.xml` | `control_track`、`control_speed`、`control_scale` |
   | `layout/dialog_timer.xml` | `timer_5/15/30/60`、`timer_delay`、`timer_cancel` |
   | `layout/activity_setting_personal.xml` | `setting_home_buttons` |
   | `layout/dialog_home_button.xml` | `setting_home_buttons`、`home_buttons_reset` |
   | `HistoryActivity` / `HomeActivityTv` / `KeepActivity` | `dialog_delete_record`、`dialog_delete_history` |
   | `CollectActivity` / `SettingPersonalActivity` / `HomeButtonDialog` | `collect_result`、`home_buttons_selected` |

   `values-television` 只在 `television` UI mode 下生效。**手机形态取这些 string 会抛
   `Resources$NotFoundException`**。最直接的例子是 `TimerDialog`：`DialogTimerBinding`
   指向 base 的 `dialog_timer.xml`，手机上一打开定时器对话框就崩。

   `ResourceTable`/lint 之所以能报出来，正是因为「翻译存在但默认 locale 不存在」。

2. **`DuplicateActivity`（2 条）——`CastActivity` 注册了 3 次。**
   三份 `<activity>` 块逐字相同（同 intent-filter、同 launchMode、同 screenOrientation）。
   清单合并不报错，但重复注册会让 `queryIntentActivities` 返回多条、投屏服务的
   `resolveActivity` 结果不确定。

3. **`MissingDefaultResource`（1 条）——横屏直播布局没有 base 对应。**
   `layout-land/activity_live.xml` 是 c4 池化时**漏改名**的文件：它 include 的是
   `view_widget_live_phone` / `view_control_live_phone`（手机侧变体），说明它本质就是
   手机横屏布局，却没有跟着 base 的 `activity_live_phone.xml` 一起改名。
   保留原名意味着：任何非横屏配置查 `activity_live` 都会拿到 null（无 base 声明）。

## Decision

1. **补 19 个字符串的英文默认值到 `values/strings.xml`**，保留 `values-television*`
   的中文/尺寸覆盖不变。电视端文案一个字都没改。

2. **删除 `CastActivity` 的两份重复注册**，保留文件上方（`AndroidManifest.xml:322`）
   那一份作为唯一权威注册。

3. **把 `layout-land/activity_live.xml` 改名为 `layout-land/activity_live_phone.xml`**，
   与 base 同名布局对齐（同仓库 `layout-land/activity_video_phone.xml` 是既有先例）。
   改名后必须同时把根元素从 `FrameLayout` 换成 `LinearLayoutCompat` 并去掉任何根 ID：
   - ViewBinding 按同名布局里**最宽松**的根类型生成 `getRoot()`，跨限定符根类型不同会
     退化成 `View`，`LiveActivityPhone:2306` 的 `LinearLayoutCompat root = mBinding.getRoot()`
     直接编译失败；
   - 根元素 ID 也必须两侧一致，否则 `dataBindingGenBaseClasses` 报
     `Configurations for activity_live_phone.xml must agree on the root element's ID`。
   横屏版**不设** `statusBar` 间隔（`LiveActivityLayoutTest` 有断言）。

4. **`badging-gate.sh` 支持 release 变体**。原脚本只认 debug：`--variant arm64_v8a`
   硬编码到 `.../debug/...`，派生式清单检查也硬编码 `${abi}Debug`。扩为：
   - 接受 `arm64_v8aRelease` / `armeabi_v7aRelease` 等完整变体名；
   - release 包名是 `<abi>.apk`（`app/build.gradle:206` 的 `outputFileName` 钩子），
     debug 才是 AGP 默认的 `app-<abi>-debug.apk`，两者都要认；
   - 派生式检查按每个 APK 的实际 `debug`/`release` 目录推变体名。
   **这条是本次的核心价值**：R8 会改类名，字符串派发目标最容易在这里失配，
   而旧脚本永远拿 release APK 去比对 debug 的合并清单——那个检查一直是假绿的。

5. **新增 `scripts/arch/release-badging-check.sh`**：对**产物**（不是源码）核对
   applicationId = `com.hjdhnx.android.easytv`、三项 uses-feature 全 `not-required`、
   6 个转发壳真身在场。

## Alternatives

- **A：给 lint 加 baseline（`lint { baseline = file(...) }`）。** 否决。
  baseline 会把这 60 条一次性「已读」，包括 `ExtraTranslation` 那 57 条——
  而它是会抛 `Resources$NotFoundException` 的崩溃源。baseline 适合「已知无害的噪声」，
  不适合「手机上真的会崩」。

- **B：在 `lint { }` 里 `disable 'ExtraTranslation'` 等三条。** 否决。
  等于把「发布包会崩」这个事实从门禁里删掉，下次同类问题不会有人发现。
  这正是 ADR-0001 反对的「让门禁看不见」。

- **C：只把 `checkReleaseBuilds` 保持 `false`，继续用 fastRelease 出货。** 否决。
  这正是本 ADR 要终止的状态：发布包从未过 R8，也从未过 lint。

- **D：把 `layout-land/activity_live.xml` 直接删掉。** 否决。
  它承载手机横屏的叠层播放布局（`view_control_live_phone` + 频道/分组/EPG 三列），
  删掉会让手机横屏直播页失去专属布局。改名是修复，删除是丢功能。

- **E：只改名不换根类型。** 否决（已实测失败）。
  `dataBindingGenBaseClasses` 与 javac 分别以「根 ID 不一致」和
  「View 无法转换为 LinearLayoutCompat」两次判红。

## Consequences

- **完整 R8 发布构建首次可通行**：`BUILD SUCCESSFUL in 5m 23s`，
  产物 26,723,543 字节（25.5 MB），相对 fastRelease 的 38,285,917 字节（36.5 MB）
  缩小 **11,562,374 字节（−30.2%）**，远超「差异 <5% 说明 R8 没生效」的判据。
- **手机形态少了一整类必然崩溃**：定时器对话框、控制面板、个人设置页、首页按钮
  重置、删除记录确认框、收藏搜索结果标题——这些在手机上一律会抛
  `Resources$NotFoundException`，此前从未被发现。
- **发布门禁第一次能对 R8 产物生效**：`badging-gate.sh --variant arm64_v8aRelease`
  现在真的比对 release 的合并清单，而不是 debug 的。
- 风险：`values-television*` 仍只覆盖 30 个键，其中 19 个现在有了英文默认值。
  若将来新增「只在电视可用」的字符串，必须同时补默认值，否则 lint 会再次判红——
  这是**期望的**，它把「手机上会不会崩」变成了机器判定。
- 风险：本 ADR 只修了「构建能过 + 启动不崩」。详情页/起播/历史持久化等交互路径
  见 `docs/release/RELEASE_CHECKLIST.md` 的人工验收段，本次未自动覆盖。

## Rollback

`git revert` 本 ADR 的提交即可：恢复重复的 `CastActivity` 注册、删掉 19 个默认字符串、
把 `activity_live_phone.xml` 改名回 `activity_live.xml`。
回滚后完整 R8 构建会立刻回到「60 个 lint error 中止」的状态——也就是说回滚等于
重新接受「发布包从未过 R8」。

## 验证

```bash
# 1. 完整 R8（不带 -PfastRelease）必须成功
bash gradlew :app:assembleArm64_v8aRelease        # BUILD SUCCESSFUL，5m23s
stat -c '%s' Release/apk/arm64_v8a.apk            # 26723543

# 2. 对产物跑两道清单门禁 + 三项核对
bash scripts/arch/badging-gate.sh --variant arm64_v8aRelease
bash scripts/arch/dispatch-manifest-gate.sh --variant arm64_v8aRelease
bash scripts/arch/release-badging-check.sh

# 3. 真机（DBBOX5C / Android 11 / arm64-v8a）
adb install -r Release/apk/arm64_v8a.apk          # 升级：Success
adb uninstall com.hjdhnx.android.easytv && adb install Release/apk/arm64_v8a.apk
adb shell cmd package query-activities -a android.intent.action.MAIN \
  -c android.intent.category.LAUNCHER | grep -c com.hjdhnx.android.easytv   # 本包 1 个入口
adb shell am start -W -n com.hjdhnx.android.easytv/com.fongmi.android.tv.ui.activity.HomeActivityCurrent
#   Status: ok / LaunchState: COLD / Activity: HomeActivityTv / 1373,1189,1195 ms
adb logcat -d | grep -E "FATAL EXCEPTION|ActivityNotFoundException"   # 空

# 4. 静态门禁不受影响
bash scripts/arch/guard.sh
bash scripts/arch/guard.sh --self-test
```
