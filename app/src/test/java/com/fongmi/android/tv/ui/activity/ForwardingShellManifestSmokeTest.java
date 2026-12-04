package com.fongmi.android.tv.ui.activity;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/**
 * 转发壳的启动冒烟：壳里那个 {@code setClassName(...)} 的目标必须能被系统解析。
 *
 * <p><b>为什么需要它。</b>2026-12 的 P0：{@code HomeActivity}/{@code LiveActivity}/
 * {@code VideoActivity} 三个壳用 {@code setClassName} 跳到 {@code *Tv}/{@code *Phone}
 * 真身，而六个真身<b>从未注册进任何清单</b>。当时的表现是：
 * <ul>
 *   <li>{@code :app:assembleArm64_v8aDebug} 成功；</li>
 *   <li>{@code test-gate} 6,628 个用例全绿；</li>
 *   <li>{@code guard.sh} 全指标达标；</li>
 *   <li>{@code badging-gate.sh} 也绿——因为它只断言<b>壳类</b>在场。</li>
 * </ul>
 * 装到设备上点图标才抛 {@code ActivityNotFoundException}。也就是说这件事
 * <b>没有任何本地门禁能拦住</b>，只能靠人装上试。
 *
 * <p><b>本测试做什么。</b>不去 {@code ActivityScenario.launch}（那要拉起完整的
 * Application + 播放服务，Robolectric 下不现实），而是直接问
 * {@link PackageManager}：「这个 FQN 作为 Activity 存在吗？」——
 * 这与系统在 {@code startActivity} 时做的解析是同一条路径，且能在 JVM 里跑。
 *
 * <p><b>它真的能抓到 P0 吗。</b>已实测：把 {@code HomeActivityTv} 从清单里删掉后
 * 本测试变红（见 ADR-0079 的自测记录）。{@code PackageManager.resolveActivity}
 * 读的是 Robolectric 从合并清单构建的组件表，删了就解析不到。
 */
@RunWith(RobolectricTestRunner.class)
public class ForwardingShellManifestSmokeTest {

    /** 壳在源码里写死的派发目标。改壳时必须同步改这里——但漏改会由下面的断言暴露。 */
    private static final String[][] SHELL_TARGETS = {
            // {壳名, TV 真身, 手机真身}
            {"HomeActivity", "com.fongmi.android.tv.ui.activity.HomeActivityTv",
                    "com.fongmi.android.tv.ui.activity.HomeActivityPhone"},
            {"LiveActivity", "com.fongmi.android.tv.ui.activity.LiveActivityTv",
                    "com.fongmi.android.tv.ui.activity.LiveActivityPhone"},
            {"VideoActivity", "com.fongmi.android.tv.ui.activity.VideoActivityTv",
                    "com.fongmi.android.tv.ui.activity.VideoActivityPhone"},
    };

    private static Context context() {
        return RuntimeEnvironment.getApplication();
    }

    /**
     * 逐个断言六个真身都能被 PackageManager 解析成 Activity。
     *
     * <p>{@code explicit activity class} 找不到时，系统侧就是
     * {@code ActivityNotFoundException}；这里用同一判据提前暴露。
     */
    @Test
    public void everyForwardingTargetResolvesToADeclaredActivity() {
        PackageManager pm = context().getPackageManager();
        StringBuilder missing = new StringBuilder();
        for (String[] row : SHELL_TARGETS) {
            for (int i = 1; i < row.length; i++) {
                String target = row[i];
                if (!resolvesAsActivity(pm, target)) {
                    missing.append("\n  ").append(row[0]).append(" -> ").append(target);
                }
            }
        }
        if (missing.length() > 0) {
            fail("这些转发目标在清单里不存在（装到设备上点开就会 ActivityNotFoundException）："
                    + missing
                    + "\n修法：在 app/src/main/AndroidManifest.xml 里补 <activity android:name=... />");
        }
    }

    /**
     * 壳本身也必须能被解析——它是 LAUNCHER / intent-filter 的承接者。
     * 与上一条的区别：壳缺了是「点图标没反应」，真身缺了是「点开后崩」。
     */
    @Test
    public void everyShellItselfResolvesToADeclaredActivity() {
        PackageManager pm = context().getPackageManager();
        StringBuilder missing = new StringBuilder();
        for (String[] row : SHELL_TARGETS) {
            String shell = "com.fongmi.android.tv.ui.activity." + row[0];
            if (!resolvesAsActivity(pm, shell)) missing.append("\n  ").append(shell);
        }
        if (missing.length() > 0) {
            fail("这些壳类在清单里不存在：" + missing);
        }
    }

    /**
     * 派发目标必须是 {@code exported="false"}：外部入口只该是壳。
     *
     * <p>真身一旦 exported，外部应用可以绕过壳直接拉起它，跳过壳承接的
     * intent 兼容处理。这条断言把「壳是唯一入口」钉住。
     */
    @Test
    public void forwardingTargetsAreNotExported() {
        PackageManager pm = context().getPackageManager();
        StringBuilder leaked = new StringBuilder();
        for (String[] row : SHELL_TARGETS) {
            for (int i = 1; i < row.length; i++) {
                ActivityInfo info = activityInfo(pm, row[i]);
                if (info == null) continue; // 缺声明由上面的用例负责报
                if (info.exported) leaked.append("\n  ").append(row[i]);
            }
        }
        if (leaked.length() > 0) {
            fail("这些真身不该对外暴露（external 入口只应是壳）：" + leaked);
        }
    }

    private static boolean resolvesAsActivity(PackageManager pm, String fqn) {
        Intent intent = new Intent().setClassName(context().getPackageName(), fqn);
        ResolveInfo info = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
        // resolveActivity 对未声明组件返回 null
        return info != null && info.activityInfo != null
                && fqn.equals(info.activityInfo.name);
    }

    private static ActivityInfo activityInfo(PackageManager pm, String fqn) {
        try {
            return pm.getActivityInfo(
                    new android.content.ComponentName(context().getPackageName(), fqn), 0);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }
}
