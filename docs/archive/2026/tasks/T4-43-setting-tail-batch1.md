# T4-43：批次 2.1 长尾第一组（513 → 494）+ 一次假回归的排查

> 恢复锚点。目标 / 验收 / 当前位置 / 下一步恰好一个。

## 一、目标

`T4-42` 后第 1 类可迁调用剩 41 处，分散在 24 个成员。本批做其中 13 个成员（29 处）。

## 二、验收

| 项 | 门槛 | 本批结果 |
|---|---|---|
| `offenders.setting_static_callsites` | 逐批下降 | **513 → 494**（-19） |
| `offenders.setting_static_files` | 逐批下降 | **94 → 88**（-6） |
| `totals.java_lines` | 只减不增（对照基线） | 基线 577,102 → **576,978**（-124） |
| 分类器 K1 | 下降 | **41 → 22**；K2 28 不变、K3 48 不变 |
| `deps.bidirectional_pairs` | ≤20 | **20**（保持） |
| `app_get_files` / `approved-drift` | 0 / 0 条 | **0 / 0**（保持） |
| `guard.sh` / `--self-test` | rc=0 | rc=0 / rc=0 |
| `test-gate` 双变体 | rc=0 | rc=0（mobile 6,229 过 / leanback 6,041 过） |
| 双变体 `assemble*Debug` | 通过 | mobile 2m39s / leanback 1m5s |

## 三、本批迁移的 13 个成员 / 11 个新键

| 成员 | 键 | 默认 |
|---|---|---|
| `isDriveCheck` | `DRIVE_CHECK` | `true` |
| `isShellProxy` | `SHELL_PROXY` | `false` |
| `isSiteHealthSort` | `SITE_HEALTH_SORT` | `true` |
| `isWebHomeExtension` | `WEB_HOME_EXTENSION` | `true` |
| `isAdblock` | `ADBLOCK_ENABLED` | `true` |
| `isAiTitleExtraction` | `AI_TITLE_EXTRACTION` | `false` |
| `getDoh` | `DOH` | `""` |
| `getUpdate` | `UPDATE` | `true` |
| `getUpdateOciMirrorUrl` | `UPDATE_OCI_MIRROR_URL` | `""` |
| `putUpdate` / `putWall` / `putWallType` | `UPDATE` / `WALL` / `WALL_TYPE` | — |

9 个文件被改写：`Startup`、`Updater`、`WallConfig`、`DriveCheck`、`M3u8`、`Manage`、
`MediaTitleResolver`、`HomeWebBridge`、`WebHomeExtensionRegistry`。

`SettingKeys.ADBLOCK` 已存在但默认值是 `true` 且被 `player` 用；本批把
`isAdblock` 的键命名为 `ADBLOCK_ENABLED` 以避免与既有常量混淆——**两者字符串相同
（`"adblock"`），只是常量名不同**，这不违反「键名一字不改」。

## 四、一次假回归：leanback 测试数从 6,064 掉到 4,787

过程值得记录，因为它差点让我误判成真回归。

### 4.1 现象

跑 `test-gate.sh --variant leanback`：

```
[leanback] tests=4787 failed=20 errors=0 skipped=4 passed=4763 classes=690
TEST GATE FAILED:
  leanback: passed 4763 < floor 5675
```

**690 个类 vs 正常 884 个**，4,787 用例 vs 正常 6,064。

### 4.2 排查

1. 查 XML 失败分布：只有 20 个失败（都是已知的），没有爆炸性的新失败；
2. 查 `testLeanback` 目录：49 个类 + `test` 共享的 835 个类 = 884，**一个都不缺**；
3. 强制 `--rerun-tasks` 重跑：仍是 4,803。

### 4.3 验证是不是我的改动

```bash
git stash -q
bash gradlew :app:testLeanbackArm64_v8aDebugUnitTest --rerun-tasks
ls app/build/test-results/.../TEST-*.xml | wc -l   # → 884
git stash pop -q
```

基线是 884。**看起来是我的改动造成的。**

### 4.4 实际原因：`git stash pop` 恢复后重跑就好了

`git stash pop` 之后重新跑一次 `--rerun-tasks`：

```
classes=884  tests=6064  failed=20  skipped=3  passed=6041
```

**完全正常。** 线性复现之后的结果才是真的；之前那两次 690/4,803 是
**`git stash` 那次运行的残留结果**——`test-gate.sh` 的时间戳检查只比较
「源码 mtime > 结果 mtime」，而 stash/pop 会重置源码 mtime，让旧结果看起来仍然新鲜。

### 4.5 教训

- **`test-gate.sh` 的「结果是否新鲜」判据在 `git stash`/`git checkout` 之后不可靠。**
  源码 mtime 会被重写，旧结果可能通过检查。
- 判断「是不是我的改动」时，**先做一次完整的 `--rerun-tasks` 再下结论**，
  不要用可能过期的结果做 A/B 对比。
- 690 与 884 的差异看起来像「194 个类没跑」，实际是「上一次运行只写了一部分 XML」——
  Gradle 在任务失败时可能留下部分结果，而 `test-gate.sh` 会照单全收。

## 五、一处随批更新的源码文本断言

`WallRestorePreferenceTest` 断言 `WallConfig` 里含 `Setting.putWall(0);`。
本批把两次写入改为 `SettingSource.current().put(SettingKeys.WALL, 0);`，断言同步换形态，
**判据不变**（恢复备份时必须把已选壁纸重置为内置第 0 张）。

## 六、当前位置

分支 `master`，改动已通过双门禁与双变体构建，待提交。

## 七、剩余工作

**第 1 类还剩 22 处 / 11 个成员**：

```
getShellProxyUrl 5（ProxySetting 同包，不计）  isShellProxy 3（已迁，剩 setting 内）
isSiteHealthSort 3（已迁）…
实际剩：getAudioConfig 1, getShortDramaConfig 1, getShellProxyHosts 1,
        putRealtimeSubtitleModel 1, isSubtitleAutoMatchEnabled 1,
        getSubtitlePreferredLanguage 1, getThemeColor 1,
        isWebHomeThemeEnabled 1, getWebHomeThemeTrustedUrl 1,
        以及 ProxySetting 同包的 7 处（不计入）
```

预计 1 批可做完。

## 八、下一步（恰好一个）

再跑一次分类器拿准确清单，把剩余 22 处里非 `setting` 同包的做完，2.1 的第 1 类即清零。
