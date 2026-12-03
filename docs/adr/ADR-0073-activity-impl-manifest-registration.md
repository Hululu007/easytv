# ADR-0073：转发壳的真身必须注册进 manifest（P0 回归修复）

- **状态**：已定稿
- **日期**：2026-12-04
- **批次**：T12-16B §十一
- **前置**：`T12-16B-lock-verification-upgrade.md` §9.3 / §十

## Context

4.6-c6 删掉 `mode` flavor 维度时，把 TV / 触屏两套界面实现原样改名迁进 `main`
（`HomeActivityTv` / `HomeActivityPhone` 等），并让原类名（`HomeActivity` 等）
退化成**纯转发壳**：

```java
// HomeActivity.java:63（LiveActivity / VideoActivity 同形）
private void dispatchToImpl() {
    String impl = DeviceModePolicy.current().isTv() ? TV_IMPL : PHONE_IMPL;
    startActivity(new Intent(getIntent()).setClassName(this, impl));
    finish();
}
```

清单里的名字留给了壳，六个实现类从此**没有任何 `<activity>` 声明**。

## 影响：App 完全无法启动

`HomeActivity` 是 LAUNCHER 入口（`AndroidManifest.xml:359`，两个 `activity-alias`
的 `targetActivity` 都指向它）。实测：

```
E AndroidRuntime: FATAL EXCEPTION: main
E AndroidRuntime: java.lang.RuntimeException: Unable to start activity
    ComponentInfo{.../ui.activity.HomeActivity}:
    android.content.ActivityNotFoundException: Unable to find explicit activity class
    {.../ui.activity.HomeActivityTv}
E AndroidRuntime:   at ...HomeActivity.dispatchToImpl(HomeActivity.java:63)
```

**点图标即崩。** 六个真身全部缺失：

| 壳 | 真身 |
|---|---|
| `HomeActivity` | `HomeActivityTv` / `HomeActivityPhone` |
| `LiveActivity` | `LiveActivityTv` / `LiveActivityPhone` |
| `VideoActivity` | `VideoActivityTv` / `VideoActivityPhone` |

## 为什么四道门禁全部是绿的

| 门禁 | 为什么没抓到 |
|---|---|
| `badging-gate.sh` | `REQUIRED_ACTIVITIES` 只列壳类，壳在清单里就绿 |
| 编译 | `setClassName(this, "…HomeActivityTv")` 传的是**字符串**，编译器不检查 |
| 单元测试 | Robolectric 直接构造实现类，从不经过壳的 `startActivity` |
| `guard.sh` / `dup_files` | 只看源码结构指标，不看清单完整性 |

讽刺的是 `badging-gate.sh:121` 的注释恰好预言了这一幕：

> 「**全部是绿的**。装上这样的包，点播放直接 `ActivityNotFoundException`。」

那层断言是为 `35a42d9` 的 `tools:node="remove"` 事故补的，但它没覆盖实现类。

## Decision

### 1. 补 6 个 `<activity>`，`exported="false"`

外部入口只有壳。壳承接 VIEW / SEND / SEARCH 等 intent-filter，转发时把同一份
Intent 原样带过来——真身不需要也不应该对外暴露。

`configChanges` / `launchMode` / `supportsPictureInPicture` /
`windowSoftInputMode` 与各自的壳保持一致。不一致的后果不是启动失败，而是旋转、
画中画或软键盘弹出时**在真身上**走 Activity 重建路径，而壳只活一帧、早已 `finish()`。

### 2. `badging-gate.sh` 的 `REQUIRED_ACTIVITIES` 追加 6 个真身 FQN

让这个 bug 不可能再以「壳在场即通过」的形态漏过。

## Alternatives considered

| 方案 | 否决理由 |
|---|---|
| 让壳继承真身（`HomeActivity extends HomeActivityTv`） | TV/触屏两套方法共享率仅 12.4%，继承只能选一侧；且 `DeviceModePolicy` 是运行期判定的，继承在编译期就定死了 |
| 用 `activity-alias` 而非 `<activity>` | alias 需要 `targetActivity` 是已声明的组件，绕一圈回到同一个问题；且 alias 的 `exported` 语义会让真身间接对外暴露 |
| 壳改用 `Class.forName` 反射启动 | 只是把编译期错误推迟到运行期，与现在等价；且多一层反射开销与混淆风险 |
| 只在 debug 清单里补 | 问题在 release 同样存在，且 `badging-gate.sh` 断言的是正式 APK |

## Consequences

### 正向

- App 恢复可用（`HomeActivity` / `LiveActivity` 实测 `topResumedActivity` 落在真身上，无 FATAL）
- `T12-16B` 类型 A 的 instrumented 路径**真正可用**：
  `LiveSourceFallbackInstrumentedTest` 从 2/2 失败变为 **2/2 通过**
- `badging-gate.sh` 从此能挡住同类回归

### 代价

- 清单多 6 个条目（约 40 行，含注释）
- `badging-gate.sh` 的硬编码列表从 4 条涨到 10 条——**它挡得住这一次，挡不住下一次新增壳**

### 未解决

`OriginIsolationPlaybackTest` 仍 6/6 失败，但原因与 Activity 无关：它需要外部夹具
（本地编译的 `runtime/origin-fixture.jar`、真实 AVC HLS `media-fixture/preview.mp4`、
可下载的配置源）。这是端到端夹具测试，不在本 ADR 范围内。

## 建议的后续加固（未实施）

`badging-gate.sh` 的硬编码列表是**事后补丁**。真正的护栏应该是自动的：

```bash
# 扫描所有 dispatchToImpl 的字符串目标，断言每个都在 merged manifest 里
grep -rhoP '(?:TV|PHONE)_IMPL\s*=\s*"\K[^"]+' app/src/main/java/.../activity/*.java |
  while read fqn; do grep -q "$fqn" "$MERGED_MANIFEST" || fail; done
```

这样新增壳时不需要记得改门禁。本批没做，因为它是另一层工程（需要在
`badging-gate.sh` 里引入 merged manifest 路径发现逻辑），且当前硬编码列表
已经覆盖了全部现存壳。

## Rollback

单个提交可整体 revert（清单 6 个 `<activity>` + 门禁 6 行）。
revert 后 App 立刻恢复「打不开」状态——**不要在没有替代方案的情况下回滚**。

## 相关

- `docs/tasks/T12-16B-lock-verification-upgrade.md` §9.3 / §十 / §十一
- `docs/tasks/T6-4.6-c6-remaining-strongly-connected.md` §18（`35a42d9` 事故）
- `scripts/arch/badging-gate.sh:117-129`
