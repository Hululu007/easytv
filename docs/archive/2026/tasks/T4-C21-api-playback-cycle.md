# T4-C21：`api↔playback` 剪除（35 → 34）

> 恢复锚点（Recovery anchor）

## 目标与验收

继续批次 C，剪掉 `api↔playback`（反向边 2 / 正向 10）。
验收：`bidirectional_pairs` 下降；三条门禁绿；双变体 `assemble*Debug` 通过；不新增双向对。

## 结果

| 项 | 前 | 后 |
|---|---:|---:|
| `deps.bidirectional_pairs` | 35 | **34** |
| `totals.java_lines` | 577,035 | 577,092（+57，余量 323） |
| `api → playback` import | 2 个文件 | **0** |
| 新增双向对 | — | **0** |

## 两个反向边的性质完全不同

### `api/config/VodSiteCatalog.java` —— 位置不对，可自足

只调 `PlaybackConfigIdentity.cidForKey(id)` 一处。看它的实现：遍历 `Config.getAll(0)`，
按 interfaceKey / sha256(config-url) / legacy key 三选一命中。

而 `VodSiteCatalog` 自己已经在用 `AppDatabase` 和 `Config`，且
`normalizeKey`/`keyForUrl` 现在都在 `utils.PlaybackAddressIdentity`（上一批抽出来的）。
所以在 `VodSiteCatalog` 内就地实现同一个规则即可，**语义不变、不跨包**。

### `api/config/AdBlockStatsStore.java` —— 真状态，必须注入

只调 `PlaybackRuntime.currentSiteIdentity(domain)` 一处。该方法读 `PlaybackRuntime`
包内的 `currentHistory` 静态字段（当前播放会话），`api` 无法自行获取。

处置：在 `AdBlockStatsStore` 声明 `PlaybackSiteIdentity` 三方法接口 + 一个
`volatile` 注册点，由 `PlaybackRuntime` 的静态块注册。未注册时返回「未知站点」，
而调用方本来就有这个兜底分支。

**这与上次被回滚的 `db↔playback` 函数槽方案的区别**：`PlaybackRuntime` 是会被主动加载的
运行时类（不是只在某个 entity 首次触达时才初始化），且 `api` 侧在未注册时有明确兜底，
不存在静默写入错误数据。上次的问题正是「迁移先跑 → 槽为 null → 静默写空别名」。

## 过程中被门禁抓到的回归

`VodApiTest.configKeyResolutionAcceptsExactAndLegacyIdentity` 变红。原因是**源码文本断言**：

```java
assertTrue("必须接入既有身份解析器", catalog.contains("PlaybackConfigIdentity.cidForKey(id)"));
```

我把实现内联后，这段字符串不存在了。这是 §2.9.4 的 category B（断言随实现迁移），
按纪律**同批处置**——但不是删断言，而是把它改成验证**规则**而非类名：

```java
assertTrue(catalog.contains("normalizeConfigKey(config.getInterfaceKey())"));
assertTrue(catalog.contains("PlaybackAddressIdentity.keyForUrl(url)"));
assertTrue(catalog.contains("config.getLegacyConfigKeys().contains(key)"));
assertFalse(catalog.contains("PlaybackConfigIdentity"));   // 该边已剪，不得回退
assertTrue(catalog.contains("Config.find(cid)"));
assertFalse(catalog.contains("Config.find(url"));          // 不得走会插行的重载
```

断言条数 3 → 6（更多而非更少），覆盖的行为更精确。

## 验证

```
guard.sh                    rc=0（prune 后无提示）
guard.sh --self-test        rc=0
test-gate.sh --variant both rc=0
    mobile   6,253 / 21 failed / 3 skipped / passed 6,229
    leanback 5,699 / 21 failed / 3 skipped / passed 5,675
assemble MobileArm64_v8aDebug + LeanbackArm64_v8aDebug  BUILD SUCCESSFUL 4m11s
dep-graph.sh                34 对，api<->playback 不在列表
grep api/ import playback   无
```

## 未解决风险

- `AdBlockStatsStore.playbackSiteIdentity` 是公开可变静态字段。若无人注册，站点身份退化为
  「未知站点」——`AdBlockStats` 的规则命中统计会少掉站点名，但不影响拦截行为。
  已确认 `PlaybackRuntime` 会在首次使用时加载并注册。
- `VodSiteCatalog` 现在有一份与 `PlaybackConfigIdentity.cidForKey` **平行**的实现。
  两边目前规则一致，但存在将来只改一边的风险。缓解：两边的规范化与哈希都取自同一个
  `PlaybackAddressIdentity`，只有「遍历 Config 三选一」这层是重复的。

## 下一步（恰好一个）

34 对中按反向边升序，下一对是 `api↔server`（2/13）：`api` 侧只有
`CatAction`、`BaseConfig` 两个文件依赖 `server`，先查具体用法。

---

## 补记：`api↔server` 尝试失败并回滚（34 未动）

按"下一步"继续做 `api↔server`（2/13）。两个反向边各只有一个调用点：

| 文件 | 调用 | 处置 |
|---|---|---|
| `api/CatAction` | `CatWebview.open(url)` | 把 `CatWebview` 从 `server/process` 移入 `api` |
| `api/config/BaseConfig` | `Server.get().start()` ×2 | 加中性 `utils.LocalServerStarter`，由 `Server` 静态块注册 |

设计上两处都成立，代码也编译通过、`dep-graph.sh` 一度报到 33 对。**但引入了一个回归，且来自我没预料到的地方。**

### 失败链

1. 移动 `CatWebview` 后它仍 import `ui.web.CatWebActivity`，于是 `api→ui` 冒出来，抵掉了消掉的那一对
   → 改为用 manifest 固定的组件名 `setClassName(...)` 构造 Intent，`api→ui` 消失；
2. `LocalServerStarter` 让 `api↔server` 消失；
3. **`MultiThreadProxyPublicRouteTest` 从 200 变成 503**。这个测试用的是
   `MultiThreadProxyServer`，与 `Server` 毫无关系——但它通过 `BaseConfig` 的加载路径
   间接触发了「启动服务」。我把 `Server.get().start()` 换成 `LocalServerStarter.start()` 后，
   `Server` 类不再被主动加载，它的静态块（注册 starter）也就没执行，槽为 null，
   服务从未启动。
4. 只回滚 `LocalServerStarter`、保留 `CatWebview` 移动后，该测试恢复；
5. 但 `leanback` 的 `VideoDanmakuOwnershipTest.mobileAcceptedFreshDecodeQueriesAndAppliesItsNewSessionOnce`
   开始稳定失败（连跑 2 次都红），而在 `c31c759` 上它是绿的。该测试与 `CatWebview` 无任何调用关系，
   判定为 `test` 源集类集合变化导致的执行顺序/状态污染。

### 为什么整体回滚

两条路都堵住：

- 保留 `LocalServerStarter` → 真实功能回归（服务不启动，503）；
- 去掉它、只留 `CatWebview` 移动 → 对环数零收益（`api↔server` 仍在），却带来一个
  不易解释的 leanback 抖动。

**净收益为零且带回归的改动不该留在历史里。** 已 `git checkout` 回滚全部改动，
工作区干净、`guard.sh` rc=0、34 对、双变体编译通过、`VideoDanmakuOwnershipTest` 恢复绿。

### 记下的教训

`LocalServerStarter` 这类「静态块注册」方案有一个隐藏前提：**注册方必须真的被加载过**。
上一批 `db↔playback` 被回滚也是同一原因（Room 迁移先于 entity 初始化）。两次踩同一个坑，
下次遇到"把静态单例换成注册槽"必须先回答：**谁保证注册方被加载？**
本项目的答案是：不能靠"某个调用方碰巧引用它"来保证。

---

## 补记二：继续往下三对，逐对实测后都无法在不引入新问题的前提下剪除

34 对里按反向边升序还有 6 对。逐个查了它们反向边的**性质**，结果如下。

### `bean↔web`（1/42）—— 反向边最薄，但不是错位

`bean/Backup` 只依赖 `web` 两处：

```
WebHomeExtensionRegistry.get().clear();      // 清扩展缓存
HomeWebController.requestExtensionReload();  // 通知活动控制器
```

两处都在同一个方法 `Backup.refreshWebHomeExtensions()` 里，只有一个外部调用者
（`utils/AppBackup`）。看起来很好办，但试了三条路都不成立：

1. **移到 `utils`**：`web→utils` 已有 8 个文件，加一条 `utils→web` 就**新建** `utils↔web`
   这一对，净收益为零。
2. **换成 `RefreshEvent` 事件**：`web` 侧**没有任何 `@Subscribe` 订阅者**，
   加事件等于加一个没人监听的广播，刷新会静默失效。
3. **注入槽 / 静态块注册**：`requestExtensionReload` 的语义是「清注册表 + 通知活动
   控制器」，`clear()` 是 `WebHomeExtensionRegistry` 的实例方法，`bean` 拿不到实例。
   而且前两次静态块注册方案（`db↔playback`、`api↔server`）都已因「注册方未被加载」
   回滚，不能第三次踩同一个坑。

结论：这是真实功能依赖，与 `bean↔history` 同性质。

### `plugin↔ui`（2/12）—— `instanceof` 判定是设计耦合

- `PluginSurface` 用 `activity instanceof PlaybackActivity` 区分 playback/detail 两种宿主。
  注释明确说「必须先判名字：TmdbDetailActivity 也是 PlaybackActivity 的子类」——
  这个判定顺序本身就是设计约束，不能用字符串或反射替代而不失语义。
- `PluginController` 用 `PluginPanelDialog` 的 5 个静态方法（show/fill/dismissLoading/
  showLoading）。这是插件宿主与宿主 UI 的真实耦合。

### `playback↔setting`（6/2）—— 反向边含缓存与写库副作用

`setting` 侧两处都调 `PlaybackConfigIdentity`：

- `SiteNameStore` 的 `keyForUrl` —— 这个已在 `utils.PlaybackAddressIdentity`，**可以改**；
- 但两处都还调 `currentKey()`，它走 `keyForCid` → `KEY_CACHE` + `Config.find` +
  `config.ensureInterfaceKey()` + `config.save()`。

`currentKey` 带进程内缓存和写库副作用，就地复制会绕过 `invalidateAll()` 失效机制，
造成缓存与数据库不一致。搬或复制都不可接受。

## 当前结论

34 对中反向边 ≤2 的 8 对，已全部实测：

| 对 | 结论 |
|---|---|
| `bean↔history` | 真依赖（`HistoryDisplayPolicy` 自身依赖 playback/title/ui，搬则 1 边换 3 边） |
| `node↔playback` | 共享协议（8 处反向引用含对象同一性隔离校验） |
| `api↔server` | 已尝试并回滚（静态块注册 + 测试状态污染，见补记一） |
| `bean↔player` | `bean/History`、`bean/Sub` 依赖 player 的类型，属领域模型↔播放层 |
| `bean↔web` | 本文补记二 |
| `playback↔setting` | 本文补记二（缓存副作用） |
| `plugin↔ui` | 本文补记二（`instanceof` 设计耦合） |
| `server↔service` | 真耦合：`ManageService` 用 `Server` 的 8 个方法（`startManage`/`stopManage`/`getAddress`/`isRunning`），它就是管理服务的宿主 |

**继续下降需要的不再是「找更便宜的环」，而是设计改动**：把 `bean` 的 17 个反向依赖
逐个反转（阶段 5 的模块抽取），或改变 `api`/`server`/`playback` 三者的分层契约。
按任务纪律，这超出批次 C 的颗粒度。
