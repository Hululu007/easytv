# ADR-0033：`:gitcloud` 抽出——3 条出边全部用已验证手法反转

- **状态**：已定稿
- **日期**：2026-12-01
- **批次**：T8-21（§6 表格第 7 行，A 线）
- **相关**：ADR-0031（`:update` 的 `:core` 契约手法）、ADR-0030（XML 引用改代码注入）

## Context

`T7-0 §4.2` 把 `gitcloud`(1,646 行 / 29 文件) 列为第二梯队候选，并注明「需要先去环」。
本批先实测出边，判断是否真的需要去环。

### 实测出边：只有 3 条，且都是「能力调用」不是「类型依赖」

```
gitcloud → App          3 处   App.gson()
gitcloud → web          2 处   GitRawUrlResolver.github/cnb
gitcloud → BuildConfig  1 处   BuildConfig.DEBUG
```

`gitcloud → bean` 等此前担心的依赖**不存在**——`gitcloud` 有一整套自己的模型
（`GitRepo`/`GitAccount`/`GitFile`/`GitBranch` 等 20 个类）。

**结论：不需要去环。** 三条出边都是「借一个能力」，不是「共享一个类型」，可以直接反转。

## Decision

三处分别处置：

| 出边 | 处置 | 理由 |
|---|---|---|
| `App.gson()` | 新增 `:core` 的 `JsonHooks` | `App.gson()` 带注册的自定义适配器；用裸 `new Gson()` 会让已持久化的 JSON 读写口径不一致，那是静默的数据兼容缺陷 |
| `GitRawUrlResolver` | **整个类搬进 `:gitcloud`** | 它零 `com.fongmi` 依赖（240 行纯静态 URL 构造），且两个使用方（`GitHubProvider`/`CnbProvider`）都在 `gitcloud` 里。唯一外部使用方是 `web/WebHomeRawAdapter`，加一条 import 即可 |
| `BuildConfig.DEBUG` | 模块启用 `buildFeatures.buildConfig` | library 模块自带 `BuildConfig`，不需要 `:app` 的 |

`app` 侧补两条 import（`WebHomeRawAdapter` → `gitcloud.GitRawUrlResolver`），
`App.attachBaseContext` 注册 `JsonHooks.install(gson())`。

## 结果

```
gitcloud 对 com.fongmi.android.tv.* 的 import:  6 条（App/web/core/BuildConfig）→ 2 条 :core 契约
gitcloud 的 R / databinding 引用:               0
edges:                                          322 → 317（5 条边消失）
bidirectional_pairs:                            22 → 22（gitcloud 不在双向对里）
settings.gradle:                                11 个模块
```

## Alternatives

- **A：`JsonHooks` 不做，直接在 gitcloud 里 `new Gson()`。** 否决：`App.gson()` 注册了
  自定义适配器，裸实例会让已持久化的仓库/账户 JSON 解析口径漂移——这是本轮唯一
  可能**静默破坏用户数据**的选项。
- **B：把 `GitRawUrlResolver` 复制一份到 `:gitcloud` 而不是搬。** 否决：两份副本会各自
  演化，正是主方案 §2.10 批评的模式。搬 + 给唯一外部使用方加 import 更小。
- **C：`BuildConfig.DEBUG` 换成运行时判断（如 `Log.isLoggable`）。** 否决：行为不等价
  （`Log.isLoggable` 依赖系统属性，`DEBUG` 是编译期常量）。模块自带 `BuildConfig` 是
  零风险选项。

## Consequences

- 第 4 个抽出的模块（前三个：`:device`、`:impl`、`:update`）。
- `settings.gradle` 现为 11 个模块：`:app :catvod :chaquo :core :device :exception
  :gitcloud :impl :nodejs :quickjs :update`。
- `GitRawUrlResolver` 从 `web` 包挪到 `gitcloud` 包——这是**包归属的实质变化**，
  不只是命名。它本就是 git 平台的 URL 构造器，放在 `web` 是历史遗留。
- `:core` 新增 `api libs.gson`（`JsonHooks` 的返回类型是 `Gson`，必须 api 传递）。
- `java_lines` 与 `java_files` 基本不变（纯搬迁）；`java_files` 可能 +1（`JsonHooks`）。

## Rollback

`git revert` 本 ADR 的提交：`gitcloud/` 回 `app/src/main/java`、`GitRawUrlResolver`
回 `web` 包、`settings.gradle` 去掉 `:gitcloud`、删 `JsonHooks` 与注册块。
回滚不涉及运行期行为变化（`JsonHooks` 未注册时回落裸 `new Gson()`，与旧代码在
无 `App` 环境下的行为一致）。

## 验证

```
bash gradlew :gitcloud:assembleDebug                          # BUILD SUCCESSFUL
bash gradlew :app:assembleArm64_v8aDebug :app:assembleArmeabi_v7aDebug  # 双 ABI
bash scripts/arch/badging-gate.sh                             # 双 ABI OK
bash scripts/arch/guard.sh                                    # 绿
bash scripts/arch/test-gate.sh                                # 全量
grep -rh '^import com.fongmi' gitcloud/src | grep -v tv.gitcloud | sort -u   # 只有两条 :core
```
