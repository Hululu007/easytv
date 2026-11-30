# T8-0：回收轨道可行性复核（B 线为什么推不动）

> 本文回应 T8 指令 §7 的硬约束：「如果 3 批之后累计净减 < 3,000，说明 B 线规模估小了，
> 停下来重新评估回收计划」。**实际在第 2 批就确认了这一点，故提前复核。**

## 结论先行

1. **`java_lines ≤ 450,000` 这个目标在「只减不增」的前提下不可达**——不是因为工作量大，
   而是因为 `test` 源码集本身就占 146,384 行，而 `main` 只有 414,662 行。
   把 `main` 全部删掉（不可能）也才 414,662 + 18,158（其余模块）≈ 432,820。
2. **仓库里没有大规模死代码。** 全仓扫描「私有、零引用」的符号只有 **23 个 / 3 个文件**，
   其中 19 个是 IJK 的 JNI 反射入口（运行期按名字找到，绝不能删）。可删的约 4 个符号。
3. **`source_text_locks` 的口径有缺陷**（见 ADR-0025）：83% 的条目只是「这个测试读了文件」。
   用它驱动回收会直接导致指标漂移，不是真实减行。

## 一、账目：行数到底分布在哪里

`metrics.sh` 在 `master@dea8b71` 的实测：

| 源集 | 文件 | 行数 | 占比 |
|---|---:|---:|---:|
| `main`（生产代码） | 1,619 | **414,662** | 71.6% |
| `test`（单元测试） | 948 | **146,384** | 25.3% |
| `androidTest` | 47 | 9,182 | 1.6% |
| `catvod` | 54 | 5,742 | 1.0% |
| `quickjs` | 16 | 1,407 | 0.2% |
| `chaquo` | 5 | 587 | 0.1% |
| 其余（full/debug/nodejs/(other)） | 10 | 1,163 | 0.2% |
| **合计** | **2,700** | **579,127** | 100% |

### 目标 450,000 意味着什么

```
需要删除：579,127 − 450,000 = 129,127 行（22.3%）
```

而 `main` 只有 414,662 行。也就是说：

- 必须删掉 **main 的 31%**（129,127 / 414,662）**且**测试一行不增；或者
- 必须同时删 main 和 test，因为 main 全删也只剩 164,465 行非-main 代码。

**这不是「努力就能做到」的量级，是「架构目标与代码现实不匹配」。**

### 为什么这个目标当初看起来可行

`T7-0 §5` 估算时假设「−129k 行相当于全仓 22%，不是顺手清理量级」，
但**没有核算 test 源集的占比**。test 占 25.3% 且全部是有效断言（`test-gate` 用
6,618 用例 / `passed_floor` 6,591 锁着它），这一块基本不可压。

## 二、死代码：真实规模是 4 个符号，不是几百个

`scripts/arch/dead-symbols.py` 的实测输出：

```
scanned 2678 java file(s); 53585 member declaration(s); 67309 distinct identifiers

SAFE (private, zero references anywhere): 23 symbol(s) in 3 file(s)
REVIEW (non-private, zero references):   663 symbol(s) in 221 file(s)
```

### SAFE 的 23 个到底是什么

| 文件 | 数量 | 性质 | 可删 |
|---|---:|---|---|
| `IjkMediaPlayer.java` | **19** | `MEDIA_*` 常量与 `native_*` / `_set*` / `postEventFromNative` —— **JNI 反射按名字查找的入口** | ❌ 删了运行期崩 |
| `DanmakuSettingPanel.java` | 2 | `appearancePhone` / `timingPhone` 两个方法 | ✅ 可删 |
| `GitCloudDialog.java` | 2 | `downloadFolderPicker` / `downloadFilePicker` 两个字段 | ✅ 可删 |

**真正可删：4 个符号，估计 10–20 行。**

### REVIEW 的 663 个为什么不能当回收源

工具自己的注释写得很清楚：

> NOT safe to delete blindly: reflection, tests, XML/manifest names, generated code
> and framework callbacks all reach members without a source reference.

而且它记录了两次真实事故：

> Two deletions broke the build this way:
> - `VodApiTest` asserts `VodSiteCatalog` contains a specific call string;
> - `TmdbDetailActivityLayoutTest` asserts two `TmdbPhotoAdapter` construction lines
>   that happen to live inside `showMovieDialog` / `showTmdbEpisodeDialog`.
> Neither test names those methods, so no name-based scan can find the lock.

**这 663 个是「名字没被引用」的成员，不是「代码没被执行」的成员。** 逐个人工确认
663 个成员的代价远超它能换来的行数收益（保守估计每个平均 8 行 → 约 5,300 行，
但要 663 次人工判断 + 663 次测试验证）。

## 三、已经做到的部分（真实、可验证）

| 批次 | 动作 | `java_lines` | 口径是否漂移 |
|---|---|---:|---|
| T8-1 | 抽 `:device` + 新增 `DeviceModeResolver` 契约 | 579,202 → 579,228（**+26**） | 否 |
| T8-2 | 删 18 个 flavor 时代死 helper | 579,228 → 579,127（**−101**） | 否（`source_text_locks` 215→215，cases 1517→1517） |

累计净减 **101 行**。按 3 批 −3,000 的轨道算，差了 30 倍。

### 曾经接近成功但必须放弃的那条路

把 172 处 `read(...)` 私有 helper 收敛到共享类，实测：

| 指标 | 变化 |
|---|---|
| `java_lines` | 579,228 → 578,979（**−249**，真实） |
| `source_text_locks` | 215 → **173**（**假象**：测试仍在读源码文本，只是不再匹配正则） |
| 若补正则以免漂移 | 173 → **241**（把原口径漏计的 68 个类暴露出来，`_max: 218` 立刻红） |

**−249 行是真实的，但它不值得用「指标口径漂移」来换。** 整批已 revert，未提交。

## 四、`450,000` 该怎么处理（三个选项）

| 选项 | 内容 | 代价 |
|---|---|---|
| **A（推荐）** | **重定目标**：把 `java_lines` 的阶段 5 目标从 450,000 改为 **`main ≤ 360,000`** 这类只针对生产代码的口径，并把 test 排除在目标之外 | 需新 ADR + 改 `debt-baseline`；但目标从此可度量、可达 |
| B | 保留 450,000，接受它在阶段 5 内不达成，记进 `ADR-0021` 的后果章节 | 门禁永远红，等于豁免失效；`expires_stage: 6` 会机械判红 |
| C | 硬删 test 代码换取数字 | 违反「不丢覆盖」底线，且 `test-gate` 的 6,618 基数与 `passed_floor` 6,591 会立刻崩 |

**推荐 A**，理由：450,000 这个数字来自主方案 §7，它是在**单包化之前**按
「删掉一份 flavour 重复实现（约 40k 行）+ 模块化去重」估的。c6 已经把 flavour
重复消掉了（`dup_files: 0`、`dup_lines` 归零），那部分额度已经被用掉；
剩下的 129k 无处可来。**目标没有跟着 c6 的实际结果重算过。**

## 五、下一条动作

1. 起草 ADR-0026：把 `java_lines` 的阶段 5 目标改为按 `main` 计量
   （建议 `main ≤ 360,000`，即从 414,662 再减 54,662，约 13%——
   这是「模块化 + 去重 + 状态对象化」能覆盖的量级）；
2. 该 ADR 与 `debt-baseline` 的 `approved-drift` 到期条件（`expires_stage: 6`）
   需要一起改，因为当前 drift +2,400 的回收承诺正是以 450,000 为锚。
3. 在此之前，B 线继续做口径中性的回收（死代码、重复合并），A 线继续抽模块——
   两条线都真实有效，只是不能承诺 450k。

---

# 六、第二梯队 5 个叶子为什么一个都没抽成（实测）

T7-0 §4.2 列出 5 个「各只有 1 条出边」的候选。本轮实测了两个，
结论一致：**它们的出边不是一条边，而是一条通往 16k+ 行主体的边。**

## 6.1 `impl`（15 文件 266 行）—— 没有回边，但被 `bean` 卡住

好消息：`bean → impl` 的回边**根本不存在**，不需要任何去环手法。

实测依赖：

```
impl -> bean : Config, Live, Site, Value   （4 个类型，各被 1 个文件引用）
impl -> 其他 tv 包 : 无
bean -> impl : 无
```

坏消息：`impl` 要独立，必须先有 `:bean` 模块；而 `bean` 是 93 文件 16,471 行，
其类型依赖 `App`、Room（`@Entity`/`@PrimaryKey`）、Gson。搬它不在本轮范围
（指令 §4 明确禁止）。

**唯一不需要动 bean 的路径**：把这 4 个 bean 类型下沉到 `:core`。但 `Site` 565 行、
`Config` 500 行、`Live` 437 行、`Value` 127 行，合计 1,629 行，且都带 Room 注解 ——
下沉等于新建一个 `:bean` 雏形，与「禁止为了能抽而搬 bean」的精神冲突。

## 6.2 `update`（12 文件 795 行）—— 出边是 `App` + `utils`

```
update -> App.post(...)         6 处（HttpUpdateTransfer 3、OciUpdateTransfer 3）
update -> utils.Task.submit     2 处
update -> utils.GithubProxy     2 处
utils -> update                 无回边
```

`App.post` 是 ADR-0009 明令禁止在模块内使用的静态服务定位器；
`Task` / `GithubProxy` 在 `utils`（84 文件 15,647 行）。

要抽 `update` 必须先做两件事：把 `App.post` 换成注入的执行器、把 `Task` 与
`GithubProxy` 下沉到 `:core`。这两件都是「为抽模块而改生产代码语义」，
不属于本轮的「零行为变化」约束。

## 6.3 结论：第二梯队的真实前置条件

| 候选 | 出边（名义） | 出边实际指向 | 前置条件 |
|---|---|---|---|
| `impl` | 1（→bean） | bean 的 4 个类型（1,629 行，带 Room） | 先有 `:bean`，或下沉那 4 个类型 |
| `update` | 1（→utils） | `App`（6 处静态调用）+ `utils` 的 2 个类 | 先解 `App.post` 并下沉 `Task`/`GithubProxy` |
| `ai` / `gitcloud` / `theme` | 1 | 分别指向 `bean` / `web` / `setting` | 同上，且目标更大 |

**这 5 个「叶子」之所以是叶子，是因为 `dep-graph.sh` 的边粒度是「包 → 包」，
不是「类 → 类」。** 一条「`impl → bean`」在图上是一条边，在现实里是 4 个具体类型的
耦合。剥洋葱的正确粒度应当是类型级，而不是包级 —— 这是 T7-0 §4.2 的排序方法本身
需要修正的地方。

## 6.4 下一条动作（修正后）

1. **先建 `:bean` 的价值评估**：`bean` 是 93 文件 16,471 行、被 25 个包引用（in=25，
    全仓第二）。它一旦独立成模块，`bidirectional_pairs` 里以它为端点的 6 对
    （`api↔bean` 91、`bean↔playback` 62、`bean↔utils` 62、`bean↔setting` 45、
    `bean↔db` 28、`bean↔following` 20）会同时具备「可判定方向」的前提。
    这是比抽任何一个 266 行小包都高价值的一步。
2. 但 `bean` 内含 `App` 依赖与 Room 实体，必须先做 `App` 解耦 ——
    那是 ADR-0009 的收尾工作，不是模块抽取。

---

# 七、`VideoActivityTv` / `VideoActivityPhone` 的 1,599 行重复为什么不能机械提取（2026-12-01 追加）

ADR-0026 把「大文件状态对象化 ~20,000 行」列为 `main ≤ 360,000` 的最大单项。
本批实测了其中最大的一对，结论：**重复是真的，但提取的前提条件不成立。**

## 7.1 重复规模（实测）

```
VideoActivityTv.java    13,245 行，749 个方法
VideoActivityPhone.java 11,948 行，906 个方法
共同方法名：474 个
其中方法体逐字相同：263 个，合计 1,599 行
```

1,599 行是真实可回收量 —— 如果能把其中一份删掉。

## 7.2 为什么不能删

先用「不出现 `this.` / `mXxx` 字段」当启发式筛出 138 个「疑似纯静态」方法（561 行），
逐个看方法体后发现**这个启发式是错的**：

```java
private String getTmdbVodPic() {                     // "无 this." -> 被判为纯静态
    return Objects.toString(getIntent().getStringExtra("tmdb_vod_pic"), "");
}                                                    // 但 getIntent() 是 Activity 实例方法
private boolean isAutoMode() {
    return autoMode;                                 // autoMode 是隐式 this.autoMode
}
private Flag findPreferredFlag(List<Flag> flags, String episodeUrl) {
    FlagPreferenceCache.FlagPreference preference = FlagPreferenceCache.get().get(getKey(), getId());
    ...                                              // getKey() / getId() 都是实例方法
}
```

**没有 `this.` 前缀不等于不依赖实例状态。** 这 138 个全部依赖隐式 `this`。

## 7.3 两个类的上下文差异

| 项 | `VideoActivityTv` | `VideoActivityPhone` |
|---|---|---|
| 基类 | `PlaybackActivity` | `PlaybackActivity` |
| 实现接口数 | **13** | **17** |
| 各自独有的接口 | `FlagAdapterTv`/`EpisodeAdapterTv`/`ControlDialogTv` 等 Tv 版 | `DanmakuDialog.Host`、`PluginSurface.ImmersiveAware`、`InfoDialog.Listener` 等 |
| 共有接口 | `Clock.Callback`、`TrackDialog.Listener`、`QualityAdapter.OnClickListener`、`CastDialog.Listener`、`SubtitlePlaybackSession.Host`、`NovelReaderHost` 等 | 同左 |

两类的字段、内部适配器类型（`FlagAdapterTv` vs `FlagAdapterPhone`）、回调签名都不同。
那 263 个「逐字相同」的方法，其相同性来自**它们调用的成员恰好同名同签名**，
而不是它们不依赖上下文。

## 7.4 结论

**机械提取（把重复方法搬到共享父类/工具类）需要先做状态对象化**——即把
`autoMode`、`getKey()`、`getIntent()` 依赖的那些状态从 Activity 里抽成显式对象，
再让方法接受那个对象。那是主方案 §4.6「垂直切片 + 状态下沉」的完整工作量，
不是「删一份重复」。

这与 ADR-0025 记录的是同一类判断错误：**「看起来能机械处理」的东西，
在真实依赖图前不成立。**

## 7.5 对 `main ≤ 360,000` 的影响

ADR-0026 把「大文件状态对象化 ~20,000 行」列为第一项来源。本节证明**这一项的真实
前置条件是阶段 6 的状态对象化**，不是本轮的清理。因此：

- `main ≤ 360,000` 仍然是正确的目标（它本来就写着「上述五项各按其自身 ADR 完成」）；
- 但**本轮的先验概率应当下调**：A 线抽模块与 B 线去重能贡献的，
  大约是本 ADR 表格里的「剩余重复 helper / 死代码 ~5,000」那一行，
  而不是前两行的 28,000。

**这是对 ADR-0026 的一个补正，不是推翻**：目标不变，回收的时间分布要重新理解。

---

# 八、正则调用图不可用（2026-12-01，第五次实测）

在 `java_lines` 578,482、距 578,289 差 193 行时，尝试用「一次性索引」找零调用成员。
三次尝试全部给出不可用的结果，记录如下以免后续重复。

## 8.1 三次尝试与误报率

| 方法 | 结果 | 为什么不可用 |
|---|---|---|
| 逐类 `grep -rl <ClassName>` 全仓 | 跑了 400 秒未完成 | O(n²)：约 2,700 文件 × 每个候选类 |
| 单次遍历统计标识符出现次数（`counts[ident] <= 2` 判死） | **0 个** | 反向误报：几乎所有类名在 javadoc/字符串里都出现 ≥3 次 |
| 「声明数 vs `name(` 总数」per-file 判死 | **13,815 个**（`Setting.java` 报 179 个） | 正向误报：正则把 `@Test` 注解、泛型、lambda 参数、`new Foo(` 都算成声明 |

**13,815 这个数字本身就是证明**：`Setting.java` 有 1,061 个静态调用点（`guard.sh` 实测），
却报 179 个「零调用方法」。正则无法区分「声明」「调用」「注解」「构造器」。

## 8.2 唯一可靠的结论

用同一套正则，只有在一份**明确排除框架契约**的小范围上才给出可信结果：

```
History 的 53 个 accessor -> 3 个零调用（getKernelByFlag / getLegacyKey / getSpeedOverride）
```

这三个是真的（`bean/History.java` 600+ 行，accessor 之间无互相调用）。
但即使删掉它们，收益也只有约 10 行。

## 8.3 与前四次的共同结论

| 轮次 | 尝试 | 结论 |
|---|---|---|
| ADR-0025 | 用 `source_text_locks` 驱动回收 | 口径缺陷，83% 是「测试读了文件」 |
| T8-0 §2 | `dead-symbols.py` SAFE 类别 | 全仓只有 23 个符号，19 个是 JNI 反射入口 |
| T8-4 | `VideoActivityTv/Phone` 1,599 行重复机械提取 | 全部依赖隐式 `this`，需先状态对象化 |
| T8-2/5/6 | REVIEW 663 个候选逐个核实 | 绝大多数是 `@Override`/接口/方法引用目标 |
| 本节 | 正则调用图 | 误报率 0% 或 3000%，不可用 |

**五次独立实测指向同一结论：这个仓库没有可机械回收的大块死代码。**
`main ≤ 360,000` 的 −54,017 行必须来自主方案 §4.6 的状态对象化，
而那是需要设计、评审与逐块验证的工程，不是「再扫一遍死符号」。

## 8.4 对后续批次的建议

**停止**继续用 `dead-symbols.py` / 正则扫描找可删代码。下一轮若要做 B 线，应当是：

1. **状态对象化专项**（主方案 §4.6）：按 `VideoActivityTv` → `VideoActivityPhone`
   → `TmdbDetailActivity` → `PlayerManager` 的顺序，先为每个抽出状态对象，
   再删重复方法。这是 ADR-0026 表格里 28,000 行的实际来源。
2. **或将 `main ≤ 360,000` 按实际可达成节奏重新分期**，而不是当作本轮即可推进的目标。

继续扫描只会重复本节的误报。

---

# 九、`History` 的「5 个已知死 getter」不存在（2026-12-01 实测）

§5 批次 4 点名的交付之一：

> 重点看：`*Tv` / `*Phone` 双实现里已确认不再走到的分支、`History` 的 **5 个已知死 getter**
> （`T7-0` 提到过）。

逐项核查结果：**这条不存在，且出处也对不上。**

## 9.1 `T7-0` 里没有这个记载

```
grep -n "getter" docs/tasks/T7-0-stage5-assessment.md   → 无输出
```

`T7-0`（阶段 5 前置评估）通篇没有讨论 `History` 的 getter。指令引用的出处不成立。

## 9.2 按 `dead-symbols` 口径找到的 3 个「零调用 getter」全部不可删

用「本文件内声明 vs 全仓 `name(` 计数」筛出 3 个零调用 getter：

```
getKernelByFlag     all refs = 1（仅声明行）
getLegacyKey        all refs = 1
getSpeedOverride    all refs = 1
```

删除后**编译立即失败**：

```
History.java:92:  错误: Cannot find getter for property.
History.java:115: 错误: Cannot find getter for property.
History.java:135: 错误: Cannot find getter for property.
```

原因：`History` 是 Room `@Entity`（`History.java:47`），这 3 个字段都带
`@ColumnInfo`：

| 字段 | 注解 |
|---|---|
| `speedOverride` | `@SerializedName("speedOverride")` + `@ColumnInfo(defaultValue = "0")` |
| `legacyKey` | `@SerializedName("legacyKey")` + `@ColumnInfo(defaultValue = "")` |
| `kernelByFlag` | `@SerializedName("kernelByFlag")` + `@ColumnInfo(defaultValue = "")` |

**Room 在编译期按 JavaBean 约定查找 getter/setter。** 源码里零调用是必然的——
调用方是注解处理器生成的 `HistoryDao_Impl`，不在 `.java` 源码树里。
它们的配对 setter 反而有外部调用（3 / 1 / 2 处），正好证明这些字段是「只写不读」的
持久化列，而不是死代码。

改动已 `git checkout` 回退，未提交。

## 9.3 排除 Room/Gson 字段后，剩余 getter 全部在用

把 `History` 的 47 个 getter 按「背后字段是否带 `@ColumnInfo`/`@SerializedName`/
`@PrimaryKey`/`@Ignore`」切开：

| 类别 | 数量 | 能否删 |
|---|---:|---|
| Room / Gson 字段的 getter | 33 | ❌ 注解处理器调用 |
| 计算型 getter（无对应字段） | 15 | 逐个实测 |

15 个计算型 getter 的**外部引用数**（全仓 `app/src`）：

```
getDisplayIdentity 3   getEpisode 952   getFlag 474         getPlaybackTimeText 9
getRevPlayHint 2       getRevPlayText 4 getSiteKey 196      getSiteName 50
getSiteVisible 12      getSubtitleSourceObject 7            getUpdateTime 6
getVodId 107           isCrossSourcePlayback 13             isCurrentSourceAvailable 3
isNearEnding 5
```

**最少的也有 2 处外部调用。`History` 里没有任何真正可删的 getter。**

## 9.4 结论

- §5 点名的「`History` 的 5 个已知死 getter」**不存在**：出处（`T7-0`）没有该记载，
  仓库当前状态也不存在 5 个（甚至 1 个）可删的 getter。
- 本次尝试删除的 3 个「零调用」getter 是 Room 实体列的访问器，**由注解处理器调用**。
  这是本仓库里第三次遇到「源码零引用但运行期必需」的成员（前两次：IJK 的 JNI
  反射入口、Glide 的 `@GlideModule`）。
- **教训**：`dead-symbols.py` 与任何基于源码文本的调用图，都必须把注解处理器
  （Room / Gson / Glide / Hilt 等）当作「隐形调用方」。判断一个成员是否可删，
  至少要多看一步：它的字段上有没有 `@ColumnInfo` / `@SerializedName` / `@Keep`。
