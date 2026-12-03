# ADR-0075：`source_text_locks` 口径修正 —— `src/main` 不等于 Java 源码

- **状态**：已定稿
- **日期**：2026-12-04
- **批次**：T12-16B 类型 A 伴随修正
- **前置**：ADR-0038（口径来源）、ADR-0072（`bean_history` 的同类修正）、ADR-0074

## Context

ADR-0074 把两个源码锁类迁到 `androidTest` 后，`source_text_locks` 到 260。
按 T12 目标还差 10，于是继续找候选——结果发现**有 17 个类被误计**。

## 缺陷

`SOURCE_TEXT_JAVA_SRC_RX` 的第三个分支：

```python
r"|src[/\\]+main\b"      # "src/main/java/..."
```

注释写的是「`src/main/java/...`」，但正则**只匹配到 `src/main`**，不检查后面跟的是
`java/` 还是 `res/`、`assets/`。于是任何读 `src/main/res/layout/x.xml`、
`src/main/assets/...`、乃至 `serverless/.../src/main.rs` 的测试都被判成「在读 Java 源码」。

实测 17 个类全部命中：

| 类 | 实际读的东西 | res 引用 | main/java |
|---|---|---:|---:|
| `ThemeContractTest` | `res/values/colors.xml`、`themes.xml` | 6 | 0 |
| `TvFixedLightSurfaceContrastTest` | `res/values/` 下 36 处主题属性 | 36 | 0 |
| `TvFixedDarkSurfaceContrastTest` | 同上，14 处 | 14 | 0 |
| `ThemeBaseWiringTest` | `res/values/` 32 处 | 32 | 0 |
| `LeanbackForegroundContrastTest` | `res/values/` 18 处 | 18 | 0 |
| `ThemeBinderItemOverlayTest` | `res/` 2 处 | 2 | 0 |
| `UiTokenGatePortabilityContractTest` | `res/` + `.sh`/`.py` 脚本 | 7 | 0 |
| `HomeMenuDialogContrastTest` | `res/` 10 处 | 10 | 0 |
| `TvSearchSurfaceContractTest` | `res/` 8 处 | 8 | 0 |
| `TvTabFocusRingPaletteContractTest` | `res/` 4 处 | 4 | 0 |
| `TvCardBadgeContrastTest` | `res/` 4 处 | 4 | 0 |
| `MobileFollowingCardSemanticContractTest` | `res/` 3 处 | 3 | 0 |
| `DialogInputCornerContractTest` | `res/` 1 处 | 1 | 0 |
| `FollowingAlistImportTest` | `serverless/.../src/main.rs`、`src/relay.js` | 0 | 0 |
| `ExamplePluginManifestTest` | `src/main/assets/` 下的插件 manifest | 0 | 0 |
| `WebThemeManifestTest` | `src/main/assets/webhome/theme.json` | 0 | 0 |
| `LiveListScrimContractTest` | `src/main/res/drawable/shape_live_list.xml` | 1 | 0 |

**没有一个是 Java 源码。** 语义上「把源码文本当契约」对它们不成立。

## Decision

收紧正则，要求路径里真的出现 `main/java`：

```python
SOURCE_TEXT_JAVA_SRC_RX = re.compile(
    r"\.java\""                                  # ".../Foo.java"
    r"|\"src\"\s*,\s*\"main\"\s*,\s*\"java\""    # Path.of("src","main","java",...)
    r"|src[/\\]+main[/\\]+java\b"                # "src/main/java/..."
    r"|java[/\\]{1,2}[A-Za-z0-9_]+[/\\]"         # 拼接式 java 路径片段
    r"|\"com\"\s*,\s*\"fongmi\""                 # Path.of("com", "fongmi", ...)
    r"|MainJavaPath|readMainJava|readJava\(|readSourceFile\("
    r"|SourcePaths\.|sourcePath\("               # 读源码的两个 helper
)
```

`Path.of("src","main",...)` 那条也同步要求第三段是 `"java"`——否则
`Path.of("src","main","res","values")` 仍会误计。

## 验证明细

修正后 17 个类全部退出：

```
dropped by caliber fix: 17
  ... res=36 main/java=0 .java="0   TvFixedLightSurfaceContrastTest
  ... res=0  main/java=0 .java="0   FollowingAlistImportTest     (读 Rust/JS)
  ... res=0  main/java=0 .java="0   ExamplePluginManifestTest    (读 assets)
  ... res=0  main/java=0 .java="0   WebThemeManifestTest         (读 assets JSON)
  其余 13 个 res>0 且 main/java=0
classes needing manual review: 0
```

`classes needing manual review: 0` 是关键——**逐个核实后没有一个是真读 Java 的**。

## Consequences

| 指标 | 修正前 | 修正后 | 其中 |
|---|---:|---:|---|
| `source_text_locks` | 262 | **245** | −2 真迁移（ADR-0074）+ −15 口径误计 |
| `source_text_lock_cases` | 1888 | **1791** | |
| `source_text_lock_lines` | 54543 | **50245** | |

**必须区分：245 里只有 2 个来自真实迁移，15 个来自口径修正。**
`source_text_locks 262 → 250` 这个目标因此**形式上达成**（245 ≤ 250），但
真实迁移只完成 2 个。这个区别已写进 ADR-0074 和本文件，不能混为一谈。

### 正向

- 指标从此反映真实语义：它现在数的是「读 `.java` 源码文本的测试类」，
  而不是「读任何 `src/main` 下文件的测试类」。
- 主题/对比度/布局这类**资源契约**测试不再污染源码锁统计——它们本来就
  该按资源算，不该被当成「锁源码」。

### 代价

- 245 这个数字比 262 低 17，其中 15 个不是本轮的工程成果。
  任何引用这个数字的汇报都必须同时说明构成。
- `ThemeContractTest` 等 15 个类仍在读 `res/` XML 文本，那本身也是一种
  脆弱的断言形态（改 XML 缩进就可能假红）。它们现在不计入 `source_text_locks`，
  但**不代表问题消失了**——只是换了口径之外。

## Alternatives considered

| 方案 | 否决理由 |
|---|---|
| 保持 `src/main\b`，接受 17 个误计 | 指标失真，后续任何「已经降到 X」的结论都不可信 |
| 反过来要求「文件里必须有 `.java` 字面量」 | 会漏掉 `Path.of("com","fongmi",...)` 与 helper 调用这类合法的源码读取 |
| 逐个改这 17 个测试让它们不再读 `src/main` | 它们读 `res/` 是**正确的**（资源契约），改掉反而丢保护 |

## Rollback

改回 `r"|src[/\\]+main\b"` 并把基线 `source_text_locks_max` 恢复到 262 即可。
两个 ADR-0074 的类需另行 revert。

## 相关

- `scripts/arch/_archlib.py:64-78`
- `docs/adr/ADR-0074-source-lock-instrumented-migration.md`
- `docs/adr/ADR-0072-bean-history-caliber-codonly.md`（同一类修正的先例）
- `docs/adr/ADR-0038`（口径来源）
