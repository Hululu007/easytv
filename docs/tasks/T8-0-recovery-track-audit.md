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
