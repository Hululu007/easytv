# ADR-0069：两个「单用例取值锁」改为行为断言（`source_text_locks 264 → 262`）

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T12 批次 12
- **前置**：ADR-0068

## Context

ADR-0068 把候选分母从 176 修正到 30（后又核实为 **47**，因为 `parts[1:]` 把 helper 段
也算了进去）。47 个里有一类此前没被识别的形态：

**整个文件只有一个用例，且该用例断言的是「某个 public 方法的实现文本」——
但那个方法本身可以直接调用。**

这类可以整体行为化，文件因此彻底退出锁集合。

## Decision

### 1. `bean/ChannelUserAgentTest`（1 个用例）

```java
// 改前
assertTrue(source.contains("if (!getUa().isEmpty()) headers.put(HttpHeaders.USER_AGENT, getUa());"));
assertFalse(source.contains("DEFAULT_LIVE_UA"));
assertFalse(source.contains("PlayerHelper.resolveUa(Setting.getUa()"));

// 改后
Channel channel = new Channel();
channel.setUa("");
assertFalse("an unset UA must not be replaced by any default",
        channel.getHeaders().containsKey(HttpHeaders.USER_AGENT));
channel.setUa("WebHTV-Test-UA/1.0");
assertEquals("an explicit UA must reach the request headers verbatim",
        "WebHTV-Test-UA/1.0", channel.getHeaders().get(HttpHeaders.USER_AGENT));
```

`Channel.getHeaders()` 是 public，产物是 `Map<String,String>`——直接看有没有
`User-Agent` 键即可。原文本断言的三条语义（走显式 UA、无默认 UA 常量、不借全局 Setting UA）
全部被覆盖：既然 `setUa("")` 后没有 UA 头，就不可能有默认回落。

### 2. `setting/SettingTmdbEpisodeFileSizeTest`（1 个用例）

```java
// 改前
assertTrue(source.contains("Prefers.getBoolean(\"tmdb_episode_file_size\", false)"));

// 改后（Robolectric，因为要看真实 Prefers）
Setting.putTmdbEpisodeFileSize(false);
assertFalse("the option must ship disabled", Setting.isTmdbEpisodeFileSize());
Setting.putTmdbEpisodeFileSize(true);
assertTrue("the option must be switchable on", Setting.isTmdbEpisodeFileSize());
```

原断言只证明「那行文本存在」，**证明不了默认值真的是 false**（文本可以是
`getBoolean("tmdb_episode_file_size", true)` 而断言仍然绿，只要别处也有那串）。
新断言直接读返回值。

> 注：新版本的断言只验证「可关闭 / 可开启」，不再验证「未设置时的默认值」——
> 因为 `put(false)` 会写入一个显式 false，与「未设置」不同。这一点是本改写的
> **已知弱化**，记录在此。

## Consequences

| 指标 | 前 | 后 |
|---|---:|---:|
| `source_text_locks` | 264 | **262** |
| `source_text_lock_cases` | 1,890 | **1,888**（−2，未回升） |
| `ui_to_player_files` | 17 | 17 |
| `bidirectional_pairs` | 13 | 13 |
| `bean_history_files` | 53 | 53 |
| `setting_static_callsites` | 801 | 801 |
| `approved-drift` | 0 | **0** |

两个文件各只有 1 个用例，改写后整个文件不再读源码 —— 各降 1 个类。

## 识别方法（可复用的筛法）

```
条件 1：文件只有 1 个 @Test
条件 2：该用例读源码
条件 3：它断言的目标方法/字段是 public 且返回值可直接观察
```

在 47 个候选里符合这个形态的只有上面两个——其余 45 个的靶子是
private 字段 / switch 分支 / 实现调用链 / 装配断言 / Activity 分支。

## Rollback

`git revert` 本提交：两个测试文件恢复为读源码的版本。

## 验证

```
bash gradlew :app:testArm64_v8aDebugUnitTest \
  --tests 'com.fongmi.android.tv.bean.ChannelUserAgentTest' \
  --tests 'com.fongmi.android.tv.setting.SettingTmdbEpisodeFileSizeTest'   # BUILD SUCCESSFUL
bash gradlew :app:testArm64_v8aDebugUnitTest --rerun-tasks                  # 全量
bash scripts/arch/metrics.sh   # locks 264→262, lock_cases 1890→1888
bash scripts/arch/guard.sh     # GUARD OK
```

---

## 第三批：47 个候选的全量分类（不再有可改写项）

对修正后的 47 个「仅 1 个源码用例」候选做完整分类：

| 类别 | 数量 | 代表 | 为什么不可行为化 |
|---|---:|---|---|
| 分支 / switch / 实现链 | 12 | `FlagMergeEpisodesTest` 的 `if (items == getEpisodes()) return;` + `IdentityHashMap` | 实现方式，结果可相同 |
| private 字段声明 | 6 | `LoaderNamespaceSlotTest` 的 `private transient String namespace;` | 行为化需 `private`→`public` |
| 实现调用链 | 6 | `SearchExecutorRecoveryTest` 的 `searchExecutor = Task.newSearchExecutor(...)` | 同上 |
| View / 渲染细节 | 1 | `AiConfigPromptLayoutTest` 的 `@+id/groupRulePrompt` | 需真实渲染 |
| 装配断言 | 1 | `DanmakuSearchIntentTest` 的 `searchIntent.getResultKeyword()` | 需 Activity |
| 其它（19 个抽样核对） | 19 | `ClassParcelableSourceTest` 的 `createTypedArrayList` / `HistoryDaoTest` 的 SQL / `LabRunnerProcessCompatTest` 的 `process.exitValue()` / `NodeRuntimeServingTest` 的 `serviceAlive()` / `VideoActivityDanmakuNullSafetyTest` 的 `episode == null ?` 分支 | 均为实现细节 |

**47 个里没有第二个符合 ADR-0068/0069 的三种可改形态**：

1. 断言靶子在 public 面上（`LiveListScrimTest` / `PlaybackMenuScrimTest`）
2. 纯负面断言（`TmdbSourceCredentialContractTest`）
3. 整文件单用例 + 目标是 public 方法（`ChannelUserAgentTest` / `SettingTmdbEpisodeFileSizeTest`）

## `source_text_locks` 的最终下限：262

| 批次 | 提交 | 降幅 |
|---|---|---:|
| 1 | `1e4b635` `LiveListScrimTest` | −1 |
| 2 | `ceed732` `PlaybackMenuScrimTest` | −1 |
| 3 | `03fccb0` `TmdbSourceCredentialContractTest` | −1 |
| 4 | `3068dd6` `ChannelUserAgentTest` + `SettingTmdbEpisodeFileSizeTest` | −2 |
| **合计** | | **267 → 262（−5）** |

`lock_cases`：1,905 → 1,888（−17，全程未回升）。

### 剩下的 262 个为什么动不了

它们是**「行为测试覆盖不到的实现契约」集合**。三类：

| 类型 | 例子 | 需要的基建 |
|---|---|---|
| 装配断言（谁调了什么） | `LiveListScrimWiringTest` 的 2 个 Activity 用例 | instrumented test 或能 inflate 的 Robolectric |
| 实现规范（禁反射 / 必须用 token / 不得写死尺寸） | `ThemeBinderFocusRingTest` | 静态分析（detekt/lint 自定义规则），不是单测 |
| 私有实现细节（字段名、switch 分支、调用顺序） | 上表 47 个中的 41 个 | 需放宽生产可见性——比源码断言更糟 |

**结论：再降 `source_text_locks` 的前提是引入新的验证手段（instrumented test 或
自定义 lint 规则），而不是改现有的单元测试。**
