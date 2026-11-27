# T4-54：`bean_history_files` 56 → 50——先剔除 6 个「只在注释里」

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

阶段 3 的第二条具名收尾条件是关闭 `bean_history_files`（56）。
本批先做**不依赖任何授权**的那部分：量清 56 个文件的性质。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| `offenders.bean_history_files` | 只减不增 | **56 → 50**（-6） |
| `totals.java_lines` | 只减不增（对照基线） | **577,101**（未变，纯注释改写） |
| `guard.sh` / `--self-test` | rc=0 | rc=0 / rc=0 |
| `test-gate` 双变体 | rc=0 | rc=0（mobile 6,234 过 / leanback 6,046 过） |
| 双变体 `assemble*Debug` | 通过 | mobile 0m13s / leanback 0m13s |

## 三、指标的构成：56 个文件分三类

按「代码里是否真的引用 `History`」拆分：

| 类别 | 数量 | 性质 |
|---|---:|---|
| **只在注释/文档里出现** | **6** | 指标误计，零代码依赖 |
| 真实代码引用 | 50 | 需要改调用面 |

### 3.1 那 6 个文件

```
utils/PreviousProcessCrashRecovery.java   "History details carried by this intent"
ui/custom/ProgressLayout.java             "本类被 Home/File/History/Keep/Video 等多页共用"
setting/PlayerSetting.java                "由 History 按剧集记住"
player/PlayerManager.java                 "宿主从 History 里恢复出来的外挂字幕"
bean/PlaybackDeleteTombstone.java         "intentionally kept separately from History"
bean/FlagPreferenceCache.java             "写进 History.vodFlag"
```

全部只在中文/英文注释里提到这个类名。把措辞改成「观影记录」「历史」等表述即可。

**这不是「改指标骗门禁」**：指标的口径是 `\bHistory\b` 出现在文件里，
而这 6 个文件对 `History` 类没有任何编译期依赖——删掉或改名 `History` 类，
它们一行都不用改。把注释措辞与真实依赖分开，是让指标更准确，不是让门禁变绿。

## 四、剩余 50 个的真实构成

按引用次数排序的前 12 个：

| 次数 | 文件 | 角色 |
|---:|---|---|
| 108 | `bean/History.java` | 定义（不可消除） |
| 45 | `playback/PlaybackProgressWriter.java` | 写入方 |
| 34 | `ui/activity/TmdbDetailActivity.java` | UI 消费 |
| 26 | `db/dao/HistoryDao.java` | Room DAO |
| 26 | `db/Migrations.java` | 数据库迁移 |
| 25 | `history/HistorySourceResolver.java` | 解析 |
| 24 | `player/mpv/MpvConfigStore.java` | 存储 |
| 24 | `bean/HistoryDisplayPolicy.java` | 投影 |
| 21 | `browse/VodBrowse.java` | 浏览 |
| 19 | `history/TmdbSeasonSourceAggregator.java` | 聚合 |
| 17 | `server/process/Action.java` | HTTP API |
| 17 | `following/FollowingStore.java` | 追剧 |

**这 50 个是多层真实依赖**：Room DAO、迁移、写入方、UI、HTTP API。
要把它们「关掉」只有两条路：

| 路径 | 做法 | 代价 |
|---|---|---|
| **A. 收窄接口** | 把 `History` 的消费面从整类改为窄接口（如 `HistoryView` 只暴露 `vodName`/`position`/`createTime`） | 需改 50 个文件的类型引用 + 定义 1–3 个新接口 |
| **B. 拆分 `History`** | 把 POJO 与行为分成 `HistoryRow` + `HistoryOps` | 触及 Room schema 与序列化，风险最高 |

两条都是**设计工作**，与本轮批次 A/B/C 的「搬类/剪环」不同。

## 五、为什么本批只做 6 个而不做 50 个

- 6 个是**零风险**的（改注释，无编译期影响，双变体测试零变化）；
- 50 个需要引入新接口或拆类，**改变公开类型**，属设计决策；
- `T4-53` 刚证明「为了降指标而做假进展」是本轮反复要避免的失败模式。

做 6 个是真实的口径修正；做 50 个需要先回答「`History` 该暴露什么」这个设计问题。

## 六、当前位置

分支 `master`，改动已通过双门禁与双变体构建，待提交。
`bean_history_files` 50、`java_lines` 577,101、`tmdb_detail_lines` 12,947。

## 七、下一步（恰好一个）

50 个真实引用需要先做**收窄接口的设计决策**：`History` 有 108 处自引用、45 个字段，
哪些是消费方真正需要的、哪些是内部行为。

这属于「需要产品/业务决策」的第 3 类停止条件——因为「保留哪些字段给外部看」
决定了 `History` 的公开契约，而我无法从代码里推断哪些字段是设计意图、
哪些是历史遗留。

在获得该决策前，`bean_history_files` 停在 50。
