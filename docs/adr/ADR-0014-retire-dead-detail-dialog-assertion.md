# ADR-0014：退役「三处 photo adapter 共享」断言（删除零引用的两个详情弹窗）

- **状态**：已定稿
- **关联**：`T4-42`、主方案 §2.9.4 分类 C

> 状态说明：原状态为「已接受（2026-11-28）」，本次统一为 `已定稿`。

## 一、背景

`TmdbDetailActivityLayoutTest` 的 `check__mobileLegacyDetailPhotoCardsOpenOnFirstTapAcrossDetailFlows`
里有一条断言：

```java
assertTrue("main photos plus movie and episode detail dialogs must share the corrected photo adapter",
        activity.contains("episodePhotoAdapter = new TmdbPhotoAdapter(this::showPhotoDialog);")
                && activity.contains("new TmdbPhotoAdapter((position, url) -> showPhotoDialog(position, url, new ArrayList<>()))")
                && activity.contains("new TmdbPhotoAdapter((position, url) -> showPhotoDialog(position, url, photos))"));
```

它守护的是「主图 + 电影详情弹窗 + 剧集详情弹窗三处共用同一个 `showPhotoDialog`」。

## 二、被守护的代码是死代码

`showMovieDialog(Episode)` 与 `showTmdbEpisodeDialog(...)` 在 `T4-42` 中被删除，依据：

```bash
grep -rn "showMovieDialog\|showTmdbEpisodeDialog" --include=*.java app/src
# 只有两处定义，零调用、零测试引用
```

`dead-symbols.py` 把它们列为 SAFE（private + 零引用）。删除后
`TmdbDetailActivity` 从 13,156 降到 12,989 行。

那两处 `new TmdbPhotoAdapter(...)` 构造点就在这两个方法体内，随方法一起消失。

## 三、分类与判定

按 §2.9.4：

| 类 | 判据 | 本例 |
|---|---|---|
| A 可迁行为 | 断言「调用了什么、什么顺序、什么结果」 | 断言的是**源码文本包含某字符串**，不是行为 |
| B 应变契约 | 断言某个不变量/结构约束 | 不是类型/接口层约束 |
| **C 无法迁移** | 断言「这段字面文本必须存在」，无行为语义 | **是** |

**判定：分类 C，退役。**

## 四、放弃了哪项保护

放弃了「电影/剧集详情弹窗与主图共用同一 photo adapter」这条文本约束。

但它守护的三个构造点已有两个不存在——**这条约束在当前代码里没有对象**。
保留它只会让后续任何涉及 `TmdbDetailActivity` 的改动继续误红。

仍然保留的保护：

- 同一个用例里的下一条断言仍要求
  `private void showPhotoDialog(int position, String url, List<String> sourcePhotos)`
  与 `Dialog dialog = new Dialog(this);` 存在；
- `TmdbPhotoAdapter` 的 holder 行为断言（首点聚焦绕过）不变；
- 剩下的那一处 `new TmdbPhotoAdapter((position, url) -> showPhotoDialog(...))` 仍在。

## 五、回滚

若要恢复，先恢复那两个方法（`git show 891c67d:app/src/main/java/.../TmdbDetailActivity.java`），
再把断言加回 `TmdbDetailActivityLayoutTest`。两者必须同批，否则断言无对象。
