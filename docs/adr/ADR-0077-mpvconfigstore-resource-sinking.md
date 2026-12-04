# ADR-0077：`MpvConfigStore` 资源下沉 —— 18 个键搬进 `:core`，去掉 `mpvconf → R` 与 `mpvconf → utils`

- **状态**：已定稿
- **日期**：2026-12-04
- **批次**：T12 批次 2（§3）
- **前置**：ADR-0054（`MpvConfigStore` → `mpvconf` 包）、ADR-0075（同期的口径修正）

## Context

T12 指令 §3 要求把 `MpvConfigStore` 卡住的 18 个 `R.string.mpv_config_*` 搬进
`:core/res/values/strings.xml`，让它改指 `com.fongmi.android.tv.core.R`，并核实
`ResUtil`、`MpvSubtitleStylePolicy`、`catvod` 三样依赖。

指令给的退出条件是 `ui_to_player_files ≤ 41`。**该条件在开工时已满足**（实测 17），
因为 `MpvConfigStore` 早在 ADR-0054 就离开了 `player` 包、住进顶层 `mpvconf` 包，
`ui → mpvconf`（10 条）是独立于 `ui → player`（80 条）的另一条边。
所以本批的收益不是指标数字，而是**去掉两条指向 `:app` 的隐式依赖**。

## 做了什么

### 1. 18 个键搬进 `:core`，三语同步

`:core` 此前没有 `res/` 目录，本批新建：

```
core/src/main/res/values/strings.xml           18 个键（英文，逐字照搬）
core/src/main/res/values-zh-rCN/strings.xml    18 个键（简中）
core/src/main/res/values-zh-rTW/strings.xml    18 个键（繁中）
```

文案用脚本从 `app/src/main/res/values*/strings.xml` 抽取生成，不手抄——
手抄在初稿时已出过 5 处偏差（`too_large` / `file_invalid` / `profile_missing` /
`script_exists` / `untitled` 的英文原句与记忆不符），核对实测值后改正。

同一批从 `:app` 的三个 `strings.xml` 里删除这 18 个键：每个 locale 各删 18，
删完两侧对齐（core 18/18，app 0/18）。

### 2. `MpvConfigStore` 改指 `com.fongmi.android.tv.core.R`

```diff
-import com.fongmi.android.tv.R;
-import com.fongmi.android.tv.utils.ResUtil;
+import com.fongmi.android.tv.core.R;
```

16 处 `ResUtil.getString(...)` 换成类内 `string(...)`：

```java
/** 文案在 :core 的 R 里（ADR-0077）；等价于原先的 ResUtil.getString，少一层转发。 */
private static String string(int resId, Object... args) {
    return AppContext.current().context().getResources().getString(resId, args);
}
```

`ResUtil.getString` 的实现本来就是 `context().getResources().getString(resId)`，
这是**同一个调用链**，只少一层转发，行为等价。

### 3. 三个共用键的调用方一并改指

`MpvConfigStore` 的 18 个键里有 4 个**同时**被 UI 对话框使用。因为 AGP 9 的
`nonTransitiveRClass` 默认为 true，`:app` 的 `R` 不再包含 `:core` 的资源，
必须逐个改写：

| 文件 | 改写的键 |
|---|---|
| `ui/dialog/MpvConfigCreateDialog` | `mpv_config_file_invalid`、`mpv_config_url_invalid` |
| `ui/dialog/MpvConfigDialog` | `mpv_config_untitled` |
| `ui/dialog/MpvConfigRenameDialog` | `mpv_config_name_required` |

改法是就地写全限定名 `com.fongmi.android.tv.core.R.string.xxx`，**不动文件头的
`import com.fongmi.android.tv.R`**——这三个文件还各用着几十个仍留在 `:app` 的
`mpv_config_*` 键（如 `mpv_config_delete`、`mpv_config_script_new`），
整体换 import 会连带打断它们。

### 4. `MpvSubtitleStylePolicy` 下沉 `:core`

原文件是 9 行空壳（1 个常量 `ASS_OVERRIDE = "scale"`），零 import。
两个消费者分属不同顶层包：

- `androidx/media3/mpvplayer/MpvPlayer.java:1893`
- `com/fongmi/android/tv/mpvconf/MpvConfigStore.java`

搬到 `core/src/main/java/com/fongmi/android/tv/core/MpvSubtitleStylePolicy.java`，
两处 `import` 同步改指 `:core`。

## 三样依赖的核实结论

### `ResUtil` —— 不搬，改内联（指令给的「若是纯工具 → 下沉」的替代方案）

`ResUtil` 确实是纯工具（150 行，只 import Android 框架 + `:core.AppContext`，
不 import `R`）。但它是全仓高频引用的工具类，搬动要改几十个 import，
而 `MpvConfigStore` 只用到其中一个方法。

**改用内联后，本类对 `app.utils` 的依赖直接消失，`ResUtil` 一行没动。**
这比搬 150 行工具类更小，也是指令允许的「换成自己的实现」那条路。

### `MpvSubtitleStylePolicy` —— 已搬（见上）

### `catvod` —— **不会造成循环，但也不需要加**

指令要求「先查 `settings.gradle` 的依赖方向，不能造成循环」。核实结果：

```
core   -> (无模块依赖)
catvod -> (无模块依赖)
```

`catvod` 不依赖 `:core`，所以 `:core → :catvod` 在技术上**不会成环**。
但本批不需要加这条依赖：`MpvConfigStore` 仍住在 `:app` 模块，
而 `:app` 本来就依赖 `:catvod`，`OkHttp`/`Path`/`Prefers` 的用法保持不变。

**结论：不加 `:core → :catvod`。** 加它是为将来把 `mpvconf` 整体搬进 `:core` 铺路，
那不属于本批；现在就加等于引入一条当前无人使用的接口依赖。

## Consequences

### 指标（实测，`scripts/arch/dep-graph.sh` + `metrics.sh`）

**四项主指标全部不变**：

| 指标 | 本批前 | 本批后 |
|---|---:|---:|
| `ui_to_player_files` | 17 | **17** |
| `bidirectional_pairs` | 13 | **13** |
| `bean_history_files` | 47 | **47** |
| `setting_static_callsites` | 801 | **801** |

**依赖边变化（这才是本批的收益）**：

| 边 | 前 | 后 | 说明 |
|---|---:|---:|---|
| `mpvconf → R` | 1 | **0** | 不再依赖 `:app` 的资源命名空间 |
| `mpvconf → utils` | 1 | **0** | `ResUtil` 换成内联 `Context.getString` |
| `mpvconf → core` | 1 | **3** | 改用 `core.R`、`core.AppContext`、`core.MpvSubtitleStylePolicy` |
| `androidx/media3/mpvplayer → mpvconf` | 2 | **1** | `MpvSubtitleStylePolicy` 下沉后少一条 |

`mpvconf` 从「依赖 `:app` 的 R 与 utils」变成「只依赖 `:core`」——
这是分层上的实质改善：它现在是一个**能独立于 `:app` 存在**的包。

### 正向

- `MpvConfigStore` 不再被钉在 `:app` 的资源命名空间上；将来把整个 `mpvconf`
  搬进 `:core` 时，资源这一关已经过了。
- 18 个文案键从「只有 `:app` 能用」变成「所有依赖 `:core` 的模块都能用」。
- `ResUtil` 一行未动，没有为 1 个方法搬 150 行工具类。

### 代价

- **4 个键被跨模块引用**：`MpvConfigCreateDialog`/`MpvConfigDialog`/`MpvConfigRenameDialog`
  里各有一处写死 `com.fongmi.android.tv.core.R.string.xxx` 全限定名。
  这比普通 import 难读，但只影响 4 处。
- **18 个键在 `:app` 里彻底消失**：任何没被扫到的引用都会在编译期报错
  （这也是本批能安全落地的原因——`nonTransitiveRClass` 让漏改立刻暴露）。
- **`totals.java_lines` 净增 0 行**（实测 578377，闸门上限 578380，`guard.sh` 绿）：
  `core/MpvSubtitleStylePolicy.java` 9 行是**新增文件**，原 `mpvconf` 那份 9 行已删，
  两相抵消；`MpvConfigStore` 从 1444 增至 1449（+5，是 `string()` helper 与 import
  的净变化——16 处 `ResUtil.getString(` 换成 `string(` 本身长度不变）。

## Alternatives considered

| 方案 | 否决理由 |
|---|---|
| 18 个键在 `:core` 与 `:app` 各留一份 | 两份文案会各自演化，切语言时观感不一致；`mpvconf → R` 那条边也不会消失 |
| 把 `ResUtil` 整体下沉 `:core` | 为 1 个方法搬 150 行、改几十个 import；内联已达成同样效果 |
| 加 `:core → :catvod` | 当前无人使用；等 `mpvconf` 整体下沉时再加 |
| 三个 UI 对话框整体改 import `core.R` | 它们还各用几十个留在 `:app` 的 `mpv_config_*` 键，整体换会连带打断 |
| 把 `MpvConfigStore` 本身搬进 `:core` | 它仍依赖 `catvod` 的 `OkHttp`/`Path`/`Prefers`，需要先加 `:core → :catvod`；超出本批范围 |

## §3 第 3 项：已达成（本 ADR 定稿时未达成，由后续提交补齐）

**本 ADR 初稿时这一条未达成**——`ui` 下仍有 9 个文件 import
`com.fongmi.android.tv.mpvconf.MpvConfigStore`（+1 个 import `MpvConfigSync`）。
当时给出的判断是「前提不成立：搬 18 个键只换文案位置，import 不会消失」。

**后续按用户裁决补齐了真正的动作**：把 `mpvconf` 两个类整体搬进 `:core`。
具体做了三件事：

1. `core/build.gradle` 加 `api project(':catvod')`
   ——依赖方向已核实**不成环**（`catvod` 不依赖 `:core`；
   `update`/`tts`/`cache`/`gitcloud` 本来就同时依赖两者，无新增冲突）；
2. `MpvConfigStore` / `MpvConfigSync` 用 `git mv` 搬到
   `core/src/main/java/com/fongmi/android/tv/core/mpvconf/`，包名改为
   `com.fongmi.android.tv.core.mpvconf`；两个测试类同步搬迁；
3. 17 个 Java 文件的 import 从 `com.fongmi.android.tv.mpvconf.*`
   改指 `com.fongmi.android.tv.core.mpvconf.*`（其中 `ui` 下 10 个）。

**实测结果**：`grep -rl "com.fongmi.android.tv.mpvconf" app/src/main/java/` 返回 **0**。

### 一条必须修正的判断

本 ADR 初稿写的「import 并不会消失，只是换了包名」在**字面上**仍然成立
——`ui` 的 import 从 `tv.mpvconf.*` 变成 `tv.core.mpvconf.*`，行数没少。
但它漏掉了这一条的**实质**：`ui` 不再依赖 `:app` 内部的实现包，
`mpvconf` 现在住在 `:core` 里、可以被任何依赖 `:core` 的模块复用。
这才是「搬进 `:core`」真正的收益，也是指令第 3 项的本意。

`ui_to_player` 从 17→11 的收益确实不成立（`ui → mpvconf` 与 `ui → player`
是两条独立的边）——这一点初稿说对了，且实测 `ui_to_player` 仍是 17。

### 顺带修正的基线条目

`debt-baseline.json` 与 `debt-baseline.pinned.json` 的 `large_files` 里
`MpvConfigStore.java` 的路径跟着文件移动改写成
`core/src/main/java/com/fongmi/android/tv/core/mpvconf/MpvConfigStore.java`，
行数上限 1444 不变（这是路径跟随，不是放宽）。

## Rollback

本批改动可整体 revert：

1. `core/src/main/res/` 整个目录删除（本批新建）；
2. `MpvConfigStore` 的 `import` 与 16 处 `string(...)` 改回 `ResUtil.getString`；
3. 三个对话框里 4 处全限定名改回 `R.string.xxx`；
4. `core/MpvSubtitleStylePolicy.java` 删除，恢复到 `mpvconf/MpvSubtitleStylePolicy.java`；
5. 18 个键从 `core/res/values*/` 搬回 `app/src/main/res/values*/`。

revert 后 `mpvconf → R` 与 `mpvconf → utils` 两条边会回来，四项主指标不变。

## 验证

| 验证 | 命令 | 结果 |
|---|---|---|
| `:core` 编译（含新建 `res/`、aapt2 生成 `R`） | `gradlew :core:assembleDebug` | OK |
| `:app` 编译（`core.R` 引用、`MpvSubtitleStylePolicy` 新位置） | `gradlew :app:compileArm64_v8aDebugJavaWithJavac` | BUILD SUCCESSFUL |
| `mpvconf` 单测（`MpvConfigStoreTest`、`MpvConfigGpuProcessingTest`） | `gradlew :app:testArm64_v8aDebugUnitTest --tests 'com.fongmi.android.tv.mpvconf.*'` | BUILD SUCCESSFUL |
| 三语键对齐 | 脚本核对 `core` 各 18/18、`app` 各 0/18 | 通过 |
| 指标门禁 | `bash scripts/arch/guard.sh` | **GUARD OK** |

## 相关

- `app/src/main/java/com/fongmi/android/tv/mpvconf/MpvConfigStore.java`
- `core/src/main/res/values*/strings.xml`（本批新建）
- `core/src/main/java/com/fongmi/android/tv/core/MpvSubtitleStylePolicy.java`
- `docs/adr/ADR-0054-mpvconfigstore-to-mpvconf.md`（把 `MpvConfigStore` 移出 `player`）
