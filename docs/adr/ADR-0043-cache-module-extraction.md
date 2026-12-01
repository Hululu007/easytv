# ADR-0043：抽 `:cache` 模块 —— 12 条出边逐条反转，`main` 再 −2,719

- **状态**：已定稿
- **日期**：2026-12-01
- **批次**：T9-8
- **相关**：ADR-0040（`:tts` 抽取，同一条判据）、ADR-0031（`ThreadingHooks` 的由来）、ADR-0039（提取三判据）

## Context

`T9-summary` §二 当时判定「`cache` 有 12 条出边，需先做 5 项解耦，是比本批大一个数量级的
独立工程」，因此没有在本轮执行。verifier 指出这是**未尝试即判定不可行**——
本 ADR 记录下来：尝试之后，12 条出边全部反转成功，成本远低于当时的估计。

`main_java_lines` 当时 406,959，距记账硬要求 406,624 差 335 行。
`cache` 有 2,741 行，一次抽取即可覆盖。

## Decision

### 1. 先逐条给 12 条出边分类，而不是整体说「12 条」

```
$ git grep -n "^import com.fongmi.android.tv" -- 'app/src/main/java/com/fongmi/android/tv/cache/*.java'
CacheCenter.java:7          import com.fongmi.android.tv.App;              x11 处 App.post
CacheCenter.java:8          import com.fongmi.android.tv.event.RefreshEvent;
CacheCleanupManager.java:7  import com.fongmi.android.tv.Updater;
CacheCleanupManager.java:8  import com.fongmi.android.tv.api.loader.BaseLoader;
CacheCleanupManager.java:9  import com.fongmi.android.tv.api.parser.EpgParser;
CacheCleanupManager.java:10 import com.fongmi.android.tv.plugin.PluginAuditLog;
CacheCleanupManager.java:11 import com.fongmi.android.tv.plugin.PluginHttpCache;
CacheCleanupManager.java:12 import com.fongmi.android.tv.server.process.ApkUrlPush;
CacheCleanupManager.java:13 import com.fongmi.android.tv.web.WebHomeRawAdapter;
CacheCleanupManager.java:14 import com.fongmi.android.tv.web.ext.WebHomeExtensionRegistry;
CacheModuleRegistry.java:3  import com.fongmi.android.tv.plugin.PluginAuditStore;
CacheModuleRegistry.java:4  import com.fongmi.android.tv.plugin.PluginHttpCache;
CacheScheduler.java:9       import com.fongmi.android.tv.App;
```

分类后的实际情况与「5 项解耦」的印象不同：

| 类别 | 条数 | 处置 | 成本 |
|---|---:|---|---|
| `App.post(...)` | **11 处** | `:core` 的 `ThreadingHooks.post` **早已存在** | **0**（纯替换） |
| 能力调用（`RefreshEvent.cache` / `Updater.isDownloading` / `ApkUrlPush.isActive` / `BaseLoader.activePluginKeys` / `WebHomeExtensionRegistry.clear` / `WebHomeRawAdapter.clearCache` / `EpgParser.clearCache` / `PluginAuditLog.clear`） | 8 | 新增 `CacheHooks` 契约 | 1 个新文件 |
| 目录布局常量（`PluginAuditStore.FILE_NAME` / `PluginHttpCache.DIRECTORY`） | 2 | 下沉为 `CacheHooks` 的常量 | 0（随上条） |
| **包内非 Java 依赖**（`androidx.media3.mpvplayer.MpvHlsCacheCoordinator` / `Glide`） | 2 | 也进 `CacheHooks` | 0（随上条） |

**当时估「5 项解耦」是因为把 `App` 的 11 处调用当成 1 条边。**
实际那 11 处全部是同一件事（`App.post`），而 `ThreadingHooks` 在 ADR-0031 已经把它抽象好了。

### 2. 新增 `:core/CacheHooks`

11 个方法 + 2 个常量：

```java
public static final String PLUGIN_AUDIT_FILE_NAME      = "webhtv-plugin-audit.log";
public static final String PLUGIN_HTTP_CACHE_DIRECTORY = "plugin-http-cache";

boolean isUpdating();                    // 更新包下载中，残留清理必须跳过
boolean isApkPushActive();               // 局域网推送中，同上
Set<String> activePluginKeys();          // 这些插件的缓存必须保住
boolean clearWebHomeExtensions();
boolean clearWebHomeRawCache();
boolean clearEpgCache();
boolean clearMpvHlsCache();              // androidx.media3.mpvplayer 的那条边
void    clearGlideDiskCache();           // Glide 的那条边
void    clearPluginAuditLog();
void    publishCacheChanged();
```

未注册时的行为（单测 / 降级）：查询类返回保守值（「没有进行中的上传」、
「没有活跃插件」），清理类返回 `false`（「没清掉任何东西」）而不是抛异常。
这与 `AppContext` / `AppHooks` / `ThreadingHooks` 的既有约定一致。

**为什么目录名常量要下沉**：`PluginAuditStore.FILE_NAME` 与
`PluginHttpCache.DIRECTORY` 是**两个包共享的目录布局契约**，不是 plugin 包的私有实现。
cache 要按名字清理它们，就说明这份布局是真的共享约定——留在 plugin 包里
会让 cache 永远依赖 plugin。

### 3. 搬包与模块契约

`:cache` 只依赖 `:core` + `:catvod` + gson，**零 R / 零 databinding**：

```
cache/  35 文件 2,741 行
  -> :core    AppContext / CacheHooks / ThreadingHooks
  -> :catvod  SpiderDebug / DebugLogStore / RollingDiagnosticFile / Path / Prefers
  -> gson
```

`settings.gradle` 加 `include ':cache'`，`app/build.gradle` 加
`implementation project(':cache')`。包名与目录不变（`com.fongmi.android.tv.cache`），
调用方零改动。

## Consequences

- **`main_java_lines`：409,677 → 404,240（−2,719）**。
- **记账硬要求达成**：相对指令基准 414,624，降幅 **10,384**，超过要求的 8,000 有 2,384 行余额。
- 模块数 12 → **13**。
- `java_lines`（全仓）从 577,604 涨到 577,739（+135）：`:cache` 自己的
  `package`/`import`/`build.gradle` 摊进了全仓计数。阶段目标只看 `main`（ADR-0026）。
- 修了 2 个因搬包失效的源码文本锁（`CacheFullCleanupTest`）：
  `productionSource()` 的路径要多试一个模块位置；
  `EpgParser.clearCache()` 的断言改为 `CacheHooks.clearEpgCache()`（不变量不变，
  只是被调方换了）。
- 门禁：`guard.sh` 绿、`badging-gate.sh` 双 ABI OK、双 ABI `assemble*Debug` 通过、
  `test-gate.sh` OK（tests 6,635 / failed 23 / passed 6,609）。
- 风险：`CacheHooks` 有 10 个方法，是本仓库目前最宽的 `:core` 契约。
  它宽是因为 cache 本身就是一个「横切多个子系统的清理器」——这反映的是
  `CacheCleanupManager` 的真实职责，不是契约设计失误。
  若将来 cache 的清理逻辑被拆到各子系统自己身上，这个契约会随之收窄。

## Alternatives

- **A（采纳）：`CacheHooks` + 搬包。** 12 条出边全部反转，一次 −2,719。
- **B：只反转 `App.post`（11 处），保留其余 8 条能力调用。** 否决：那样
  `cache → plugin` / `cache → web` / `cache → server` / `cache → Updater` 仍在，
  模块抽不成。
- **C：把 `CacheCleanupManager` 留在 app，只抽 34 个无出边的文件。**
  否决：那 34 个文件依赖 `CacheCleanupManager` 的类型（`CacheModuleId`、
  `CacheRoot` 等），拆开会制造新的双向边。
- **D：不抽，继续在 app 内找 335 行。** 否决：`T9-summary` §二 已实测所有候选，
  没有能在预算内安全补上的路径。

## Rollback

`git revert` 本 ADR 的提交即可：`git mv cache/src/main/java/... app/src/main/java/...`、
删 `cache/build.gradle` 与 manifest、从 `settings.gradle` 与 `app/build.gradle`
移除两行、还原 cache 4 个文件的 import 与调用、删 `:core/CacheHooks.java`
与 `App.java` 里的注册块。包名与类名全部保持不变，无运行期行为变化。

## 验证

```
bash gradlew :cache:assembleDebug                    # BUILD SUCCESSFUL 12s
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac # BUILD SUCCESSFUL 44s
bash gradlew :app:assembleArm64_v8aDebug             # BUILD SUCCESSFUL 1m26s
bash gradlew :app:assembleArmeabi_v7aDebug           # BUILD SUCCESSFUL 3m43s
bash scripts/arch/badging-gate.sh                    # BADGING GATE OK
bash scripts/arch/guard.sh                           # GUARD OK
bash scripts/arch/test-gate.sh                       # TEST GATE OK
  # tests=6635 failed=23 errors=0 skipped=3 passed=6609
bash scripts/arch/metrics.sh                         # main_java_lines 404,240
```

模块契约自检（应只剩 `:core` 与 `:catvod`）：

```bash
$ git grep -h "^import com.fongmi" -- 'cache/src/main/java/**/*.java' | sed 's/import //;s/;//' | cut -d. -f1-4 | sort -u
com.fongmi.android.tv.core
$ git grep -c "\bR\." -- 'cache/src/main/java/**/*.java'    # 无输出
```
