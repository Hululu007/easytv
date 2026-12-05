# T4-53：分量 #1 的纯参数化已穷尽——剩余 16 个方法需要 21 字段的宿主

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。
> 本批**纯测量，零代码改动**。

## 一、目标

按 `T4-52` 的模式继续搬剩余 16 个「零方法调用」方法（84 行）。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| 搬迁 | 继续搬零调用方法 | **未搬**——见 §三，全部需要宿主 |
| `tmdb_detail_lines` | 只减不增 | 12,947（持平） |
| `java_lines` | 只减不增（对照基线） | 577,101（持平） |
| `guard.sh` / `--self-test` | rc=0 | rc=0 / rc=0 |

## 三、16 个方法逐个核实：没有一个能纯参数化搬走

`T4-52` 用的筛选器只看**实例字段**，本批逐个读方法体后发现它们还调用 Activity 的
内建方法：

| 方法 | 行数 | 实际依赖（筛选器漏掉的） |
|---|---:|---|
| `isAutoPlayMode` | 3 | `getIntent()` |
| `hasInlineVideoSize` | 3 | `service()`、`player()`（两次） |
| `focusStroke` | 3 | `this`（`ThemeController.focusRingColor(this)`） |
| `focusRingWidthPx` | 3 | `getResources()` |
| `applyInlinePlayerFullscreenLayout` | 16 | `binding` |
| `tmdbEpisodeTitle` | 11 | 3 个字段 |
| `persistOriginProgress` | 7 | `history`、`mOrigin` |
| `restoreMobileInlinePlayerAction` | 6 | 4 个字段 |
| `resetEpisodeRange` | 6 | 4 个字段 |
| `stopInlinePlaybackSync` | 5 | `history`、`inlineState` |
| `selectedSeasonFlagKey` | 5 | `selectedFlag`、`vod` |
| `isImmersive` | 4 | `inPip`、`inlineState` |
| `syncDanmakuCompatHistory` | 3 | `history`、`mHistory` |
| `isInlinePlayerMode` | 3 | `detailPlayerActive`、`modeController` |
| `isInlinePlayerCurrentMediaReady` | 3 | `inlineState` |
| `inlineControlsView` | 3 | `binding` |

**16 个全部依赖 Activity 状态。** `T4-51` 的结论在这里得到完整验证：
分量 #1 的「纯参数化」部分在 `T4-52` 就穷尽了（4 个方法）。

### 3.1 这是本轮第五次「文本特征漏掉真实依赖」

前四次：
- `T4-26` 包级边成本用「类的 import 数」估算；
- `T4-28` `dead-symbols.py` 漏裸引用；
- `T4-30` 可搬性判据只看 `this.`；
- `T4-51` 筛选器只看字段、不看方法调用；
- **本批**：筛选器不看 Activity 内建方法（`getIntent`/`service`/`player`/`getResources`）。

**每一次都是同一类错误：用一个可正则化的特征去代表「依赖」。**

## 四、按 `T4-50` 判据算账，结果自相矛盾

```
84 lines moved vs 25 adapter lines -> net +59   （仍然正）
```

但 25 个适配项里有 **21 个是实例字段**，包括：

```
binding          ActivityTmdbDetailBinding
modeController   TmdbDetailModeController
inlineState      InlinePlaybackState
mOrigin          OriginHistoryPlayback
history / mHistory
```

**把 21 个字段的 getter 暴露给 slice，等于把 Activity 的状态全表递出去。**
这不是 §4.6.2 纪律 4 说的「最小接口」（`Context` + `Lifecycle` + 快照回调），
而是「把类拆成两半、两半仍共享全部状态」——**行数减了，耦合没减**。

### 4.1 为什么 `T4-50` 判据在这里失效

`T4-50` 的判据是「搬走行数 > 适配器行数」，它假设适配器是**廉价的转发**。
对 `toggleInlinePlayback`（13 行、3 个成员）这个假设成立——但那 3 个成员
（`controller()`/`service()`/`player()`）是**播放能力**，边界干净。

对剩余 16 个方法，21 个字段里绝大多数是**数据状态**（剧集范围索引、历史、
TMDB 缓存）。暴露它们等于承认「slice 和 facade 共享同一个状态表」，
那么切分就只是把代码移到另一个文件，`ADR-0013` 描述的 God Class 问题原样保留。

**判据需要补一条**：适配项应当是**能力**（方法），不是**状态**（字段）。
字段数 > 方法数的适配器，说明切错了地方。

## 五、修正后的三条路径

| 路径 | 做法 | 前置 | 能否达到 6×800 |
|---|---|---|---|
| **A. 状态对象化** | 把 21 个字段打包成 1–2 个值对象，让 slice 持有它 | 改 21 个字段的读写点（约 300+ 处） | 能 |
| **B. 只搬「能力型」slice** | 只搬依赖 `controller()`/`service()`/`player()` 这类能力的方法 | 无 | 不能（这类方法只剩 20 行左右） |
| **C. 停在 12,947** | 接受 `T4-52` 的成果 | 无 | 不能 |

`ADR-0013` 已经把 **A** 登记为「本轮不追求」——理由是它改变 `java_lines` 为 0
且工作量是数量级更大。

## 六、结论

**分量 #1 的可执行部分（4 个纯解析方法）已在 `T4-52` 做完。**
剩余 16 个方法需要状态对象化，那是 `ADR-0013` 登记为不可达的路径。

继续用「搬零调用方法」的名义搬它们，会得到「行数减了、耦合没减」的假进展——
这正是上一轮 roadmap 失败的方式（文件从 9,738 涨到 14,365，每一步都「有进展」）。

## 七、当前位置

分支 `master`，本批只新增本文档，待提交。
`tmdb_detail_lines` 12,947、`java_lines` 577,101 均未变。

## 八、下一步（恰好一个）

阶段 3 在现有授权下已到边界。可执行的替代工作是**阶段 4 的 4.5/4.6**，
但它们被 §4.8 单包化挡住（62 对同名 flavor 类，0 对可机械合并）。

因此下一步应向用户确认：是接受阶段 3 的当前状态（12,947 行、4 个方法外移），
还是授权状态对象化（路径 A，数量级更大的工作）。
