# ADR-0031：`:update` 抽出——用 `ThreadingHooks` / `GithubRewrite` 反转 3 条出边

- **状态**：已定稿
- **日期**：2026-12-01
- **批次**：T8-17（§6 表格第 5 行，A 线）
- **相关**：ADR-0028（`:impl`）、ADR-0030（`player → ui` 归零）、`T7-0 §4.2`

## Context

`T7-0 §4.2` 把 `ai`(739) / `impl`(266) / `update`(795) / `gitcloud`(1,646) / `theme`(5,571)
列为第二梯队。`impl` 已在 ADR-0028 抽出。本轮在 `ai` 与 `update` 之间选了 `update`。

### 为什么不是 `ai`

`ai` 只有 2 个文件、739 行，看似更小，但它对 `bean.AiConfig` 的依赖是**语义级**的：

| 用到的成员 | 次数 |
|---|---:|
| `AiConfig.sanitize()` | 6 |
| `AiConfig.PROTOCOL_OPENAI_CHAT` / `_ANTHROPIC_MESSAGES` / `_GEMINI_NATIVE` / `_OPENAI_RESPONSES` | 12 处 `case`/`equals` |
| `AiConfig.getProtocol()` / 其余 getter | 10+ |

要断开它，得把 `AiConfig` 的**协议常量与 `sanitize()` 语义**一起下沉到 `:core`——
那是 516 行实体的一部分，且这些常量被 `setting`/`ui` 也引用。泛型化在这里不适用
（泛型能消掉「类型参数」，消不掉「静态常量与行为」）。

### `update` 的三条出边都是「能力调用」，可以反转

| 出边 | 用法 | 数量 |
|---|---|---:|
| `update → App` | `App.post(Runnable)` | 6 |
| `update → utils.Task` | `Task.submit(Runnable)` | 2 |
| `update → utils.GithubProxy.Config` | `Config.rewrite(String)` | 2 |

三者都是「下层需要的某个能力」，不是类型依赖。

## Decision

在 `:core` 新增两个契约：

```java
// ThreadingHooks —— 主线程投递 + 后台任务提交
public final class ThreadingHooks {
    public interface Impl { void post(Runnable r); Future<?> submit(Runnable t); }
    public static void post(Runnable r);      // 未注册时同步执行
    public static Future<?> submit(Runnable t); // 未注册时返回 null
}

// GithubRewrite —— GitHub 地址改写（有状态配置对象，不做全局注册）
public interface GithubRewrite { String rewrite(String url); }
```

改造：

- `HttpUpdateTransfer` / `OciUpdateTransfer`：`App.post(...)` → `ThreadingHooks.post(...)`，
  `Task.submit(...)` → `ThreadingHooks.submit(...)`；
- `UpdateRoutePlanner`：形参 `GithubProxy.Config` → `GithubRewrite`；
- `GithubProxy.Config` 实现 `GithubRewrite`（它本来就有 `rewrite(String)`）；
- `App.attachBaseContext` 注册 `ThreadingHooks.Impl`（转调 `App.post` / `Task.submit`）。

然后把 `app/src/main/java/com/fongmi/android/tv/update/` 整体移入 `:update` 模块，
`update/build.gradle` 依赖 `:core` + `:catvod`（`utils.Path`）+ okhttp + gson。

## 结果

```
update 对 com.fongmi.android.tv.* 的 import:  3 条包依赖 → 2 条模块依赖（都是 :core）
update 的 R / databinding 引用:               0
bidirectional_pairs:                          22 → 22（update 本就不在双向对里）
edges:                                        324 → 322（update→App、update→utils 消失）
java_files:                                   2,693 → 2,695（+2：两个新契约）
java_lines:                                   577,694 → 577,768（+74）
```

## Alternatives

- **A：从 `ai` 开始。** 否决，理由见 Context：要动 `AiConfig` 的 516 行实体与 4 个跨包引用的协议常量，超出「可回滚单批」。
- **B：只反转 `App.post`，保留 `utils` 依赖。** 不够——`update` 仍 import `utils.Task`/`utils.GithubProxy`，无法独立成模块。
- **C：把 `Task`/`GithubProxy` 下沉到 `:core`。** 过度：`Task` 有线程池与调度语义、`GithubProxy` 有网络与配置解析，都不属于 core 的「零依赖」定位；只抽它们被用到的那**一个方法**（`submit` / `rewrite`）更贴合。

## Consequences

- 第 3 个抽出的模块（前两个是 `:device`、`:impl`），`settings.gradle` 现为 10 个模块：
  `:app :catvod :chaquo :core :device :exception :impl :nodejs :quickjs :update`。
- `ThreadingHooks.post` 在未注册时**同步执行**——这是刻意的：`update` 的调用点都在
  已有线程上，同步执行等于「不切换」，不会引入可见行为差异；单测因此也不需要
  Robolectric 主线程。
- `GithubRewrite` 没有全局注册——它是有状态的配置对象，由调用方持有并直接传入。
  如果将来 `update` 内部需要自己取当前配置，那时才考虑加注册。
- `bidirectional_pairs` 不变（22）。`update` 从来不在那 22 对里——这个模块的价值是
  降低 `app` 的体量与 `App`/`utils` 的静态耦合，不是改依赖对计数。

## Rollback

`git revert` 本 ADR 的提交：`update/` 目录回 `app/src/main/java`、`settings.gradle`
去掉 `:update`、删掉 `ThreadingHooks`/`GithubRewrite` 与 `App` 的注册块。
回滚不涉及运行期行为变化（两个契约的未注册路径与改动前等价）。

## 验证

```
bash gradlew :update:assembleDebug                            # BUILD SUCCESSFUL
bash gradlew :app:assembleArm64_v8aDebug :app:assembleArmeabi_v7aDebug  # 双 ABI
bash scripts/arch/badging-gate.sh                             # 双 ABI OK
bash scripts/arch/guard.sh                                    # 绿
bash scripts/arch/test-gate.sh                                # 全量
grep -rh '^import com.fongmi' update/src | sort -u            # 只有两条 :core
```
