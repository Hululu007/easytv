# ADR-0083：资源 parity 门禁 —— 「只在 qualifier 目录定义」变成编译前可判

- **状态**：已定稿
- **日期**：2026-12-05
- **批次**：T13-4-resource-parity-gate
- **相关**：ADR-0081（19 个 string 只在 `values-television`）、ADR-0082（5 个 style 同上，真机崩溃）、ADR-0020（删除 mode 维度导致 layout 双形态共用）

## Context

单包化（ADR-0020）之后，`app/src/main/res/layout*` 里的布局**同时被电视和手机消费**。
如果一个布局引用的资源只定义在 qualifier 目录（`values-television/`、
`layout-television/`、`values-zh-rCN-television/`…），手机走默认配置就解析不到它。

这个缺陷在我们仓库里已经造成两起事故，两次都是在真机上才发现：

| ADR | 症状 | 只在 qualifier 定义的东西 | 影响的布局节点 |
|---|---|---|---|
| ADR-0081 | 完整 R8 构建从未通过 —— `lintVitalRelease` 报 60 个 error | 19 个 `string` + `layout-land/activity_live.xml` 无 base | — |
| ADR-0082 | 手机进详情页 `InflateException: You must supply a layout_width attribute` | 5 个 `style`（`VideoActionButton` / `ControlSheetButton` / `ControlSheetTitle` / `Widget.WebHTV.TvGroupHeader` / `Control` 缺尺寸） | 179 |

**为什么既有门禁全都拦不住**：

- **`lintVitalRelease` 的 `MissingDefaultResource`** 只检查「同名的 layout/values
  **文件**是否存在」，**不检查 layout 里引用的资源在默认配置下是否有定义**。
  `values-television/styles.xml` 与 `values/styles.xml` 同名，lint 认为「文件在」。
- **`guard.sh`** 量的是行数/文件数/耦合度，与资源解析无关。
- **`test-gate.sh`** 跑的是 JVM 单测；Robolectric 不 inflate `VideoActivityPhone`
  的真实布局，`activity_video_phone` 从未被真正膨胀过。
- **`badging-gate.sh`** 只读 APK 的 `uses-feature` 与清单组件，不看资源引用。
- **编译期本身不报**：`@style/X` 在 R 类里只是一个整数 id，缺定义时
  aapt2 甚至不报错（`values-television` 里有，资源表里就有这个 id），
  直到运行期按默认配置查表失败。

ADR-0082 的那次是我用一次性脚本扫出来的。**脚本不是门禁**——下次有人写
`style="@style/新东西"` 仍会踩，而没人会记得去翻那份一次性的扫描结果。

## Decision

新增 `scripts/arch/resource-parity-gate.sh`（实现 `resource-parity-gate.py`），
纯静态校验，不跑 Gradle、不读 `build/`、不联网。

### 判据

1. 扫描 `app/src/main/res/layout*/**/*.xml` 里所有
   `@style/` `@drawable/` `@color/` `@string/` `@dimen/` `@layout/` `@menu/`
   `@mipmap/` `@raw/` `@anim/` 引用；
2. 对每个引用判断它是否有**无 qualifier 的 fallback 定义**：

   | 类型 | 什么算 base |
   |---|---|
   | `style` / `string` / `dimen` / `integer` / `bool` / `array` / `attr` / `fraction` / `plurals` | `res/values/` 里有该 `<tag name="...">` |
   | `color` | `res/values/` 里 `<color name>` **或** `res/color/X.xml`（selector 合法） |
   | `drawable` / `mipmap` | `res/drawable/` 或任意**密度**目录（lint 也认这条豁免） |
   | `layout` / `menu` / `raw` / `anim` / `xml` | 同名无 qualifier 目录 |

3. **三类结果，判决不同**：

   | 情况 | 判决 | 理由 |
   |---|---|---|
   | 我们的 res 有、但只在 qualifier 目录 | **红** | 就是 ADR-0081/0082 那类崩溃 |
   | 我们的 res 完全没有，且在白名单里 | 放行 | 依赖 AAR 提供（Material3/Media3/ZXing…），静态不可知 |
   | 我们的 res 完全没有，且不在白名单里 | **红** | typo（`@style/VideoActionButon`）或新依赖资源未登记 |

### 为什么要有第三类（白名单）

如果没有「未登记即红」，`@style/Contorl`（`Control` 拼错一个字母）会被
当成「依赖提供的资源」静默放过 —— 但它其实解析不到，运行期是**同样的**
`InflateException`。白名单把「这个资源由依赖提供」从**默认假设**变成
**显式登记**：新增依赖资源要改 `resource-parity-external.json` 并写明来源，
这个动作本身就是一次 review。

当前白名单 44 条，全部可解释：Material3/MaterialComponents 的 `Widget.*` 与
`TextAppearance.*`、Media3 的 `exo_icon_*`、ZXing 的 `zxing_*`、
CustomActivityOnCrash 的默认图、以及 23 个 `adapter_*` 列表行布局（catvod 生态）。

### 接入方式

挂进 `badging-gate.sh`，与 `dispatch-manifest-gate` 同级，输出
`BADGING GATE OK: 手写清单 + 派生式清单 + 资源 parity 三重通过`。

**只跑一次**，不放进 per-APK 循环：它读的是源码资源树，与 `abi` 无关。
任务书要求「双 ABI 都跑」，指的是 `badging-gate.sh` 的默认调用（会查两个 ABI 的
APK）；parity 的输入与 ABI 无关，重复执行没有额外覆盖。

## Alternatives

- **A：加自定义 lint 规则。** 更根本，但需要写 lint 检查器 + 打包进 buildSrc，
  且 lint 的 `MissingDefaultResource` 语义与这里不同（它只看文件）。本次任务是
  「让机器在编译前喊出来」，独立脚本 30 秒内跑完，成本远低于自定义 lint。
  记为后续项。

- **B：只查 `style`。** 否决。ADR-0081 那起事故是 19 个 `string`，
  ADR-0082 才是 `style`。同一根因、不同资源类型，只查一种等于漏一半。

- **C：把所有参考到但「找不到」的都判红（不做白名单）。** 否决。
  44 条 AAR 资源会全部误报，门禁第一天就没人看。反过来
  「找不到就放行」也不行（见 Decision 的白名单论证）。

- **D：只在 `--variant both` 时跑，release 变体跳过。** 否决。
  这个缺陷与构建类型无关；手机 debug 包同样崩（ADR-0082 就是在 release 包上发现的，
  但 debug 包会一样崩）。

## Consequences

- **这类缺陷第一次有编译前门禁**。ADR-0081/0082 两起事故的根因现在会以
  `RESOURCE PARITY GATE FAILED` + `资源名 + 布局:行号 + 只在哪个 qualifier 目录`
  的形式直接报出来，不需要装到手机上试。
- **typo 也拦得住**。`@style/VideoActionButon` 实测被判红并点名 11 处行号。
- **第一次跑就抓到 1 个新缺陷**：`ShapeAppearance.WebHTV.AudioCover` 只在
  `values-television`，被 5 个布局引用（含 `activity_video_phone` 与 3 个限定符变体）。
  已在 `values/webhtv_shapes.xml` 补 base（内容与 television 版一致）。
  这就是门禁的价值：它不是为本轮已知的 5 个 style 写的，是为下一次写的。
- 风险：白名单会腐烂。缓解措施是「未登记即红」——新 AAR 资源必须显式登记，
  不会静默增长；但已登记的条目如果对应资源后来被我们自己定义，白名单不会自动清理。
  （当前无此情况；若出现，表现为「白名单有条目但实际已 base」，属良性。）
- 性能：5,199 条引用，纯 Python 遍历，< 2 s。

## Rollback

`git revert` 本 ADR 的提交：删掉 `resource-parity-gate.sh` / `.py` /
`resource-parity-external.json`，以及 `badging-gate.sh` 里的调用段与被补的
`ShapeAppearance.WebHTV.AudioCover` base 定义。
回滚后 `badging-gate.sh` 回到双重检查。

## 验证

三项自测（`bash scripts/arch/resource-parity-gate.sh --self-test`），
全部通过才算完成——只证明「当前是绿的」不算：

```console
$ bash scripts/arch/resource-parity-gate.sh --self-test
== self-test 1/3: baseline must be green ==
   OK    baseline green (5199 refs; 44 registered as AAR-provided)

== self-test 2/3: typo probe must go red ==
RESOURCE PARITY GATE FAILED: 1 个引用的资源既不在 res/ 里，也没登记为依赖资源
  @style/__Nonexistent__
        layout/__parity_probe__.xml:6
   OK    typo probe failed the gate and named layout/__parity_probe__.xml

== self-test 3/3: hiding a base style must go red ==
   OK    hiding base Control turned the gate red and named the layouts
```

自测如何保证「真变了」而不是自欺：

| 自测 | 做法 | 断言 |
|---|---|---|
| 1 基线绿 | 直接跑当前树 | `violations` 与 `unregistered` 都为空 |
| 2 typo 探针 | 临时写 `layout/__parity_probe__.xml`，内含 `@style/__Nonexistent__` | 必须出现在 `unregistered` 里，且 `report()` 返回 1；用 `finally` 删除探针 |
| 3 删 base style | `finally` 保护下把 `values/styles.xml` 的 `<style name="Control">` 整块注释掉 | 必须报 `style Control` 且命中 `values-television`（即「只在 qualifier 定义」这条路径真的走了） |

自测 3 结束时用 `shutil.move` 还原文件；实测跑完后
`git status` 对 `app/src/main/res/` 只有本次真实改动，无残留、无备份文件。

门禁链整体：

```console
$ bash scripts/arch/badging-gate.sh --variant arm64_v8aRelease
...
RESOURCE PARITY GATE OK: 布局资源引用全部有 base 定义（5199 条引用；另有 44 个资源已登记为依赖 AAR 提供，未判）
BADGING GATE OK: 手写清单 + 派生式清单 + 资源 parity 三重通过

# 注入 typo 后：
$ bash scripts/arch/badging-gate.sh --variant arm64_v8aRelease ; echo rc=$?
RESOURCE PARITY GATE FAILED: 1 个引用的资源既不在 res/ 里，也没登记为依赖资源
  @style/VideoActionButon
        layout/activity_video_phone.xml:407
        ...
BADGING GATE FAILED: 资源 parity 检查未通过
rc=1
```
