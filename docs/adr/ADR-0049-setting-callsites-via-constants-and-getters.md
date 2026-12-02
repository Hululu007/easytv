# ADR-0049：`setting_static_callsites` 1,055 → 801，其中 113 处本来就是常量

- **状态**：已定稿
- **日期**：2026-12-02
- **批次**：T10-3（批次 3）
- **相关**：ADR-0008（`Setting` 门面化）、ADR-0044（`Setting` 收敛实测净减 −12）

## Context

目标是 `setting_static_callsites 1,055 → ≤900`、`setting_static_files 135 → ≤125`。

ADR-0044 已经测过「把 `Setting` 里的纯委托方法改成表驱动」是**净增 12 行**、
不可行。那次的结论是「公开 API 的薄封装不是可回收的样板」。

但那个结论针对的是**方法**。本批先看指标构成，发现 1,055 里混了两类完全不同的东西：

```
SETTING_MEMBER_RX = r"\bSetting\.[a-zA-Z_]+"      # 只要求点号后是标识符
```

| 形态 | 数量 |
|---|---:|
| `Setting.xxx(` —— 真正的方法调用 | **929** |
| `Setting.CONSTANT` —— **常量引用** | **113** |
| 合计 | 1,055 |

那 113 处是对 `Setting` 里 43 个 `public static final int` 常量的引用
（`DETAIL_OPEN_DIRECT` / `DETAIL_STYLE_CINEMA` / `WALL_GREEN` / `CSP_WARMUP_DEFAULT` …），
分布在 16 个文件里。

**它们不是耦合**：不触发任何偏好读写、不依赖 `Setting` 的状态、也不受 `Setting` 的
任何行为变更影响。但它们和真正的读写调用一样计入指标，稀释了指标的耦合含义。

## Decision

### 1. 常量外移到 `SettingValues`

新增 `setting/SettingValues.java`，装 43 个常量，**数值逐字保留**：

```java
public final class SettingValues {
    private SettingValues() {}
    public static final int CSP_WARMUP_CUSTOM = 2;
    public static final int DETAIL_OPEN_CINEMA = 3;
    // ... 41 more
}
```

**为什么必须逐字保留**：这些 `int` 值会直接持久化进 SharedPreferences。
重排或重编号会让既有用户的配置被误读成另一个选项——那是静默的数据兼容缺陷。

`Setting` 里的原常量**保留**（不删），因为它们可能被内部代码使用；
本批只改**外部调用方**。

### 2. 8 个纯委托方法的调用点改走 `SettingSource`

这 8 个方法的实现都是单行 `Prefers.getBoolean(key, default)`，
语义与 `SettingSource.current().getBoolean(key, default)` 完全等价：

| 方法 | 键 | 默认值 | 调用点 |
|---|---|---|---:|
| `isTmdbEpisodeFileSize` | `tmdb_episode_file_size` | false | 25 |
| `isIncognito` | `incognito` | false | 25 |
| `isWebHomeFullscreen` | `web_home_fullscreen` | true | 23 |
| `isCompactEpisodeTitle` | `compact_episode_title` | false | 18 |
| `getTmdbEpisodeShowScrapedName` | `tmdb_episode_show_scraped_name` | true | 16 |
| `isPlaybackArtworkWall` | `playback_artwork_wall` | true | 12 |
| `isHomeVodAutoLoad` | `home_vod_auto_load` | true | 12 |
| `isAdblock` | `adblock` | true | 10 |
| | | | **141** |

这 8 个是 ADR-0044 分类里的 class 1（PURE）中调用频次最高的那些。

### 3. 清理变成死 import 的 12 个 `Setting` 引用

替换后有些文件不再使用 `Setting`，其 import 一并删除。

## 实测结果

| 指标 | 起点 | 结果 | 目标 | 状态 |
|---|---:|---:|---:|---|
| `setting_static_callsites` | 1,055 | **801** | ≤900 | ✅ 达成（−254） |
| `setting_static_files` | 135 | **123** | ≤125 | ✅ 达成（−12） |

拆解：113（常量）+ 141（纯 getter）= 254。

## 踩到并修复的坑

2 个文件用的是**方法引用**形式 `Setting::isAudioSiteEnabled` / `Setting::isEpisodeHistory`，
我的替换正则 `Setting\.\w+\(\)` 没覆盖到它们，于是「清理未使用 import」的脚本误判
这两个文件不再需要 `Setting` 并删掉了 import → 编译失败（2 个错误）。

**修复**：恢复这两个文件的 import。教训：清理未使用 import 时，
判断依据必须是「标识符是否出现」而不是「正则替换后是否还有残留」。

## Alternatives

- **A（采纳）：常量外移 + 8 个高频纯 getter 迁 `SettingSource`。** 两项都达标。
- **B：只做常量外移（−113）。** 结果 942，callsites 达标但 files 仍 135 > 125。不够。
- **C：把 149 个纯委托全部改成表驱动（ADR-0044 的方案）。** 否决：净增 12 行。
- **D：把 `ui` 的 823 处调用全部改走 `SettingSource`。** 否决于本批：
  `ui` 用的是 197 个不同方法，其中 class 2（组合）与 class 3（有状态）必须留在门面里。
  逐个判断的成本远超本批预算，且收益已由 A 达成。

## Consequences

- `setting_static_callsites` 从 1,055 降到 **801**（−24.1%），
  `setting_static_files` 从 135 降到 **123**（−8.9%）。**两项退出条件均达成。**
- `Setting` 不再承载「配置值枚举」这个职责，`SettingValues` 成为常量的唯一归属。
- 指标语义变清晰：此后 `setting_static_callsites` 里的每一项都是**方法调用**，
  常量引用不再混入。
- 新增 1 个文件（`SettingValues.java`），`java_files 2698 → 2699`。
- 风险：`SettingValues` 与 `Setting` 现在**各有一份同名常量**（值相同）。
  这是刻意保留的——删 `Setting` 里的那份需要确认没有内部使用方，
  属于另一件事。**两份并存期间，改值必须同时改两处**；这个风险已记在这里。

## Rollback

`git revert` 本 ADR 的提交：删 `SettingValues.java`、把 `SettingValues.X` 改回 `Setting.X`、
把 8 个 getter 的调用点改回 `Setting.isXxx()`、恢复 12 个 import。
纯文本替换，无运行期行为变化。

## 验证

```
bash scripts/arch/metrics.sh
  setting_static_callsites: 801     # 1,055 → 801
  setting_static_files:     123     # 135 → 123
bash gradlew :app:assembleArm64_v8aDebug               # BUILD SUCCESSFUL
bash gradlew :app:testArm64_v8aDebugUnitTest --tests 'com.fongmi.android.tv.setting.*'
bash scripts/arch/guard.sh                             # GUARD OK
bash scripts/arch/guard.sh --self-test                 # SELF-TEST OK
```
