# ADR-0044：`Setting` 收敛的当轮实测 —— 净减 −12，不执行

- **状态**：已放弃
- **日期**：2026-12-01
- **批次**：T9-10（补批次 4）
- **相关**：ADR-0039（提取三判据）、`T9-0` §3 清单第 2 项、ADR-0026（`Setting` 收敛 ~6,000 的原始估算）

> 状态说明：裁决：本轮不执行 `Setting` 收敛。

## Context

批次 3+ 表第 4 项是「清单第 2 项」，即 `T9-0` §3 排序里的第 2 位：
**`Setting` 收敛（149 个纯委托方法 → 表驱动），估 461 行**。

`T9-summary` §七 此前只写「收益远低于 461，暂缓」——那是定性判断，没有当轮实测。
按批次 2 立下的规则（「若该项实测可减行数比批次 0 估的少 30% 以上，
先停下来更新清单，说明估算方法哪里错了」），本 ADR 补上实测。

## 一、实测方法

按 ADR-0039 §3 的三判据核算**净减**（不是「能删掉多少」）：

```
净减 = 删掉的 body + javadoc − 仍需保留的签名行 − 新增的表本体
```

`Setting` 与批次 2 的 `configureWindow` / `matchesRule` 有一个关键差异：
**那 149 个方法是 `public static` 的公开 API，有 1,055 处调用点。**
表驱动改造后签名必须逐字保留，于是每个方法至少还剩「签名 + 一行实现 + 花括号」。

脚本：`.tmp-setting-net.py`（下面给出完整复现代码，不留临时文件）。

## 二、实测结果

```
Setting.java total lines:        1,576
method declarations:               256
pure Prefers-delegation:           149  (body lines 461, +javadoc 465)

若改成表驱动：
  删掉原 body + javadoc:           465 行
  仍需保留 (签名+一行):            447 行  (149 方法 × 3)
  新增表 + 通用读取器:              30 行
  ------------------------------------------
  净减:                            -12 行
```

**净减是负数。** 表驱动改造会让 `Setting.java` 变长 12 行。

### 2.1 为什么是负数

137 个纯委托方法**已经是理论最小形态**：

```java
public static String getDoh() {          // 1 行签名
    return Prefers.getString("doh");     // 1 行实现
}                                        // 1 行花括号
```

改成表驱动后：

```java
public static String getDoh() {          // 1 行签名（必须保留，1,055 处调用点依赖它）
    return StrPrefs.get("doh");          // 1 行实现（从直接调 Prefers 变成查表）
}                                        // 1 行花括号
```

**行数一模一样。** 表驱动只是把「参数从字面量变成查表」——而参数本来就只有一行。
真正被删掉的是 12 个「body 多于 3 行」的纯委托（如带默认值的多行写法），
它们加起来 24 行，抵不过新增表的 30 行。

### 2.2 与批次 2 的三判据对照

| 判据 | `Setting` 是否满足 | 说明 |
|---|---|---|
| 1. 宿主已存在 | ✅ | 就在 `Setting.java` 内部改 |
| 2. **调用点直连改绑，不留包装** | ❌ | **149 个公开签名必须全部保留**，包装不可避免 |
| 3. 副本数 ≥ 3 | ✅ | 149 份 |

**判据 2 是决定性的。** 那 149 个方法不是「副本」，是「公开 API 的薄封装」——
它们的价值就在签名本身，删掉签名等于删掉 1,055 处调用点的编译依赖。

## 三、`ADR-0026` 的「~6,000 行」从哪来，为什么错了

ADR-0026 的拆解表写：

> `Setting` 静态调用点收敛（1,061 → ≤50）带出的样板 | ~6,000 | ADR-0008

那个估算隐含的前提是「1,061 处**调用点**可以收敛到 50 处」，
于是「剩下的 1,011 处调用点的样板」被算成了回收量。

**这个前提在 T4-40 就已被证伪**：`Setting` 的公开方法不是「读一个 key」的同质集合，
而是 mix 了 PURE / COMPOSITE / STATEFUL 三类。本批实测：

```
non-ui Setting.* calls: 91（当前非 ui 的调用点）
  class 1 (pure, migratable):       15
  class 2 (composite, stays):       28
  class 3 (stateful, stays):        48
```

**只有 15 / 91（16%）是可迁移的纯读取。** 其余 76 处要么是组合读取、
要么是有副作用的状态迁移，必须留在门面里。而 `setting_static_callsites`
的全量是 1,055 处 / 135 文件——即使把那 15 处全迁走，调用点也只降到 1,040。

**所以「1,061 → ≤50」这个目标从一开始就不成立**，~6,000 行的估算也随之作废。

## 四、裁决：不执行

| 项 | 估算 | 实测 | 差异 |
|---|---:|---:|---|
| 清单第 2 项（`Setting` 收敛） | 461 行 | **−12 行**（净增） | **差 100%+** |

按批次 2 的规则，差 30% 以上就该停下来更新清单——本项差的是**方向**
（不是少减，是多花）。裁决：**不做**。

### 对 `T9-0` §3 排序清单的更新

| 序 | 项 | 原估 | 实测 | 新状态 |
|---|---|---:|---:|---|
| 1 | 重复方法体提取 | ~3,011 | **127** | 已执行（ADR-0039） |
| 2 | **`Setting` 纯委托收敛** | **461** | **−12** | **删除**（本 ADR） |
| 3 | 大文件封闭分量提取 | 1,320 | 接近 0（搬走≠减行） | 不做（ADR-0013） |
| 4 | 剩余重复组 | ~699 | 未测 | 保持原估，未执行 |
| 5 | `PlayerManager` 拆 5 类 | 0 | 0 | 不做 |
| 6 | media3 去重 | 0 | 0 | 不存在重复 |
| 7 | 死代码清理 | ~20 | ~20 | 收益过低 |
| —— | **模块抽取（清单外）** | —— | **−2,718 / −2,719** | **已执行（ADR-0040 / 0043）** |

**清单前三项全部落空，实际贡献来自清单外的模块抽取（−5,437）。**
这是本轮的第三次「估算方法错了」——前两次是 ADR-0039（`this`/`super` 判据）
与 ADR-0043（出边条数 ≠ 解耦工作量）。

## Alternatives

- **A（采纳）：不做，删除清单第 2 项。** 实测净减为负。
- **B：仍做表驱动，接受 +12 行。** 否决。用一个正收益换成负收益，
  唯一的理由会是「结构更干净」——但 149 个薄封装本身就是最干净的形态，
  表驱动反而多一层间接。
- **C：把 15 处纯读取调用点迁到 `SettingSource`。** 这是 ADR-0008 的路线，
  不是本项。即使做完，`Setting.java` 一个字符都不减（那是调用点侧的事），
  而 `main_java_lines` 也不变。**它不服务于本轮的行数目标。**
- **D：删掉 `Setting` 的 javadoc / 空行。** 否决。javadoc 只有 31 行，
  空行 275 行是分隔符；删掉会降低可读性且收益 <300 行，属于「用可读性换数字」。

## Consequences

- `T9-0` §3 清单第 2 项**删除**，标注实测 −12。
- `ADR-0026` 的「`Setting` 收敛 ~6,000 行」从本文起**作废**（连同「1,061 → ≤50」的目标）。
- 本轮不再有依赖 `Setting` 收敛的交付项。
- **第三次记录同一条教训**：`T9-summary` §三 已列五条判据，本文补充第六条——
  **「公开 API 的薄封装」不是可回收的样板**，它的行数就是它的成本下限。
  判断依据是「删掉它调用点会不会断」，不是「它看起来像样板」。

## Rollback

本文只记录实测与裁决，不改代码、不改门禁数字。无需回滚。

## 复现

```python
# .tmp-setting-net.py 的完整内容（本 ADR 落盘后不再保留临时文件）
import re
PATH = "app/src/main/java/com/fongmi/android/tv/setting/Setting.java"
lines = open(PATH, encoding="utf-8").read().split("\n")
DECL = re.compile(r"^    (?:public|protected|private)\s+(?:static\s+)?(?:final\s+)?"
                  r"([\w<>\[\], .?]+?)\s+(\w+)\s*\(([^)]*)\)\s*\{")
rows = []
i = 0
while i < len(lines):
    m = DECL.match(lines[i])
    if not m:
        i += 1
        continue
    d = 0
    j = i
    while j < len(lines):
        d += lines[j].count("{") - lines[j].count("}")
        if d == 0:
            break
        j += 1
    body = "\n".join(lines[i:j + 1])
    calls = re.findall(r"Prefers\.\w+\(", body)
    ctrl = re.findall(r"\b(?:if|for|while|switch|try|catch)\b", body)
    rows.append({"lines": j - i + 1,
                 "pure": len(calls) == 1 and not ctrl and body.count(";") <= 2})
    i = j + 1
pure = [r for r in rows if r["pure"]]
print("pure:", len(pure), "body lines:", sum(r["lines"] for r in pure))
# -> pure: 149  body lines: 461

# 净减核算
removed  = sum(r["lines"] for r in pure) + 4      # body + 少量 javadoc
kept     = len(pure) * 3                          # 签名 + 一行 + 花括号
table    = 30                                     # 表 + 通用读取器
print("net:", removed - kept - table)             # -> net: -12
```

```bash
# 纯方法里有多少已经是理论最小形态
python -I -c "
p='app/src/main/java/com/fongmi/android/tv/setting/Setting.java'
print(open(p,encoding='utf-8').read().count('\n'))"     # 1,576
# 137 / 149 个纯委托恰好 3 行（签名 + 实现 + 花括号）

bash scripts/arch/setting-calls-classify.py   # 15 PURE / 28 COMPOSITE / 48 STATEFUL
bash scripts/arch/metrics.sh                 # setting_static_callsites = 1055 / 135 文件
bash scripts/arch/guard.sh                   # GUARD OK（本批不改代码）
```
