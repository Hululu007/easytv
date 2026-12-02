# ADR-0052：`service ↔ ui` 断开 —— 把两个放错包的领域类迁回 `service`

- **状态**：已定稿
- **日期**：2026-12-02
- **批次**：T10-10（批次 2 续）
- **相关**：ADR-0048 / ADR-0051（本批前两对）

## Context

`service ↔ ui` 是一对双向依赖：`service → ui` 3 条、`ui → service` 68 条。

3 条 `service → ui` 全部指向两个类：

| 类 | 位置 | 被 service 的谁引用 |
|---|---|---|
| `TmdbMatcher`（607 行） | `ui/helper/` | `AiRecommendationService`、`PersonalRecommendationService` |
| `AudioHistory`（147 行） | `ui/audio/` | `PlaybackService` |

**这两个类放在 `ui` 下是错的。** 证据是它们自己的依赖：

```
ui/helper/TmdbMatcher.java
  import com.fongmi.android.tv.service.TmdbService;     ← 它本来就依赖 service
  import com.fongmi.android.tv.bean.TmdbConfig / TmdbItem / Vod;
  import com.fongmi.android.tv.setting.Setting;
  （无任何 android.view / ViewBinding / Activity 依赖）

ui/audio/AudioHistory.java
  import com.fongmi.android.tv.App;
  import com.fongmi.android.tv.api.config.VodConfig;
  import com.fongmi.android.tv.bean.Episode / History;
  import com.fongmi.android.tv.db.AppDatabase;
  import com.fongmi.android.tv.event.RefreshEvent;
  import com.fongmi.android.tv.utils.Task;
  （无任何 UI 类型）
```

`TmdbMatcher` **自身就 import `service.TmdbService`** —— 这就是循环的实体：
它既被 `service` 使用，自己又使用 `service`。一个「匹配算法」不应该在 `ui` 包里。

## Decision

把两个类迁到 `com.fongmi.android.tv.service`：

| 文件 | 从 | 到 |
|---|---|---|
| `TmdbMatcher.java` | `ui/helper/` | `service/` |
| `TmdbMatchPolicy.java`（69 行，零依赖） | `ui/helper/` | `service/` |
| `AudioHistory.java` | `ui/audio/` | `service/` |

`TmdbMatchPolicy` 是 `TmdbMatcher` 的依赖（`splitSeasonDetailScore` /
`isUnwantedSplitSeasonVariant` / `shouldAutoMatchPushTitle`），一并迁移。

### 为什么这样不会把 `ui → service` 的边数推高到产生新问题

`ui → service` 本来就有 68 条边、**早已存在**。把被 `service` 使用的类迁进去，
只会让 `ui → service` 的引用计数增加（import 从 `ui.helper.X` 变成 `service.X`），
**不会新增任何双向对**——方向本来就是 `ui → service` 单向的 68 条。

### 一处可见性调整

`AudioHistory.isSameEpisode(History, String, String)` 原为**包私有**
（`static boolean`），`AudioHistoryEpisodeTest` 靠同包访问。迁包后测试跨包，
改为 `public static`。它是纯函数（只读入参、无副作用），放宽可见性没有风险。

## Alternatives

- **A（采纳）：迁包。** 3 个文件移动 + import 更新，`service → ui` 归零。
- **B：在 `:core` 建接口，让 service 依赖接口。** 否决：`TmdbMatcher` 的公开面
  有 20+ 个方法（`match`/`score`/`detail`…），为它建接口等于复制公开面
  （ADR-0047 已就 `PlayerHandle` 论证过这条路不划算）。
- **C：把 `TmdbService` 也迁到 `ui`。** 否决：那会让 `ui` 承担网络层职责，
  方向完全反了。
- **D：不动。** 否决：`service ↔ ui` 是 22 对里较小的（较小边 3），不动它就得去动
  成本更高的对。

## Consequences

- **`bidirectional_pairs`：20 → 19**，`service ↔ ui` 从列表消失。
  `service → ui` 从 3 条归零，`ui → service` 从 68 增到 71（引用这几个类的文件）。
- `deps.bidirectional_pairs` 基线 20 → 19 项（pinned 52 → 51），`*_max` 20 → 19。
- `ui/helper` 少了两个纯算法类，`service` 多了两个——**包的语义更准了**：
  TMDB 匹配算法与音频播放历史都不依赖任何 UI 类型。
- `AudioHistory.isSameEpisode` 从包私有变 public（唯一可见性变化）。
- 风险：低。三个类都是纯逻辑，无 UI 依赖；编译器全量验证；
  `--tests 'ui.audio.*' + 'service.*' + 'ui.helper.Tmdb*'` 全部通过。

## Rollback

`git revert` 本 ADR 的提交：三个 `git mv` 反向、import 全部还原、
`isSameEpisode` 恢复包私有、`deps.bidirectional_pairs` 基线还原。无运行期行为变化。

## 验证

```
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac        # BUILD SUCCESSFUL
bash gradlew :app:compileArm64_v8aDebugUnitTestJavaWithJavac
bash gradlew :app:testArm64_v8aDebugUnitTest \
  --tests 'com.fongmi.android.tv.ui.audio.*' \
  --tests 'com.fongmi.android.tv.service.*' \
  --tests 'com.fongmi.android.tv.ui.helper.Tmdb*'            # BUILD SUCCESSFUL
bash scripts/arch/dep-graph.sh
  bidirectional_pairs: 19        # 20 → 19
  ui_to_player_files:  47
bash scripts/arch/guard.sh                                    # GUARD OK
```
