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
