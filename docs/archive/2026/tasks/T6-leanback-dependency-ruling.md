# 裁决：不把 `androidautosize` 改为 `implementation`

> 上一批把「`leanbackImplementation` → `implementation`」列为 4.5/4.6 的前置，请求授权。
> 本文核实后**撤回这个请求**——前提本身是错的。

## 一、前提核实：`libs.leanback` 早已是全量依赖

我上一批说「67 个测试依赖 `libs.leanback`（现在是 `leanbackImplementation`）」。
**这是错的。** 实际的 `app/build.gradle`：

```groovy
implementation libs.leanback            // ← 已经是全量，不是 flavor 专属
implementation libs.biometric
implementation libs.zxing.android.embedded
leanbackImplementation libs.androidautosize   // ← 唯一仍是 flavor 专属的
```

`libs.leanback` 在阶段 4.2/单包化前置时就已经改成 `implementation` 了。

## 二、真正的障碍不是依赖，是源集专属的**代码与资源**

把 67 个 testLeanback 测试放进共享 `test` 后，mobile 变体报的是：

```
找不到符号: com.fongmi.android.tv.databinding.ActivityCastBinding
找不到符号: com.fongmi.android.tv.ui.custom.CustomKeyDownLive
找不到符号: com.fongmi.android.tv.ui.custom.CustomKeyDownVod
```

核实 `ActivityCastBinding` 的来源：

```
app/build/generated/data_binding_base_class_source_out/leanbackArm64_v8aDebug/out/.../ActivityCastBinding.java
app/build/generated/data_binding_base_class_source_out/leanbackArm64_v8aRelease/out/.../ActivityCastBinding.java
```

**它只在两个 leanback 变体里生成**——因为 `activity_cast.xml` 只在 `app/src/leanback/res/layout/`。
`CustomKeyDownLive` / `CustomKeyDownVod` 同理，是 `app/src/leanback/java/` 下的源文件。

这不是依赖问题：即使把 leanback 库全量化，这些 **ViewBinding 类与自定义 View 仍然只在 leanback 源集存在**。
把它们搬到 `main` 才是解决办法，而那会让 mobile 变体也编译 leanback 的 View 代码——
紧接着就要求那些 View 依赖的 layout/资源也进 `main`，连锁扩张。

## 三、`androidautosize` 不能改，理由已写在代码里

`app/build.gradle` 第 255–259 行有现成说明：

> 例外：androidautosize 暂不并入。其 AAR 内置 `InitProvider`，会在所有变体启动时
> 通过 `ActivityLifecycleCallbacks` 对每个 Activity 全局套用密度缩放；且 `init()` 在
> 缺少 `design_width_in_dp` 时默认按 360dp(竖屏)/1080dp(横屏) 兜底，而该 meta-data
> 只配置在 leanback 清单里。**并入会让手机端横屏 UI 整体缩小。**
> 待阶段 4.1（单包化）用 `tools:node="remove"` 移除 provider + 运行期按设备形态手动初始化后再并入。

按红线 3（需要产品/业务决策），这条不应由我单方面决定；而且它**不是 4.5 的障碍**——
`androidautosize` 只有一个使用点 `app/src/leanback/.../BaseActivity.java`，
与那 67 个测试无关。

## 四、裁决

**不授权这项变更，也无需要授权。** 结论：

1. `libs.leanback` 已是全量，上一批的「前置」判断作废；
2. `androidautosize` 的 flavor 归属有明确的技术理由（会让手机横屏 UI 缩小），
   且解除条件写在代码注释里（阶段 4.1 的 `tools:node="remove"` + 运行期初始化）；
3. **4.5 的真实前置是「leanback 专属的 View/布局是否进入 `main`」**，
   不是依赖声明。这是一个独立的大决策，牵动 129 个 leanback layout 与
   leanback 专属 Java 源集，不属于 4.5。

## 五、可行的替代路线（不需要授权 APK 构成变更）

如果目标是「让这 67 个测试能在两个变体都编译」，只有两条路，都不改依赖：

| 路线 | 做法 | 代价 |
|---|---|---|
| A | 把这 67 个测试保持在本源集，**接受 4.5 只合并 109 个 testMobile** | 4.5 部分完成；`testLeanback` 保留到 4.6 |
| B | 把 `activity_cast.xml` 等 leanback 专属资源与对应 View 搬进 `main`，让两个变体都能生成 Binding | 129 个 leanback layout 的连锁迁移，远超 4.5 |

**建议 A**（我执行了，也失败了 —— 下面是实测结果）。

### 路线 A 的实测：testMobile 也合并不进去

把 109 个 testMobile 文件并进 `test` 后：

- `compileMobileArm64_v8aDebugUnitTestJavaWithJavac` → **BUILD SUCCESSFUL**（这 109 个原本就在 mobile 下编译）；
- `compileLeanbackArm64_v8aDebugUnitTestJavaWithJavac` → **失败**。

两类错误：

```
1) 类重复
   testLeanback/.../ProductContractTest.java             与 test/.../ProductContractTest.java 重复
   testLeanback/.../VideoActivityDetailShellSourceTest.java  同上
   testLeanback/.../SiteDialogThemeSourceTest.java           同上

2) 找不到符号（mobile 专属类在 leanback 变体不存在）
   test/.../EpisodeGridLayoutPolicyTest.java: EpisodeGridLayoutPolicy.getMaxSpan / getAvailableWidth
   ...
```

**这与障碍 2 是同一个问题的镜像**：共享 `test` 要为两个 flavor 都编译，
而 flavor 专属的类（leanback 侧 `CustomKeyDown*`/`ActivityCastBinding`，
mobile 侧 `EpisodeGridLayoutPolicy` 等）在另一侧不存在。

所以两条路线都堵死：

| 方向 | 失败原因 |
|---|---|
| testLeanback → test | mobile 变体找不到 leanback 专属类（67 个文件） |
| testMobile → test | leanback 变体找不到 mobile 专属类 + 3 对类重复 |

**唯一真正的出路**：让 flavor 专属的**生产代码**先进 `main`（§4.8 单包化），
测试源集才有共同编译环境。4.5 不是「移动文件」，是单包化的**下游**。

已全部回滚：769 / 67 / 109 恢复原状，`git status` 只剩本文档。

## 附：上一批的教训

我把「依赖是前置」当成结论写进了 commit 和文档，而没有先核实第 261 行。
核实成本是一条 `grep`，我却基于记忆推断。这次核实的结论与推断相反，
所以**撤回请求**而不是继续按错的前提推进。
