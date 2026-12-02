# ADR-0051：`SettingSource` / `SettingValues` 下沉 `:core`，接口改为注册式

- **状态**：已定稿
- **日期**：2026-12-02
- **批次**：T10-6（批次 2 续）
- **相关**：ADR-0008（`Setting` 门面化）、ADR-0049（`SettingValues` 的由来）、ADR-0033（`JsonHooks` 同一模式）、ADR-0048（本批第一对）

## Context

`setting ↔ utils` 是一对双向依赖（`setting → utils` 8 条、`utils → setting` 3 条）。
按指令「先做出边最少的那几对」，这对的较小边是 2（`utils → setting` 的
`SettingSource` / `BackgroundPlaybackPolicy` / `PlayerSetting`）。

`utils → setting` 的 3 条 import 里，**`SettingSource` 与 `SettingValues` 本来就不是
`setting` 包的私有资产**：

- `SettingSource` 是一个**纯接口**（`getString`/`getInt`/… 8 个方法 + `current()`），
  被 `utils` / `playback` / `cache` / `player` 等多个下层包当作契约使用；
- `SettingValues` 是 43 个**不可变 int 常量**，零依赖。

它们留在 `setting` 包里，等于让「契约的定义方」成为「契约的消费方」——
这正是 ADR-0008 当初建 `SettingSource` 想解决、但只解决了半个的问题。

## Decision

### 1. 两个类型搬到 `:core/setting`

```
core/src/main/java/com/fongmi/android/tv/core/setting/SettingSource.java
core/src/main/java/com/fongmi/android/tv/core/setting/SettingValues.java
```

77 个文件的 import 从 `com.fongmi.android.tv.setting.*` 改为
`com.fongmi.android.tv.core.setting.*`（纯文本替换，编译器全量兜底）。

### 2. `SettingSource.current()` 改为注册式

**这是本 ADR 的核心决策。** 原实现的 `Holder` 硬编码了实现：

```java
final class Holder {
    private static final SettingSource SOURCE = new SharedPrefsSettingSource();
}
```

搬到 `:core` 后这行**编译不过**——`SharedPrefsSettingSource` 在 `setting` 包
（`:app` 内），`:core` 引用它会造 `:core → :app` 的循环。

改为与 `AppContext` / `CacheHooks` / `ThreadingHooks` 同一模式：

```java
static SettingSource current() {
    SettingSource value = Holder.SOURCE;
    return value != null ? value : Holder.FALLBACK;
}

static void install(SettingSource source) { Holder.SOURCE = source; }
```

`App.attachBaseContext` 里注册真实实现：

```java
SettingSource.install(new SharedPrefsSettingSource());
```

**未注册时的行为**：`FALLBACK` 是一个空实现——读返回调用方给的默认值、写忽略。
它只覆盖「`:app` 尚未注册」的窗口（单测、Application 构造极早期）。
真实运行期一定先注册，因此不会读到空值。

### 3. `SharedPrefsSettingSource` 改为 public

它原先同包可见（`final class`），现在 `App` 要实例化它，故改为 `public final class`。

### 4. 契约测试随语义更新

`SettingSourceContractTest.sharedPrefsImplementationIsTheOnlyOne` 原本断言
「接口只有**一个**静态入口（`current`）」。加了 `install()` 后这条红。

**没有删掉这条断言，而是把它收紧成白名单**：

```java
assertEquals("SettingSource must expose exactly current() and install() as static entry points",
        List.of("current", "install"), statics);
```

原意图（「阻止接口随便长静态方法」）完整保留，只是把 `install()` 作为新契约显式登记。

## Alternatives

- **A（采纳）：下沉 + 注册式。** 契约归 `:core`，实现由 `:app` 注册。
- **B：只下沉 `SettingSource`，让 `Holder` 继续 new 实现。** 否决：编译不过
  （`:core → :app` 循环）。
- **C：不下沉，把 `utils` 里的 `SettingSource` 引用改成传参注入。** 否决于本批：
  那些调用点是静态方法（`EpisodeTitleCompact` / `TmdbLanguagePolicy`），
  改成构造注入会波及它们的全部调用方，规模远超「断 1 条边」。
- **D：把 `SharedPrefsSettingSource` 也搬进 `:core`。** 否决：它依赖
  `android.content.SharedPreferences` 与 `Prefers`（`catvod`），
  `:core` 引 `catvod` 会加深依赖链；而且它是**实现**，实现留在 `:app` 是对的。

## Consequences

- `:core` 新增 `core.setting` 子包（2 个文件）。
- 77 个文件的 import 路径变更；编译器全量验证通过。
- `setting_static_callsites` / `setting_static_files` **不变**（801 / 123）——
  本批改的是**归属**，不是调用点数量。
- `bidirectional_pairs`：本批开始时 21，`dlna ↔ service` 断开后 **→ 20**；
  `setting ↔ utils` 仍在（`PiP` 还引用 `PlayerSetting` / `BackgroundPlaybackPolicy`，
  `setting → utils` 仍有 8 条）。
- 风险：`FALLBACK` 空实现是一个**静默降级**——若某天 `install()` 没被调用，
  所有偏好读都会拿到默认值，表现为「设置全部失效」而不是崩溃。
  这是刻意选择（崩溃更糟），但值得记在这里：**排查「设置不生效」时先查 `install()` 是否执行**。

## Rollback

`git revert` 本 ADR 的提交即可：两个文件搬回 `setting` 包、77 个文件 import 复原、
`Holder` 恢复 hard-coded 实现、去掉 `install()`、`SharedPrefsSettingSource` 恢复包私有、
契约测试恢复单白名单。无运行期行为变化。

## 验证

```
bash gradlew :core:assembleDebug                          # BUILD SUCCESSFUL
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac      # BUILD SUCCESSFUL 4m35s
bash gradlew :app:compileArm64_v8aDebugUnitTestJavaWithJavac  # BUILD SUCCESSFUL
bash gradlew :app:testArm64_v8aDebugUnitTest --tests 'com.fongmi.android.tv.setting.*'
                                                          # BUILD SUCCESSFUL (266 tests)
bash scripts/arch/guard.sh                                # GUARD OK
bash scripts/arch/dep-graph.sh
  bidirectional_pairs: 20      # 21 → 20（dlna↔service 断开）
  ui_to_player_files:  47
bash scripts/arch/metrics.sh
  setting_static_callsites: 801
  setting_static_files:     123
```
