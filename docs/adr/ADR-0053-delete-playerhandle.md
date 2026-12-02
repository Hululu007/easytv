# ADR-0053：删除 `PlayerHandle` —— 43 方法、0 采纳的接口不是交付

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T11-0（批次 0.1）
- **取代**：ADR-0047 的「交付 `PlayerHandle`」部分（ADR-0047 的**测量结论仍然有效**）

## Context

ADR-0047 交付了一个 `core/player/PlayerHandle.java`（43 个方法），
并据此论证 `ui_to_player_files ≤ 15` 不可达。

本轮指令指出了这个产出的问题：

> 上一轮的 `PlayerHandle` 有 43 个方法、实现者只有 `PlayerManager` 自己、
> `ui` 里 **0 个**使用者，却成了"目标不可达"的依据。这类产出不算交付。

实测确认：

```
$ git grep -l "PlayerHandle" -- app/src/main/java app/src/test
app/src/main/java/com/fongmi/android/tv/player/PlayerManager.java
```

**唯一引用者是实现类。`ui` 里 0 个文件引用它。**

## Decision

**删除 `PlayerHandle`**，连同它为签名引入的两个依赖：

1. `core/src/main/java/com/fongmi/android/tv/core/player/PlayerHandle.java` 删除；
2. `PlayerManager` 去掉 `implements ...PlayerHandle`；
3. `core/build.gradle` 去掉 `api libs.media3.common`（该依赖只为接口签名而加，
   现在 `core/src/main/java` 里已无任何 `androidx.media3` 引用）。

## 为什么「宽接口」是错的工具

`ui` 对 `player` 的依赖有两类，混在一起才导致了这个错误判断：

| 依赖性质 | 例子 | 正确解法 |
|---|---|---|
| **类型依赖** | `mpv.MpvConfigStore.ConfigProfile`、`karaoke.KaraokeTrack`、`engine.PlaySpec` | **搬类**（把值对象挪走） |
| **能力依赖** | `player().isPlaying()` / `play()` / `pause()` | 窄接口（≤8 方法）或搬类 |

`PlayerHandle` 试图用一个 43 方法的接口覆盖两者，结果：
- 对类型依赖，接口帮不上（`ConfigProfile` 是个 class，不是方法）；
- 对能力依赖，43 个方法远超「窄接口」的定义，等于把 `PlayerManager` 的公开面复制一份。

**所以它既没解决类型依赖，也不是一个合格的窄接口。**

## Alternatives

- **A（采纳）：删除，改走搬类。** 见 `T11-0` §四的搬类可行性实测。
- **B：拆成 2–3 个 ≤8 方法的窄接口并当场接入 ≥3 处。** 本轮**不做**，
  原因是先要完成搬类（批次 1），把 47 个文件压到 ≤30 之后，
  剩下引用 `PlayerManager` 的文件才聚成清晰的方法簇，那时才能定出真正的窄接口。
  **先搬后接**，而不是先猜接口形状。
- **C：保留但不引用，作为「未来挂点」。** 否决。ADR-0047 当时就是这么写的
  （「这是显式接受的：它是下一步的挂点」）——留了 43 个方法、0 个使用者，
  结果是它被当成「已交付」写进了不可达论证。**死代码不因为标注了"未来用"就不是死代码。**

## Consequences

- `java_lines` 578,100 → 577,946（−154），`main_java_lines` 404,264 → 404,262（−2），
  `java_files` 2,699 → 2,698（−1）。
- `:core` 少一个 `api libs.media3.common` 依赖——这是**真实的依赖减少**，
  不只是删文件。
- ADR-0047 的**测量结论**（`ui_to_player_files` 可行下限 43、29 个零依赖类、
  5 个硬阻断类）继续有效，本文只推翻它的**交付部分**。
- 本文同时修正了 ADR-0047 的一个方法论错误：**判断「可下沉」不能只看
  `^import com.fongmi`，必须连**同包**依赖一起看**。实测发现那 29 个「零依赖」类
  里有 6 个依赖同包的其它 player 类（`PanProvider`、`KaraokeNoteType`、
  `KaraokeGrade`、`PlaybackDiagnosticSession`、`PlaybackRoute`、`PlaybackAutoContext`），
  它们是一个彼此纠缠的簇而非独立叶子。

## Rollback

`git revert` 本 ADR 的提交：恢复 `PlayerHandle.java`、`PlayerManager` 的 `implements`、
`:core` 的 `api libs.media3.common`。无运行期行为变化（接口从未被调用）。

## 验证

```
bash gradlew :core:assembleDebug                          # BUILD SUCCESSFUL
bash gradlew :app:compileArm64_v8aDebugJavaWithJavac      # BUILD SUCCESSFUL
bash scripts/arch/guard.sh                                # GUARD OK
bash scripts/arch/metrics.sh
  java_lines: 577946    (578100 → 577946)
  main_java_lines: 404262
  java_files: 2698
```
