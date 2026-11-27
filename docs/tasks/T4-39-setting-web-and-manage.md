# T4-39：批次 2.1 第二刀——`web` 全包 + `server.process.Manage`（562 → 549）

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

阶段 3 的收尾条件「`setting_static_callsites` 关闭」需要批次 2.1 完成。
本批按 `SettingKeys` 自己规定的节奏（「其余键随各自包的迁移批次逐步登记，
不一次性搬运」）继续推进：整包迁 `web`，再处理最大单文件 `server/process/Manage`。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| `offenders.setting_static_callsites` | 逐批下降 | **573 → 549**（本批 -24） |
| `offenders.setting_static_files` | 逐批下降 | **110 → 105** |
| `totals.java_lines` | 只减不增（对照基线） | 基线 577,102 → **577,091**（-11） |
| `totals.java_files` | ≤2701 | 2700 |
| `deps.bidirectional_pairs` | ≤20 | **20**（保持） |
| `app_get_files` / `approved-drift` | 0 / 0 条 | **0 / 0**（保持） |
| `guard.sh` / `--self-test` | rc=0 | rc=0 / rc=0 |
| `test-gate` 双变体 | rc=0 | rc=0（mobile 6,229 过 / leanback 6,041 过） |
| 双变体 `assemble*Debug` | 通过 | mobile 0m13s / leanback 0m14s |

## 三、`web` 包：9 处全迁完，该包归零

`web` 的 9 处 `Setting.*` 调用**全是同一个读取器** `isWebHomeFullscreen()`：

```
HomeWebController.java    5 处
WebHomeChromeStartup.java 4 处
```

它的实现是 `Prefers.getBoolean("web_home_fullscreen", true)` 的一行包装。

1. 在 `SettingKeys` 登记 `WEB_HOME_FULLSCREEN = "web_home_fullscreen"`
   （键名与默认值逐字照抄，符合红线 §8.1）；
2. 两文件改为 `SettingSource.current().getBoolean(SettingKeys.WEB_HOME_FULLSCREEN, true)`；
3. 两个文件的 `Setting.` 引用**全部归零**，`import Setting` 一并删除。

`putWebHomeFullscreen` 的两个调用方在 `ui/`（豁免层），保持原样。

## 四、`server/process/Manage`：15 处里的 4 处

`Manage` 是最大单一文件（15 处 / 7 个不同成员），但成员的实现分两类：

| 成员 | 实现 | 能否直接走 SettingSource |
|---|---|---|
| `getSyncPaths` / `putSyncPaths` | `Prefers.getString/put` 直通 | **能** |
| `isShellProxy` / `getShellProxyUrl` / `getShellProxyRules` | `Prefers` 直通 | 能 |
| `putShellProxy` | `Prefers.put` + **`ProxySetting.apply()` 有副作用** | **不能**，需保留方法 |
| `putShellProxyConfig` | 两次 `Prefers.put` | 能，但一处写两个键 |

本批只做零风险的 `SYNC_PATHS` 那 4 处（`getSyncPaths` 2 处 + `putSyncPaths` 2 处），
登记 `SettingKeys.SYNC_PATHS`。

**`putShellProxy` 不能内联**——它不只写偏好，还触发 `ProxySetting.apply()`。
把有副作用的方法当纯读写迁移是静默行为改变，必须留到能连同副作用一起搬的批次。

## 五、又一个 `\n` 被两次展开的实例

`SYNC_PATHS` 的默认值是 `"TV\nTVBox\nTVData"`。字符串替换时 `\n` 在
`bash heredoc → Python 字符串 → Java 字面量` 三层里被展开两次，写出了跨三行的非法字符串。

**这是 `T4-32` 记录的同一个坑第二次复现。** 修法一致：用 `chr(92)+'n'` 程序化构造转义。
**结论升级为纪律：任何涉及 Java 字符串字面量的批量替换，转义必须程序化构造，
且替换后必须 grep 一次确认没有裸换行。**

## 六、2.1 进度

| 项 | 起点 | T4-38 后 | 本批后 |
|---|---:|---:|---:|
| `setting_static_callsites` | 573 | 562 | **549** |
| `setting_static_files` | 110 | 107 | **105** |
| 下层真实调用（扣掉常量与 `ui/`） | 173 | 162 | **149** |

## 七、当前位置

分支 `master`，改动已通过双门禁与双变体构建，待提交。

## 八、下一步（恰好一个）

继续 2.1：下一个是 `bean/History.java`（14 处 / 4 个成员，其中
`isGlobalHistoryEnabled` 与 `isHistoryAggregationEffective` 是纯 `Prefers` 直通，
可直接迁；`getTmdbMatchCache` 返回对象需先看其实现）。这也是阶段 3 收尾条件里
`bean_history_files` 那条豁免的对象文件——两条豁免在这里交汇。
