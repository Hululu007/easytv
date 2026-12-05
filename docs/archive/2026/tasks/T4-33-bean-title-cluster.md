# T4-33：`bean↔title` 断开（22 → 21）——搬的是一个解析簇，不是一个类

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

`bean↔title` 标称 3/5。核查这 8 条边是否同为「工具类放错包」，能搬则断。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| `deps.bidirectional_pairs` | ≤20；本批须下降 | **22 → 21** |
| `bean ↔ title` | 断开 | **已断** |
| `totals.java_lines` | 只减不增（对照基线） | 基线 577,102 → **577,042**（-60） |
| `totals.java_files` | ≤2701 | 2700（纯移动，无新增） |
| `extremes.max_package_lines` | ≤93,249 | **92,939**（player） |
| `guard.sh` / `--self-test` | rc=0 | rc=0 / rc=0（6/6 捕获） |
| `test-gate` 双变体 | rc=0 | rc=0（mobile 6,229 过 / leanback 6,041 过） |
| 双变体 `assemble*Debug` | 通过 | mobile 0m35s / leanback 0m27s |
| `approved-drift.json` | 不新增 | **未新增**（仍只有 T4-31 那 1 条） |

## 三、实际搬的是一整个解析簇（6 个类，1,715 行）

计划只看到 3 条边，但一次搬一个类会导致依赖链无限延伸：

| 轮次 | 搬了什么 | 结果 |
|---|---|---|
| 1 | `MediaTitleParser` / `EpisodeSeasonPolicy` / `MediaTitleLearningExample` | 编译失败：`MediaTitleParser` 的签名用 `MediaTitleRequest`/`MediaTitleResolution` |
| 2 | 追加 `MediaTitleRequest` / `MediaTitleResolution` | 编译失败：`MediaTitleResolution` 的字段用 `MediaTitleCandidate` |
| 3 | 追加 `MediaTitleCandidate` | 编译通过 |

**教训：搬类前必须先算依赖闭包，不能逐个试。** 第一次失败时我就该把
`title` 包里的 5 个文件全列的依赖关系一次查清，而不是搬一次、编译一次、再补一个。

最终搬走的是 `title` 包里 6 个类（1,715 行），`title` 包从 11 个文件降到 5 个：

```
Title 包剩下（都不是 bean 依赖的）：
  AiTitleExtractionService   -> ai, bean, utils
  MediaTitleCache            -> bean, utils
  MediaTitleLearningStore    -> utils
  MediaTitleResolver         -> bean, setting, utils
```

它们依赖 `bean`（`AiConfig`/`TmdbConfig`/`TmdbItem`）是**合理方向**——那是配置实体，
`title` 作为上层消费它们。所以 `bean→title` 消失后 `title→bean` 单独存在，环断了。

## 四、过程中三个连锁问题（都是同一类，都是我的疏漏）

### 4.1 同包裸引用：搬走后同包变跨包，需要 import

`title` 包里 6 个文件用裸名引用被搬走的类。第一轮编译报 `MediaTitleRequest`
找不到，补 import 后又冒出 `MediaTitleResolution`，再补又冒出 `MediaTitleCandidate`。
——这正是 §三 那条教训的另一面。

### 4.2 全限定名引用不会被 import 替换命中

`DanmakuApiOwnershipTest` 里写的是
`com.fongmi.android.tv.title.MediaTitleRequest`（全限定），
`import` 替换扫不到。补了一轮全限定名替换才通过。

### 4.3 测试里的字符串字面量硬编码了旧包名

`VideoDanmakuOwnershipTest` 第 619 行是一段**用作编译示例的字符串**：

```java
+ "import com.fongmi.android.tv.bean.*; import com.fongmi.android.tv.api.*; import com.fongmi.android.tv.title.*;\n"
```

它不在任何 import 语句里，所以前两轮替换都没碰它，导致 leanback 变体 17 个用例红。
改为 `utils.*` 后恢复。

**这三条合起来说明：改名/搬包的影响面是「所有出现旧 FQN 的地方」，
包括 import、全限定引用、字符串字面量、甚至是测试里的示例代码。只用 import 正则扫是不够的。**

## 五、批次 C 累计

| 批次 | 提交 | pairs |
|---|---|---:|
| C-32 | `065dcde` | 52 → 32 |
| C-26 | `19c6bf6` | 32 → 26 |
| C-25 | `28adb43` | 26 → 25 |
| C-23 | `7ef1b83` | 25 → 23 |
| C-floor | `c0257a9` | 23（下限登记） |
| C-22 | `9932b14` | 23 → 22 |
| **C-21** | 本批 | **22 → 21** |

**52 → 21（-59.6%）**。距 ≤20 差 1 对。

## 六、当前位置

分支 `master`，改动已通过双门禁与双变体构建，待提交。

## 七、下一步（恰好一个）

距 ≤20 只差 1 对。按小方向边数排序，下一个候选是 `api↔web`（3/6）。
先核实 `WebHomeExtensionRegistry` 是否真依赖 `api.config.VodConfig`（`T4-29` 判过这一条），
若确实如此则试 `bean↔following`（5/13）或 `server↔ui`（4/11）。
