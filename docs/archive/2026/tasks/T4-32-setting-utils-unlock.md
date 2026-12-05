# T4-32：解除 setting↔utils 死锁（23 → 22）

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

`T4-29` 登记 `setting↔utils` 卡在死锁：注入会让 `Setting.java` 涨到 1691（ceiling 1671），
而正确修法（把 9 个 login-state 访问器拆到新类）需要新建文件，但 `java_files` 已顶死在 2701。

`T4-30` 删了两个死类腾出名额，`T4-31` 又用掉 1 个。本批用剩余名额解除这个死锁。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| `deps.bidirectional_pairs` | ≤20；本批须下降 | **23 → 22** |
| `setting ↔ utils` | 断开 | **已断**（`utils→setting` 归零） |
| `Setting.java` | ≤1671（ceiling） | 1658 → **1647** |
| `LoginStateSync.java` | ≤1572（ceiling） | 1558 → **1559** |
| `totals.java_files` | ≤2701 | 2700（未新增文件） |
| `totals.java_lines` | 只减不增（对照基线） | 基线 577,102 → **577,012**（-90） |
| `guard.sh` / `--self-test` | rc=0 | rc=0 / rc=0（6/6 捕获） |
| `test-gate` 双变体 | rc=0 | rc=0（mobile 6,229 过 / leanback 6,040 过，各 21 已知） |
| 双变体 `assemble*Debug` | 通过 | mobile 1m14s / leanback 0m24s |

## 三、实际断法比原计划省得多

原计划是「把 9 个 login-state 访问器拆到独立类」。实测发现根本不用新建类：

**这 8 个访问器全是 `Prefers` 的一行直通**：

```java
public static String getLoginStateSnapshot() { return Prefers.getString("login_state_snapshot"); }
public static void putLoginStateSnapshot(String s) { Prefers.put("login_state_snapshot", s); }
```

而 `Prefers`（`com.github.catvod.utils`）**本来就被 utils 里 3 个文件直接用**
（`AppCache` / `CrashRestartMode` / `PreviousProcessExitLogger`）。

所以 `LoginStateSync` 直接读 `Prefers` 即可，`Setting` 里那 8 个访问器变成零调用方，
直接删除——**不新建文件，不动 `java_files`，`Setting` 反而减 32 行**。

`getSyncPaths` 没删：它还有 7 个外部调用方（`bean.SyncOptions`、`server.process.Manage`、
`ui.dialog.OneKeySyncDialog`/`SyncPathDialog`）。`LoginStateSync` 里那一处改为内联
`Prefers.getString("sync_paths", "TV\nTVBox\nTVData")`。

### 剩下三条：同批注入

| 文件 | 反转方式 |
|---|---|
| `GithubProxy` | `sourcesIn` / `modeIn` / `enabledIn` 三个 `Supplier` 字段，`Setting` 静态块注册 |
| `PermissionUtil` | `fileManagerIn` / `fileAccessIn` 两个 `BooleanSupplier` |
| `CrashLogSession` | `kernelNameIn` 一个 `Supplier<String>` |

`Setting` 侧共 7 行注册 + 1 个 `playerKernelName()` 辅助方法。

**行数账**：`Setting` 删 32 行、加 21 行 = 净 -11 → 1647（ceiling 1671，余量 24）。

## 四、过程中踩的两个坑

### 4.1 `\n` 在字符串替换里被解释成真换行

把 `Setting.getSyncPaths()` 替换成
`Prefers.getString("sync_paths", "TV\nTVBox\nTVData")` 时，`\n` 在 Python 三层嵌套
（heredoc → Python 字符串 → Java 字面量）里被展开了两次，写出一个跨三行的非法 Java 字符串。

修法：用 `chr(92)+'n'` 构造转义，不写字面反斜杠。**这条要记住：涉及 Java 字符串字面量
的批量替换，转义必须程序化构造，不能手写。**

### 4.2 多删了 import 但文件还用 `App` 的其他成员

（上批 `T4-31` 的教训，本批复现一次）`TVBus` 里删 `import App` 后，
`App.post(...)` 编译失败。**删 import 前必须 grep 该类的全部成员使用，不是只有被替换的那一个。**

## 五、批次 C 累计

| 批次 | 提交 | pairs |
|---|---|---:|
| C-32 | `065dcde` | 52 → 32 |
| C-26 | `19c6bf6` | 32 → 26 |
| C-25 | `28adb43` | 26 → 25 |
| C-23 | `7ef1b83` | 25 → 23 |
| C-floor | `c0257a9` | 23（登记下限） |
| **C-22** | 本批 | **23 → 22** |

**52 → 22（-57.7%）**。距 ≤20 差 2 对。

## 六、当前位置

分支 `master`，改动已通过双门禁与双变体构建，待提交。

## 七、下一步（恰好一个）

剩余 22 对里，`player↔server`（4/4）已实测两条路都失败（包行数 ceiling / 造新环），
`bean↔event` 是 EventBus 结构性双向。下一个候选按小方向边数排序是
`api↔web`（3/6）与 `bean↔title`（3/5）——先核实 `bean↔title` 的三条边是否也是
「工具类放错包」，那是本轮验证过的最高效断法。
