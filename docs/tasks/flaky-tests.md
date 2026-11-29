# flaky-tests.md — 单跑与全量结果不一致的用例台账

> 规则（收尾指令 §2-1d）：**单跑通过、全量失败**的用例记在这里，**不进 `known_failures`**。
> 全量连跑 2 次仍失败的按真实失败处理，也不进这里。
>
> 判定命令（必须单跑）：
> ```bash
> bash gradlew :app:testArm64_v8aDebugUnitTest --tests '*<ClassName>'
> ```

## 当前结论：无未决 flaky 用例

批次 1d 点名的 `MpvFontConfigTest` 经单跑判定为**稳定失败**，不是 flaky，因此不登记在此
（它已在 `known_failures` 里，category=`文件系统`）。

| 用例 | 单跑结果 | 判定 | 处置 |
|---|---|---|---|
| `MpvFontConfigTest.writeIfChanged_replacesStaleConfigurationAndCleansTemporaryFile` | 连续 3 次全部失败（`IOException: Unable to commit fontconfig configuration`） | **稳定失败**，非 flaky | 保留在 `known_failures`（category `文件系统`），不登记此处 |

判定记录：

```
$ bash gradlew :app:testArm64_v8aDebugUnitTest --tests '*MpvFontConfigTest'
MpvFontConfigTest  tests=3  failures=1
  writeIfChanged_replacesStaleConfigurationAndCleansTemporaryFile
  java.io.IOException: Unable to commit fontconfig configuration
```

失败在写临时文件 + rename 的提交步骤。这是 Windows 工作区上文件系统语义差异导致的，
与并发/时序无关，因此重跑不会改变结果。

## 历史条目

### 2026-11-28 · `MultiThreadProxyRouteTest.proxyFallsBackToSingleConnectionWhenUpstreamIgnoresRange`

- **现象**：全量跑出现 `expected:<200> but was:<503>`，单跑通过。
- **判定**：代理路由测试的网络时序 flaky。
- **处置**：只记录事实，**未**加入 `known_failures`——加进去等于用登记掩盖不确定性。
- **来源**：`debt-baseline.json` 的 `tests.baseline_leanback._flaky_note`（ADR-0023 并入单变体后该字段保留）。

### 2026-11-29 · `CacheSchedulerConvergenceTest` 两条

最初怀疑是 flaky，单跑后**连续失败**，判定为稳定失败。进一步核对发现它们是
`baseline_leanback` 里登记的既有失败、只是从未并入单变体 `known_failures`
（ADR-0023 落地缺陷）。已在 `dca39dc` 并入，不登记此处。

## 如何新增一条

1. 单跑该用例，确认**通过**；
2. 全量再跑一次，确认**失败**；
3. 在本文件追加一节，写清类名、方法名、两次结果、失败消息、怀疑的时序点；
4. **不要**把它加入 `debt-baseline*.json` 的 `known_failures`。
