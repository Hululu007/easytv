# T4-44：批次 2.1 的 class-1 跨界迁移**完成**（494 → 484）

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

`T4-43` 后第 1 类可迁剩 22 处。本批做完全部**跨包**的，把 2.1 的「纯直通」路线收尾。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| `offenders.setting_static_callsites` | 逐批下降 | **494 → 484**（-10） |
| `offenders.setting_static_files` | 逐批下降 | **88 → 85**（-3） |
| `totals.java_lines` | 只减不增（对照基线） | 基线 577,102 → **576,997**（-105） |
| 分类器 K1 | 下降 | **22 → 13**（且 13 全部在 `setting` 同包） |
| `deps.bidirectional_pairs` | ≤20 | **20**（保持） |
| `app_get_files` / `approved-drift` | 0 / 0 条 | **0 / 0**（保持） |
| `guard.sh` / `--self-test` | rc=0 | rc=0 / rc=0 |
| `test-gate` 双变体 | rc=0 | rc=0（mobile 6,229 过 / leanback 6,041 过） |
| 双变体 `assemble*Debug` | 通过 | mobile 0m20s / leanback 0m14s |

## 三、本批迁移的 7 个成员

| 成员 | 键 | 默认 | 类型 |
|---|---|---|---|
| `getAudioConfig` | `AUDIO_CONFIG` | `""` | String |
| `getShortDramaConfig` | `SHORT_DRAMA_CONFIG` | `""` | String |
| `getSubtitlePreferredLanguage` | `SUBTITLE_PREFERRED_LANGUAGE_KEY` | `"zh"` | String |
| `getThemeColor` | `THEME_COLOR` | `-1` | int |
| `getWebHomeThemeTrustedUrl` | `WEB_HOME_THEME_TRUSTED_URL` | `""` | String |
| `isWebHomeThemeEnabled` | `WEB_HOME_THEME_ENABLED` | `false` | boolean |
| `isSubtitleAutoMatchEnabled` | `SUBTITLE_AUTO_MATCH_ENABLED` | `false` | boolean |

加上 `bean/SyncOptions` 的 2 处 `getSyncPaths`。共 6 个文件。

**`SettingKeys` 里已有 `SUBTITLE_PREFERRED_LANGUAGE`，本批用的是
`SUBTITLE_PREFERRED_LANGUAGE_KEY`**——两个常量值相同（`"subtitle_preferred_language"`），
只是 Java 标识符不同，键名一字未改。

## 四、一处刻意不迁：`putRealtimeSubtitleModel`

分类器把它判成 K1（方法体只有一次 `Prefers.put`），但实际实现是：

```java
public static void putRealtimeSubtitleModel(String model) {
    Prefers.put("subtitle_realtime_model", isRealtimeSubtitleModel(model) ? model : REALTIME_SUBTITLE_MODEL_ZH);
}
```

**写之前有校验与回落。** 把它当纯 `put` 内联会丢掉校验。
已在文档记录分类器这一处误判（方法体是「一次 `Prefers.put`」，但参数表达式含条件）。

## 五、剩余 13 处 K1 全在 `setting` 同包

跑分类器后，K1 = 13，逐个看文件：

```
setting/ProxySetting.java        8 处
setting/SiteHealthStore.java     3 处
subtitle/RealtimeSubtitleController.java  1 处（putRealtimeSubtitleModel，已判不迁）
```

**12 处在 `setting` 包内。** 同包调用不是跨层依赖——`ProxySetting` 与 `SiteHealthStore`
调门面是包内协作，不产生 `Setting` 被下层依赖的问题。

这意味着 `T4-41` 定义的「第 1 类可迁」跨界集合**已全部迁完**。

## 六、2.1 的最终账（本轮）

| 项 | 起点 | 本轮结束 |
|---|---:|---:|
| `setting_static_callsites` | 573 | **484**（-89，-15.5%） |
| `setting_static_files` | 110 | **85**（-25） |
| 分类器 K1（跨界可迁） | 76 | **0** |
| 分类器 K2（复合，留门面） | 28 | **28** |
| 分类器 K3（有状态，留门面） | 48 | **48** |

**K1 跨界集合归零，K2/K3 一处未动**——这正是 `T4-40` 划定的「只迁第 1 类」边界的执行结果。

`setting_static_callsites` 的剩余 484 处由三部分构成：`ui/` 豁免层、K2/K3 不可迁成员、
`setting` 同包协作。**按现有语义地板约 473，不是 0。**

## 七、当前位置

分支 `master`，改动已通过双门禁与双变体构建，待提交。

## 八、下一步（恰好一个）

批次 2.1 的纯机械部分已做完。剩下的只有**设计决策**：

1. **阶段 3 的 875 方法调用网切分**——需要为 slice 定义接口、改变 `TmdbDetailActivity`
   的公开形态；
2. **§4.8 单包化**——62 对同名 flavor 类，0 对可机械合并，需要重设计 62 个类的边界。

二者都超出「按包改写调用点」的授权范围，需要用户裁决。在裁决前没有可执行的工作项。
