# ADR-0068：负面断言从源码文本改为反射查字段（`source_text_locks 265 → 264`）

- **状态**：已定稿
- **日期**：2026-12-03
- **批次**：T12 批次 11
- **前置**：ADR-0066（第五批）

## Context

ADR-0066 的第五批抽样把 176 个候选判为「靶子全是 private 实现细节」。但**扫描器本身有缺陷**：

```python
src_cases = sum(1 for m in parts[1:] if READ_RX.search(m) and JAVA_SRC_RX.search(m))
```

它按 `@Test` 切段后统计「段内含源码读取调用的用例数」，**漏掉了通过本类 `read()` helper
间接读取的用例**——`read()` 定义在别的段里，所以 `read(...)` 调用点那一行不含
`Files.readString`。

修正后（把「调用了本类的 read-helper」也算作读取）：

```
locks: total=265  with EXACTLY 1 source-reading case=30
```

不是 176，是 **30**。

## Decision

从修正后的 30 个里，找到一种**能真正等价改写**的形态：**负面断言**。

`api/TmdbSourceCredentialContractTest.credentialFieldIsAbsentFromPersistedDetailModels`：

```java
// 改前：读四份源码，断言文本里不含凭据字段名
for (String path : new String[]{
        ".../bean/Vod.java", ".../bean/Result.java",
        ".../bean/TmdbSourcePayload.java", ".../utils/VodDetailCache.java"}) {
    String source = Files.readString(Path.of(path));
    assertFalse(path, source.contains(TmdbSourceCredentialIngress.ROOT_FIELD));
}

// 改后：反射查声明字段名
@Test
public void credentialFieldIsAbsentFromPersistedDetailModels() {
    Class<?>[] models = { Vod.class, Result.class, TmdbSourcePayload.class, VodDetailCache.class };
    for (Class<?> model : models) {
        for (java.lang.reflect.Field field : model.getDeclaredFields()) {
            assertFalse(model.getName() + " must not persist the credential field",
                    field.getName().equals(TmdbSourceCredentialIngress.ROOT_FIELD));
        }
    }
}
```

### 为什么这个改写是等价甚至更强的

| | 源码文本断言 | 反射断言 |
|---|---|---|
| 检的是 | 整份文件的**文本** | **声明字段名** |
| 误命中 | 注释、无关字符串里出现该词也会红 | 不会 |
| 漏检 | 用常量间接命名的字段检不出 | 能检出（比的是字段名） |
| 语义 | 「文件里没这个字符串」 | 「模型上没有这个字段」 |

断言的本意是**「持久化模型不得把凭据落成字段」**——反射直接表达了这个意图，
源码文本只是它的一个近似代理。

## Consequences

| 指标 | 前 | 后 |
|---|---:|---:|
| `source_text_locks` | 265 | **264** |
| `source_text_lock_cases` | 1,893 | **1,890**（−3，未回升） |
| `ui_to_player_files` | 17 | 17 |
| `bidirectional_pairs` | 13 | 13 |
| `bean_history_files` | 53 | 53 |
| `setting_static_callsites` | 801 | 801 |
| `approved-drift` | 0 | **0** |

`lock_cases` 降了 3（该文件 3 个用例里 2 个本来就是纯行为断言，第 3 个改写后
整个文件不再计入）。

## 为什么只改了 1 个

修正扫描后的 30 个候选逐个核对，**只有这一个**属于「负面断言」形态。
其余 29 个的靶子：

| 形态 | 例子 | 为什么不可改 |
|---|---|---|
| private 字段集合 | `PlaybackWebhookFieldConfigTest` 的 6 个 `private static final List` | 行为化需 `private`→`public` |
| switch 分支 | `UiScaleContractTest` 的 `UI_SCALE_SMALLER -> 0.8f` | switch 表达式不可观察 |
| 私有字段赋值 | `SearchExecutorRecoveryTest` 的 `searchExecutor = Task.newSearchExecutor(...)` | 同上 |
| 实现调用链 | `ConfigDialogNamePersistenceTest` 的 `saved.urls(addresses(...))` | 实现方式，结果可相同 |
| 装配断言 | `HlsAdblockNoticeTest` 的「多个 Activity 都调 `message(...)`」 | 需 Activity 场景（Robolectric 无法 inflate） |
| Activity 分支 | `FullscreenMenuKeyTest` 的 4 个用例里 2 个 | 同上 |

另做了一次「纯负面断言」全扫（只有 `assertFalse(contains(...))`、无 `assertTrue`）：

```
locks whose ONLY assertion is assertFalse(contains(...)): 0
```

0 个。

## Rollback

`git revert` 本提交：恢复读四份源码的版本。

## 验证

```
bash gradlew :app:testArm64_v8aDebugUnitTest \
  --tests 'com.fongmi.android.tv.api.TmdbSourceCredentialContractTest'   # BUILD SUCCESSFUL
bash gradlew :app:testArm64_v8aDebugUnitTest --rerun-tasks               # 全量
bash scripts/arch/metrics.sh   # source_text_locks 265→264, lock_cases 1893→1890
bash scripts/arch/guard.sh     # GUARD OK
```
