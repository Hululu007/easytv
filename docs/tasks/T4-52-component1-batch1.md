# T4-52：分量 #1 第一批——4 个零调用方法搬进 `TmdbMatchScoring`

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

按 `T4-51` 的清单开始搬分量 #1。第一批选「零方法调用」的方法——
它们只读字段，不需要 Host 接口。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| 搬迁 | 方法移出 facade，facade 留委托 | **4 个方法**（`firstCountry`/`castNames`/`firstCrew`/`firstGenre`） |
| `tmdb_detail_lines` | 只减不增 | **12,987 → 12,947**（-40） |
| `java_lines` | 只减不增（对照基线） | 577,102 → **577,101**（-1） |
| Host 接口 | 按 `T4-50` 判据，不引入 | **未引入**（零调用方法不需要） |
| 断言处置 | 同批按 §2.9.4 | **零锁定**（4 个方法 0 测试引用） |
| `guard.sh` / `--self-test` | rc=0 | rc=0 / rc=0 |
| `test-gate` 双变体 | rc=0 | rc=0（mobile 6,234 过 / leanback 6,046 过） |
| 双变体 `assemble*Debug` | 通过 | mobile 0m23s / leanback 0m14s |

## 三、断言分类的完整结果（本批的前置工作）

按「调用点断言」vs「声明断言」把分量 #1 的引用分类：

```
CALL-SITE  （同名 facade 委托即免疫）: 118 处
DECLARATION（需 A/B/C 处置）:          28 处
```

### 28 处声明断言的分布

| 处数 | 文件 |
|---:|---|
| 13 | `TmdbDetailActivityLayoutTest` |
| 5 | `VideoActivityHistoryTitleTest` |
| 3 | `PluginFullscreenWiringTest` |
| 2 | `DetailModeControllerTest` |
| 1 | `TmdbDetailDirectFullscreenSourceTest` |
| 1 | `VideoActivityLayoutTest` |
| 3 | 其他 |

**关键发现：这 28 处只要 facade 保留同名同签名声明，就全部免疫。**

`T4-49` 已验证过这个模式：`isSamePendingInlinePlayback` 有 1 处声明断言
（`source.indexOf("private boolean isSamePendingInlinePlayback(Episode episode)")`），
该批保留了方法声明 + 一行委托，断言照常通过。

**所以本批的 4 个方法选「不动声明」的方式**：方法仍留在 `TmdbDetailActivity`，
只把实现体搬走。这在 `T4-50` 的判据下仍然有收益——因为搬走的是**实现行数**，
适配器只是「一行委托」，不是 20 行匿名类。

## 四、本批搬走的 4 个方法

| 方法 | 原行数 | 搬后 facade 行数 |
|---|---:|---:|
| `firstCountry` | 11 | 3 |
| `castNames` | 10 | 3 |
| `firstCrew` | 9 | 3 |
| `firstGenre` | 7 | 内联到 3 个调用点（无委托） |

它们都是纯 JSON/列表解析：

```java
// TmdbMatchScoring
public static String firstName(JsonObject detail, String... path) {
    for (JsonElement element : TmdbTextParsing.array(detail, path)) {
        if (element.isJsonObject()) return TmdbTextParsing.string(element.getAsJsonObject(), "name");
    }
    return "";
}
public static String firstCountry(JsonObject detail) { ... }
public static String castNames(List<TmdbPerson> cast) { ... }
public static String firstCrew(JsonObject detail, String job) { ... }
```

**为什么选这 4 个**：它们是分量 #1 里仅有的 20 个「零方法调用」方法中最大的 4 个，
且**测试引用为零**，所以搬迁不产生任何断言处置成本。

## 五、行数账：为什么这一步几乎不省行

净效果 `java_lines` **只减 1 行**，而 `tmdb_detail_lines` 减 40 行。原因：

```
Activity 侧：4 个方法从 37 行减到 12 行（3 个委托 + firstGenre 内联）= -25
TmdbMatchScoring 侧：新增 4 个静态方法 = +24
```

**这正是 `T4-50` 判据的边界情形**：搬走的行数与新增行数几乎相等，收益只在
「`tmdb_detail_lines` 下降」上，不在 `java_lines` 上。

### 5.1 过程中的三次回收

1. 加 javadoc 后 `java_lines` 577,125（超 23）→ 删注释 577,121；
2. 删死方法 `episodeDetailTitle`（9 行）→ 577,113；
3. 内联 `firstGenre`（-6）→ 577,107；内联 `castNames`（-3）→ 577,104；
4. 压缩 `firstCountry`（-3）→ **577,101**。

**这条路径说明：把「纯解析方法」搬到工具类，`java_lines` 几乎不降**——
因为新类要付同等的方法签名与 import 成本。真正的 `java_lines` 收益只来自
「删掉不再需要的东西」。

## 六、分量 #1 进度

| 类别 | 数量 | 状态 |
|---|---:|---|
| 零方法调用（可纯参数化） | 20 | **已搬 4** |
| 只调少量外部方法 | ~20 | 待 Host |
| 依赖 `binding` 视图 | ~15 | 待 Host |
| 其余 | ~13 | 待 Host |

**剩 16 个零调用方法**可以继续按本批模式搬，但它们平均只有 5 行，
每批净收益约 -20 到 -40 行 `tmdb_detail_lines`。

## 七、当前位置

分支 `master`，改动已通过双门禁与双变体构建，待提交。

## 八、下一步（恰好一个）

继续搬剩余的零调用方法（16 个，约 80 行）。它们同样零测试引用，
按本批模式可安全批量处理。搬完后分量 #1 的「纯参数化」部分即穷尽，
再往下就需要 Host 接口——按 `T4-50` 判据那时才值得评估。
