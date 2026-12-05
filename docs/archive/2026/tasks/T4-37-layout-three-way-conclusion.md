# T4-37：阶段 4.4 复测——三个「近似」layout 读 diff 后**一个都不该合并**

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。
> 本批**纯测量，零代码改动**。

## 一、目标

`T6-4.4-layout-three-way-measurement` 把 85 组同名 layout 分成三档：
6 组 J=1.0（删副本）、3 组 ≥0.90（读 diff 后合并）、76 组 <0.90（保留）。
本批复测当前状态，并把「3 组 ≥0.90」这一档做完。

## 二、复测：6 组 J=1.0 已经完成

文档点名的 6 个文件在 flavor 目录里**已不存在**，只剩 `main` 一份：

```
activity_scan.xml      main:Y leanback:- mobile:-
adapter_player_osd.xml main:Y leanback:- mobile:-
dialog_player_osd.xml  main:Y leanback:- mobile:-
dialog_theme.xml       main:Y leanback:- mobile:-
fragment_folder.xml    main:Y leanback:- mobile:-
view_scanner.xml       main:Y leanback:- mobile:-
```

即 4.4 的「删副本」动作在更早的 1.2 阶段（M1）就执行完了。当前分布：

| 档 | 当前 | 文档记录时 |
|---|---:|---:|
| J = 1.0 | **0** | 6 |
| 0.95 ≤ J < 1.0 | **2** | 3 |
| 0.90 ≤ J < 0.95 | **1** | 0 |
| 0.70 ≤ J < 0.90 | 17 | — |
| J < 0.70 | 59 | 76 |
| **同名总数** | **79** | 85 |

（同名数从 85 降到 79，是因为删掉的那 6 个不再两边都有。）

## 三、剩下的 3 个 J≥0.90：逐个读 diff，**全部不可合并**

### 3.1 `dialog_timer.xml`（J = 0.9677，129/129 行）

```diff
126c126
<             app:strokeColor="?attr/colorOutline"                           ← leanback
---
>             app:strokeColor="@color/webhtv_color_player_control_muted"     ← mobile
```

**唯一差异是取消按钮的描边色。**

- leanback 用 `?attr/colorOutline`——**跟随主题**（浅色主题下自动变成深色描边）；
- mobile 用 `@color/webhtv_color_player_control_muted`——**固定值**。

这不是遗留差异，是**主题适配**：TV 端要跟主题走，手机端用固定的播放器控制色。
合成一份后 TV 端会失去主题联动，属于可见的视觉回归。

**判定：保留两份。**

### 3.2 `dialog_control.xml`（J = 0.9560，393/389 行）

```diff
56,60d55
<                     android:id="@+id/fullscreen"          ← leanback 独有
<                     style="@style/ControlSheetButton"
<                     android:text="@string/play_fullscreen" />
81c76
<                     android:id="@+id/karaoke"              ← leanback
---
>                     android:id="@+id/immersiveAudio"      ← mobile
...
113c109
<                     android:id="@+id/immersiveAudio"       ← leanback
---
>                     android:id="@+id/codecCapability"     ← mobile
```

**差异不只是标量**：

- TV 有 `fullscreen` 按钮（遥控器全屏），手机没有；
- 同一个按钮位在 TV 是 `karaoke`、手机是 `immersiveAudio`；
- 再下一个按钮位在 TV 是 `immersiveAudio`、手机是 `codecCapability`。

**这是两套不同的控制面板排布，不是同一份的可调参数。** 合并需要在 XML 里塞
`if (isTv())` 分支或改由代码动态隐藏——前者违反 §4.5 规则 A（应在 flavor 内表达结构差异），
后者要把静态布局改成运行期拼装，风险远大于收益。

**判定：保留两份。**

### 3.3 `dialog_danmaku_search.xml`（J = 0.9038，66/67 行）

```diff
24c24
<             android:background="@drawable/shape_danmaku_search_keyword"      ← leanback
---
>             android:background="@drawable/shape_player_child_sheet_input"    ← mobile
29d28
<             android:nextFocusDown="@id/recycler"                             ← leanback
30a30,31
>             android:textColor="?attr/webhtvColorOnWallpaper"                 ← mobile
>             android:textColorHint="@color/webhtv_color_player_control_muted" ← mobile
```

差异包含 **`android:nextFocusDown`（遥控器焦点导航）**加背景 drawable 与文字色。
§4.5 判定规则 A 明文写着：**差异集中在 XML + `onKeyDown` + `requestFocus` 时归各自 flavor**。
`nextFocusDown` 正是这一类。

**判定：保留两份。**

## 四、由此得到的结论

**4.4 的「3 组近似可合并」这一档实际是 0。** 三组读完后全部落在「保留」：

| 文件 | J | 差异性质 | 处置 |
|---|---:|---|---|
| `dialog_timer` | 0.968 | 主题描边色（主题联动 vs 固定色） | 保留 |
| `dialog_control` | 0.956 | 按钮集与顺序不同（全屏/karaoke/codec） | 保留 |
| `dialog_danmaku_search` | 0.904 | `nextFocusDown` + 背景 + 文字色 | 保留（规则 A） |

这与 `T8-4.8` 对 Java 类的结论同构：

> **相似度高不等于可合并。决定因素是「那点差异是什么」，不是「差异有多大」。**

`dialog_timer` 差 1 行（J=0.968）不可合并，而更早 1.2 阶段删掉的 11 个 Java 副本 100% 相同
——阈值从来不是判据，**逐处读 diff 才是**。

## 五、4.4 的真实终态

| 档 | 数量 | 状态 |
|---|---:|---|
| J = 1.0 | 0 | ✅ 已在 1.2 完成 |
| 0.90 ≤ J < 1.0 | 3 | ✅ 本批读完，全部判定保留 |
| J < 0.90 | 76 | 按 §4.5 规则 A 保留（XML 结构差异归 flavor） |

**4.4 没有剩余工作。** 它不是一个「待执行」的批次，而是一个「已结论」的批次：
79 组同名 layout 里，能删的 6 个早删了，剩下 73 个是设计上正确的双份。

## 六、与 flavor 终态指标的关系

主方案 §4.5.3 的「双份文件 80 → 0」指的是 **Java 文件**（`dup-scan.sh`），
layout 从未计入该指标。当前 `flavor.dup_files = 62`（Java）。

layout 侧的真实数字是：**79 组同名、0 组可再收敛**。

## 七、当前位置

分支 `master`，本批只新增本文档，待提交。`java_lines` 577,060、`pairs` 20 均未变。

## 八、下一步（恰好一个）

4.4 已结论。阶段 4 的下一个是 **4.5 测试源集合并**——但它被 62 个同名 flavor 类挡住
（`T4-36` 之外的另一处 flavor 阻塞），剩余 72 个测试无法移入 `test`。
**4.5 的解锁条件是 §4.8 单包化**，而 `T8-4.8` 已实测 62 对同名类里 0 对完全相同、
Jaccard 无法排序可合并性。这与阶段 3 一样，是需要用户裁决的设计决策。
