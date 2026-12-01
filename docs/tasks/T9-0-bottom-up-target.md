# T9-0：自下而上的目标重定（5 项实测 + 加总 + 执行清单）

> 本批**只测量，不改代码**。产出是本文 + ADR-0037。
> 目标不是先定再找路，而是「每一项实测能减多少，然后把它们加起来」。

## 0. 基线（`master@847a577`，`bash scripts/arch/metrics.sh`）

```
java_files      2,694
java_lines      577,632
main_java_lines 409,804        <- 阶段 5 的目标口径
source_text_locks        206   （口径低报，语义口径 241，见 ADR-0025）
source_text_lock_cases 1,507   （语义口径 1,659）
```

注：指令里写的 `main_java_lines = 414,624` 是 ADR-0026 定稿时的值；
T8 期间 `:gitcloud` 抽模块（`2daf44f`，−2,741）与后续清理已把它降到 **409,804**。

---

## 1. 五项实测

### 1.1 大文件状态对象化 —— 可搬上限 **1,320 行**

**命令**

```bash
for f in VideoActivityTv TmdbDetailActivity VideoActivityPhone PlayerManager; do
  python -I scripts/arch/slice-candidates.py \
    --path app/src/main/java/com/fongmi/android/tv/{ui/activity,player}/$f.java --min-lines 50
  python -I scripts/arch/zero-dep-pool.py app/src/main/java/com/fongmi/android/tv/.../$f.java
done
```

**输出摘要**

| 文件 | 行数 | `slice-candidates` | `zero-dep-pool` | 搬走后宿主 |
|---|---:|---:|---:|---:|
| `VideoActivityTv` | 13,258 | 36 分量 / **606 行** | 38 方法 / 273 行 | 12,652 |
| `TmdbDetailActivity` | 12,841 | 31 分量 / **141 行** | 2 方法 / 31 行 | 12,700 |
| `VideoActivityPhone` | 11,848 | 43 分量 / **573 行** | 59 方法 / 385 行 | 11,275 |
| `PlayerManager` | 9,806 | 75 分量 / 8,432 行 ❌ **假象** | 37 方法 / 333 行 | —— |

**回答**：前三个文件在「方法调用 + 字段闭包」判据下可搬 **606 + 141 + 573 = 1,320 行**，
搬走后宿主分别剩 12,652 / 12,700 / 11,275 行。三者合计仍是 **36,627 行**，
离「每个 ≤800 行」差 34,000+ 行——**ADR-0013 的结论在跨三个文件后依然成立**。

`PlayerManager` 的 8,432 行是工具口径假象：495 个方法通过 176 个实例字段几乎全部互联，
工具把整个类判成一个封闭分量。搬它 = 改名，`java_lines` 净变化 0。

### 1.2 `PlayerManager` 按 §4.6.3 拆 5 类 —— 净减 **0 行**

**理由（实测而非推断）**：`java_lines` / `main_java_lines` 都是**按文件行数求和**。
一个 9,806 行的类拆成 5 个类后，新增 4 个 `package` 行、4 个 import 块、4 段 javadoc，
总行数**上升**几十行。

ADR-0026 写的是「拆 5 类后的**重复消除** ~8,000 行」——那是一个复合命题，
第二半（拆完浮现的重复）本批没有任何可测依据。**拆分类动作本身记 0。**

### 1.3 media3 namespace 去重 —— 真重复 **0 行**

**命令**

```bash
find app/src/main/java/androidx/media3/mpvplayer -name '*.java' | wc -l          # 48
find app/src/main/java/androidx/media3/mpvplayer -name '*.java' -exec wc -l {} + # 14,941
# 归一化（去 package 行、去行注释、压缩空白）后与 app/src/main/java/com/** 逐字比对
```

**输出摘要**

```
mpvplayer files: 48   byte-equal(normalized) against com/**: 0
third_party/mpv-player-jni/tests/java/androidx/media3/mpvplayer: 1 file (IsoCacheTestSupport)
app/src/test/java/androidx/media3/mpvplayer: 51 files 5,116 行（测试，不计入 main）
```

**回答**：48 文件 14,941 行是**唯一实现**，与 `com/**` 零重复。ADR-0007 说的是
「迁包」，迁包不改行数；ADR-0026 把它误解成了「去重」。

补充实测：该包对 `com.fongmi` 有 **43 处 import、7 个文件**，`R`/databinding = **0**。
所以它既不能整包成模块，也没有重复可去。

### 1.4 `Setting` 收敛 —— 纯样板 **461 行**

**命令**

```bash
python -I scripts/arch/setting-calls-classify.py
# 加：逐方法解析 Setting.java 的方法体，筛「body 只含 1 次 Prefers.* 调用、无控制流、≤2 个分号」
```

**输出摘要**

```
non-ui Setting.* calls: 91
  class 1 (pure, migratable):  15
  class 2 (composite, stays):  28
  class 3 (stateful, stays):   48

Setting.java: 1,576 行 / 256 方法
  纯 Prefers.* 委托方法: 149 个，合计 461 行
```

**回答**：把 149 个纯委托方法收敛成「按 key 的表 + 一个通用读写器」，
可删 **461 行**（`Setting.java` 1,576 → 约 1,115）。

**关键限制**：`setting_static_callsites` 是 **1,055 处 / 135 文件**。这 165 行
（1,055 − 890 保留）调用点不会因为内部实现变化而消失——收敛削的是 `Setting.java`
的样板，不是调用点。ADR-0026 写的「1,061 → ≤50 带出的样板 ~6,000 行」，
6,000 这个数没有实测支撑。

### 1.5 重复 helper / 死代码 —— **3,710 行**（重复方法体）+ **安全类死代码 ≈ 0**

**命令**

```bash
python -I scripts/arch/dead-symbols.py
# 加：遍历 main 全部 1,553 文件，按花括号配平提取方法体，
#    归一化（去空白 + 去行注释）后按 body 分组
```

**输出摘要**

```
dead-symbols.py:  SAFE 0 个（已清空）；REVIEW 563 个 / 191 文件
  其中 19 个是 IjkMediaPlayer 的 JNI 反射入口（删了运行期崩）
  1 个是 VideoActivityPhone 的 KARAOKE_RESULT_ACTION_NONE（无引用常量）

重复方法体（main，非平凡 body = 归一化后 >300 字符）：
  methods scanned: 29,862   非平凡 body: 8,255
  duplicate body groups: 253
  reclaimable lines (每组留一份): 3,710
    其中 body 内无 this / super: 218 组 -> 3,011 行
    全部组都是跨文件重复（cross-file = 3,710）
```

**回答**：

- **死代码可回收 ≈ 20 行**（1 个常量 + 少数未使用 import）。SAFE 已清空，
  REVIEW 563 个里绝大多数是 `@Override` / 接口实现 / 方法引用目标 / 注解处理器入口
  （Room / Gson / Glide），前三轮已三次踩坑（IJK JNI、Room getter、Glide `@GlideModule`）。
- **真正的回收源是重复方法体 3,710 行**，其中 **3,011 行**的 body 不含
  `this` / `super`，是最可能机械提取的部分。剩下的 699 行需要逐组判断。

抽取方式：把重复 body 提取到共享静态工具类，各调用点改为调用工具方法。
每提取一组，删掉的副本行数减去工具方法占用的行数就是净减。

---

## 2. 加总

| # | 项目 | ADR-0026 估算 | **实测** | 可信度 |
|---|---|---:|---:|---|
| 1 | 大文件状态对象化 | ~20,000 | **1,320** | 高（两个独立工具一致） |
| 2 | `PlayerManager` 拆 5 类净减 | ~8,000 | **0** | 高（算术事实） |
| 3 | media3 namespace 去重 | ~3,000 | **0** | 高（逐文件比对） |
| 4 | `Setting` 收敛样板 | ~6,000 | **461** | 中（149 个纯委托可精确计数） |
| 5 | 重复 helper / 死代码 | ~5,000 | **3,730** | 中（3,710 需判断「同名是否同义」） |
| | **合计** | **~42,000** | **5,511** | |

```
新目标：main ≤ 404,293          （409,804 − 5,511）
```

### 2.1 为什么这个数是可达的

因为每一项都附带一个**可执行、可复现的命令**，且每项的产出一一对应：

- 1,320 行：`slice-candidates` 已列出 110 个封闭分量的成员名单，逐个搬即可；
- 461 行：149 个方法名已可精确列出，收敛成表驱动；
- 3,710 行：253 个重复组已可精确列出，逐组提取。

**没有一项依赖「状态对象化」这种需要设计+评审的大工程。**

### 2.2 与 `main ≤ 360,000` 的差距

```
404,293 − 360,000 = 44,293 行
```

这 44,293 行**没有实测来源**。ADR-0026 以为它来自「状态对象化 20,000 + 拆类 8,000 +
media3 3,000」，而这三项实测合计 1,320。

**按指令 §0.3 第四条：加总后仍达不到 360,000，就把 360,000 改掉。**
新目标定为 **`main ≤ 404,293`**。这是阶段 5 行数目标的**第二次下调**，
理由与第一次（450,000 → 360,000）完全同类：算式里的项实测为 0。

---

## 3. 执行清单（按「减行数 ÷ 风险」排序）

风险按「行为改变可能性 × 验证成本」估：1 = 纯提取零语义、5 = 需改动控制流。

> **本节已按批次实测回填。原始估算列保留作对照，实测列是权威值。**

| 序 | 项 | 原估 | **实测净减** | 风险 | 状态 |
|---|---|---:|---:|---:|---|
| **1** | 重复方法体提取 | ~3,011 | **127** | 2 | ✅ 已执行（ADR-0039） |
| **2** | `Setting` 纯委托收敛（149 方法 → 表驱动） | 461 | **−12（净增）** | 1 | ❌ **删除**（ADR-0044） |
| **3** | 大文件封闭分量提取（110 个分量） | 1,320 | **接近 0**（搬走 ≠ 减行） | 3 | ❌ 不做（ADR-0013） |
| 4 | 剩余重复组（含 `this`/`super` 的 35 组） | ~699 | 未测 | 4 | 保持原估，未执行 |
| 5 | `PlayerManager` 拆 5 类 | 0 | 0 | 5 | ❌ 不建议 |
| 6 | media3 去重 | 0 | 0 | — | ❌ 不存在重复 |
| 7 | 死代码清理 | ~20 | ~20 | 2 | 收益过低 |
| —— | **模块抽取（清单外）** | —— | **−5,437**（`:tts` −2,718 + `:cache` −2,719） | 3 | ✅ 已执行（ADR-0040 / 0043） |

### 3.0 回填结论：清单前三项全部落空

| 项 | 原估 | 实测 | 差异 | 估算方法错在哪 |
|---|---:|---:|---|---|
| 第 1 项 重复方法体 | 3,011 | 127 | −96% | 用「body 不含 `this`/`super`」当「不依赖实例状态」（ADR-0013 §7.2 已记过同一错误） |
| 第 2 项 `Setting` 收敛 | 461 | **−12** | 方向相反 | 那 149 个是**公开 API 薄封装**，签名必须保留；137 个已是理论最小形态（3 行）（ADR-0044） |
| 第 3 项 封闭分量 | 1,320 | ~0 | −100% | 「搬走」不等于「减行」，新类的 package/import 会吃掉收益（ADR-0013） |

**三项合计原估 4,792，实测合计 115。**
而清单外的两项模块抽取贡献了 **5,437**——是清单前 3 项的 47 倍。

**这份清单本身就是「自上而下估算」的失败样本。**
教训：估算之前先按类别归并（ADR-0043 的出边归并、ADR-0044 的「公开 API 不是样板」），
而不是按「看起来像什么」排序。

### 前 3 项要点

**第 1 项（重复方法体）**
- 起点：3,011 行 / 218 组（body 无 `this`/`super`）。
- 风险点：**同名不等于同义**。必须先按「参数类型 + 返回类型 + body 完全一致」三重匹配，
  再逐个确认它们是同一契约而非巧合（例如两个对话框各自的 `dismissWithAnimation`）。
- 验证：提取后跑 `--tests 'com.fongmi.android.tv.<包>.*'`，外加受影响模块 `assemble*Debug`。

**第 2 项（Setting 收敛）**
- 起点：149 个纯委托方法，461 行。
- 风险点：`Setting` 的方法名被 **1,055 处调用点**引用，方法签名必须逐字保持；
  只能改内部实现，不能改 `public` 面。实测 class 2/3（76 个方法）**不能迁**。
- 验证：`--tests 'com.fongmi.android.tv.setting.*'` + `guard.sh`（`setting_static_callsites` 应不变）。

**第 3 项（大文件封闭分量）**
- 起点：`VideoActivityTv` 606 行 / 36 分量、`VideoActivityPhone` 573 行 / 43 分量、
  `TmdbDetailActivity` 141 行 / 31 分量。
- 风险点：这是 ADR-0013 已经走过一遍的路（路径 A 三批共 −129 行，
  `java_lines` 反而 +22）。**搬走不改总行数**——只有「新类不产生额外 import/javadoc 开销」
  时才净减，实际往往接近 0。
- **预估修正**：本项在 `main_java_lines` 口径下实际净减应显著低于 1,320，
  很可能在 300–600 之间。若实测低于批次 0 估值的 30%（即 < 924），
  按指令要求停止并在本文更新清单，说明「搬走 ≠ 减行」这个口径错误。

---

## 4. 批次 0 退出检查

| 要求 | 状态 |
|---|---|
| 5 项实测可减行数 | ✅ 本文 §1，每项附命令与输出摘要 |
| 加总新目标 + 可达性说明 | ✅ 本文 §2，`main ≤ 404,293` |
| 按减行÷风险排序的执行清单，前 3 项可立刻开工 | ✅ 本文 §3 |
| 达不到 360,000 就改，并在 ADR 写明第二次下调原因 | ✅ ADR-0037 §Consequences |
| ADR-0037 落盘并裁决 0013 vs 0026 | ✅ 选 A，ADR-0013 成立 |
| `guard.sh` 绿且指标不变 | 见提交信息 |

## 5. 复现

```bash
bash scripts/arch/metrics.sh                     # 基线 5 数字
python -I scripts/arch/slice-candidates.py --path <file> --min-lines 50
python -I scripts/arch/zero-dep-pool.py <file>
python -I scripts/arch/binding-candidates.py --max-views 3
python -I scripts/arch/setting-calls-classify.py
python -I scripts/arch/dead-symbols.py
```

---

## 6. 批次 2 实测回填：清单第 1 项的估算错了 96%

批次 2 执行了清单第 1 项（重复方法体提取）。**结果比批次 0 的估算少 96%**，
按指令要求先停下来更新清单，而不是硬凑。

### 6.1 估算错在哪里

批次 0 用的判据是「方法体里没有出现 `this` / `super`」，据此得出 219 组 / 3,024 行。
**这个判据是错的，而且 ADR-0013 §7.2 已经记录过同一个错误**：

```java
private boolean isAutoMode() {
    return autoMode;          // 无 this.，但 autoMode 是隐式 this.autoMode
}
private String getTmdbVodPic() {
    return Objects.toString(getIntent().getStringExtra("tmdb_vod_pic"), "");
}                             // 无 this.，但 getIntent() 是 Activity 实例方法
```

改用「body 中是否引用**本类声明的字段名或方法名**」这个真正的判据重测：

| 判据 | 组数 | 可回收 |
|---|---:|---:|
| `this`/`super` 字面（批次 0，**错**） | 219 | 3,024 |
| 实例字段/方法名引用（批次 2，**对**） | **18** | **197** |

### 6.2 第二个错误：提取方式的净收益 ≠ 搬走的行数

即使组本身是纯静态的，「在原处留一个委托包装」会把收益吃掉：

- 某组 3 份副本共 24 行 → 提到 helper 后，每处留 3 行包装，净减 24 − (8×2) ≈ 8 行；
- 若 helper 需要**新建文件**，新文件的 package + imports + javadoc ≈ 30 行，
  小于 3 份 × 8 行的小组会**净增**。

实测案例：`array(JsonObject,String...)`（3 处）+ `sha256(File)`（2 处）提到两个新
helper 文件后，`main_java_lines` 从 409,722 **涨到 409,751（+29）**，整批已回退。

### 6.3 净收益为正的三条判据（批次 2 提炼）

一条提取要真的减行，必须同时满足：

1. **宿主已存在** —— 目标是现有基类/工具类（`BaseBottomSheetDialog`、`BaseActivity`、
   `SiteRuleMatcher`），不新建文件；
2. **调用点直接改绑**，不留委托包装；或包装的成本小于删掉的副本；
3. **副本数 ≥ 3**，否则 2 份 × 8 行抵不过包装开销。

### 6.4 批次 2 实际交付（−127 行）

| 提取 | 副本 | 宿主 | 净减 |
|---|---:|---|---:|
| `configureWindow(Dialog)` → `BaseBottomSheetDialog.applyStableWindow` | 8 | 已有基类 | 82 |
| `matchesRule(List,Site)` + `findSite(String)` → `SiteRuleMatcher` | 5 + 3 | 新建（一次性） | 24 |
| `findMarqueeRange(RecyclerView)` → `BaseActivity` | 2 | 已有基类 | 19 |
| 回退：`array` / `sha256` → 两个新 helper | 3 + 2 | 新建×2 | **+29** |
| **合计** | | | **−127** |

```
main_java_lines: 409,804 → 409,677（净 −127）
```

### 6.5 对总目标的修正

清单第 1 项从「~3,011」修正为「**约 200**」（剩余 18 组 / 197 行，按 6.3 的判据
多数仍不划算）。这意味着：

```
原目标  main ≤ 404,293（需 −5,511）
按批次 2 实测重排后可达：约 −500 ~ −800
```

**`main ≤ 404,293` 也不再可达。** 这是第三次下调，理由与上两次同类：
清单里最大的一项（3,710 行重复方法体）实测只有 197 行满足「宿主已存在 + 纯静态」，
其余 3,513 行要么依赖实例状态（需状态对象化，即 ADR-0013 否掉的那条路），
要么提取成本高于收益。

### 6.6 这个仓库的减行上限（三次独立测量的一致结论）

| 测量轮次 | 来源 | 实测可回收 |
|---|---|---:|
| T8-0 §2 | 死代码 SAFE | ~20 |
| T8-0 §7 | `VideoActivityTv/Phone` 机械提取 | 0（全部依赖隐式 this） |
| T8-8 | 7 个零引用类 | 783 |
| T8-15/18 | 未使用 import + 孤儿常量 | 约 100 |
| **T9-0 批次 2** | **重复方法体（全仓 253 组）** | **197** |

把「搬走」误当「减行」是这个仓库反复踩的坑：T8-21 的 `:gitcloud` 抽模块让
`main_java_lines` 降 2,741 是**真实**的（模块迁出 app 桶），但那是一次性的模块边界变化，
不是可重复的「清理」。**在不动模块边界、不删功能、不做状态对象化的前提下，
本仓库的剩余可回收行数量级是 1,000 行左右，不是 54,000。**
