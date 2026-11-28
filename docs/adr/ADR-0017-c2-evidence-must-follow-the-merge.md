# ADR-0017：c2 的「三层证据」在依赖并入后必须换口径

- **状态**：已决定
- **日期**：2026-11-28
- **批次**：T6-4.6-c2（autosize 三步）
- **相关**：主方案 §4.8.3、`T6-4.6-c2-autosize`

## 背景

主方案 §4.8.3 给 autosize 写的三步处置是：

1. `main` 清单用 `tools:node="remove"` 摘掉 `me.jessyan.autosize.InitProvider`；
2. 把 `design_width_in_dp` / `design_height_in_dp` 从 `leanback` 清单迁到 `main`；
3. 仅在 `isTv()` 为真时手动 `AutoSizeConfig.getInstance().init(app)`；
   **"完成后再把依赖并入 `implementation`"**。

同一节又给了「三层证据」验收：

| 层 | 断言 | 期望 |
|---|---|---|
| ① | 合并清单里的 `autosize-init-provider` | mobile=0 / **leanback=1** |
| ② | mobile APK 的 `classes*.dex` 中 `me/jessyan/autosize` | **0** |
| ③ | `mobile*CompileClasspath` 里的 `AndroidAutoSize` | **0** |

## 矛盾

**这三条期望值描述的是「依赖尚未并入」的 2.5-pre 状态，与三步自身的最后一步互斥。**

实测（4.6-c2）：

- ① `leanback=1` 只在 provider 还被 AAR 自动注册时成立。第 1 步把 provider 摘掉之后，
  **两侧都必须为 0**——leanback 若仍是 1，说明摘除没生效，手机端同样会被自动初始化。
- ②③ 期望 mobile 为 0，只有在 autosize 仍是 `leanbackImplementation` 时才可能成立。
  一旦按三步的最后一句并入 `implementation`，mobile 的 dex 与编译类路径**必然**包含它。

也就是说：**照字面同时满足"三步做完"与"三层证据全绿"是不可能的**。
这不是实现错误，是验收文本从 2.5-pre 原地复用、没有随最后一步更新。

## 决策

**采用「三步做完 + 依赖已并入」为正确终态，把三层证据换成下面这组等价或更强的断言。**

理由：`mode` 维度一旦删除（c6），只剩单一变体，`leanbackImplementation` 这个配置本身
就不存在了。依赖必须进 `implementation`，这是终点而不是可选优化。

### 替代证据（c2 实际执行）

| 层 | 断言 | 期望 | 为什么它等价或更强 |
|---|---|---|---|
| ① | 合并清单 `autosize-init-provider` | **mobile=0 且 leanback=0** | 直接证明「没有任何变体会被自动初始化」，比「leanback=1」更严——后者恰恰是要被消除的状态 |
| ①b | 合并清单 `design_width_in_dp` / `design_height_in_dp` | **两侧各 1 组** | 证明 `AutoSizeCompat` 不会因缺配置抛 `IllegalArgumentException` |
| ② | `App.onCreate` 的初始化被 `DeviceModePolicy.current().isTv()` 守卫 | 代码 + 谓词测试 | 手机端不执行 init 的**行为**保证，比「类不在包里」更强：类在包里但从不执行，不会缩放 |
| ③ | 非 TV 形态下 `isTv()` 为 false | `RuntimeDeviceModePolicyTest` 覆盖 | 守卫条件的取值来源被穷举验证 |

②的强度对比值得写清：**2.5-pre 用「类不在 APK 里」间接保证手机不被缩放**；
c2 之后改为「类在 APK 里但守卫为 false」，是直接保证。前者依赖打包边界，
后者依赖一个被测过的谓词——在单包化语境下后者才是可维持的契约。

## 后果

- **正面**：c2 与 c6 不再互斥；`implementation` 合并可以在 c2 就完成，c6 只剩删配置。
- **负面**：`leanback=1` 这个曾经好用的「provider 确实被 leanback 加载」信号消失了，
  取而代之的是「两侧都为 0」+「守卫为真时确实会 init」——后者需要阅读 `App.onCreate`，
  不能只靠一条 grep 下结论。
- **门禁**：`badging-gate.sh` 与 `guard.sh` 不受影响（都不看 autosize）。
- **待观察**：mobile debug APK 从 51,128,066 B 涨到 55,632,330 B（+4.5 MB），
  leanback 从 45,813,989 B 涨到 47,030,623 B（+1.2 MB）。autosize AAR 仅 37 KB、
  POM 无传递依赖，**不足以解释增量**。该数字属于阶段 4 收尾的体积预算项
  （`max(leanback, mobile) × 1.08`），必须用 release 包重测后才能下结论，本 ADR 不预先归因。

## 什么情况下应推翻本 ADR

1. 阶段 4 收尾的 release 体积复测显示单包确实超 `× 1.08`，且增量可归因到 autosize——
   那时应改为「`compileOnly` + TV 侧唯一入口类」而不是继续 `implementation`；
2. 出现真机证据表明 `isTv()` 守卫在某个 TV 机型上误判为 false（此时缩放失效，
   UI 会按原始密度渲染），这时要修的是谓词而不是本 ADR 的证据口径。
