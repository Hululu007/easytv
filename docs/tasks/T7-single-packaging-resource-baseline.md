# 单包化可行性标定：flavor 资源与 `main` 的逐字节重复

> 目的：为 §4.8 单包化（把 flavor 专属的生产代码与资源并入 `main`）提供一个**可量化的第一步**。
> 这是 4.5 测试源集合并、4.6 删 flavor 维度、`VideoActivity` 合并、T5-B 的共同前置。

## 一、测量方法

对 `app/src/{leanback,mobile}/res` 下每个文件，检查 `app/src/main/res` 里是否存在
**同相对路径 + 同文件名**的副本，并做字节级比较（`open(...,'rb').read()` 相等）。

## 二、结果

| flavour | 与 main 同名 | **逐字节相同** | 内容不同 |
|---|---:|---:|---:|
| leanback | 15 | **2** | 13 |
| mobile | 44 | **15** | 29 |
| **合计** | 59 | **17** | 42 |

逐字节相同的 17 个（可直接删 flavor 副本）：

```
leanback: drawable/ic_widget_play.xml
          drawable-nodpi/startup_logo.png          (815 KB)

mobile:   color/selector_video_item.xml
          color/selector_video_text.xml
          drawable/ic_action_rename.xml
          drawable/ic_control_back.xml
          drawable/ic_control_keep_off.xml
          drawable/ic_control_keep_on.xml
          drawable/ic_control_rotate.xml
          drawable/ic_control_setting.xml
          ...（共 15 个）
```

## 三、对单包化的含义

### 1. "重复率"远低于 Java 文件的直觉

59 个同名资源里只有 17 个（29%）逐字节相同。**42 个内容不同**——它们不是冗余，
是两套设计（图标、颜色、布局变体）。单包化的实际工作不是"删重复"，而是
**为这 42 个差异决定表达方式**：`DeviceModePolicy` 取值、drawable 变体、
还是接受一份合并后的资源。

这解释了为什么 §4.8 是大工程：**它不是在收敛重复，是在把一个维度（flavor）
替换成另一个维度（运行期策略）**。

### 2. 一个被我自己的口径漏掉的验证

初次筛选时我漏了 `main/res` 自己的 `drawable-nodpi`，得出"`startup_logo` 被 main 引用
但只在 leanback 存在"的错误结论。核实后：`main/res/drawable-nodpi/startup_logo.png`
与 `leanback/res/drawable-nodpi/startup_logo.png` **逐字节相同**（各 815,371 字节）。

两个 APK 里都能 `aapt list | grep startup_logo` 到一个条目，佐证了这点。
**记录这个错误**：测量脚本必须遍历 flavor 与 main 的**所有**资源子目录，
否则会把"main 自己有"误判成"flavor 提供"。

### 3. 可立即执行的部分只有 17 个

这 17 个是零风险的（删除后 `main` 版本仍提供同一资源，字节完全一致）。
其余 42 个需要逐个判定，正与 §4.5 对 Java 文件的处理方式一致。

## 四、为什么不直接开始搬 42 个

`AndroidManifest` 的 `resources` 合并规则是**按资源名 + 配置限定符**的，
删除一个 flavor 副本等价于让该 flavor 回落到 `main` 的版本。
对 17 个字节相同的文件，这个回落是无感的；对 42 个内容不同的文件，回落就是**视觉回归**，
而现有测试体系里没有任何一条能检测 drawable 的像素差异。

所以 42 个必须逐个读 diff 并判定，不能批量。

## 五、下一步的可执行清单

1. **删除 17 个逐字节重复**（本批可做，零风险，与 1.2/4.4 同一处置模式）；
2. 对 42 个内容不同的，按类别分档：
   - 图标/颜色：多为设计差异 → 需要 `DeviceModePolicy` 或接受统一；
   - 布局：已在 4.4 处理 85 组同名，此处是剩余的 main 交集；
3. 每档单独一个批次，每批跑 `badging-gate.sh` + 三条门禁 + 双变体构建。

## 六、结论

**单包化是可测量的，但体量比方案暗示的更大**：真正的难点是 42 个内容不同的资源
加上此前已量化的 129 个 leanback layout / 116 个 mobile layout / 两侧 Java 源集。

按批次推进可行，前提是每批只处理一类、且用「删副本 → 双变体构建 → badging 断言」
作为最小验证。这也是本文作为"可行性标定"的产出：**它可以做，但要 10+ 批，不是 1 批。**
