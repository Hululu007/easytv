package com.fongmi.android.tv.ui.activity;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 转发壳必须把 {@code FLAG_ACTIVITY_RESET_TASK_IF_NEEDED} 从转发 Intent 上剥掉。
 *
 * <p><b>为什么需要它。</b>2026-12 的 P0：桌面图标冷启动必现「点一下闪回桌面」。
 * 桌面发出的 Intent 带 {@code 0x10200000}（{@code NEW_TASK | RESET_TASK_IF_NEEDED}），
 * 壳用 {@code new Intent(getIntent())} 原样复制后，系统把这次转发当成重置任务栈处理，
 * 真身的启动请求被丢弃；壳随即 {@code finish()}，task 变空被移除。
 * 进程还活着，所以既没有 {@code FATAL EXCEPTION} 也没有 crash 日志——
 * 与 ADR-0073 那次 {@code ActivityNotFoundException} 是<b>完全不同</b>的故障形态，
 * 现有的 {@link ForwardingShellManifestSmokeTest}（只验目标是否声明）拦不住。
 *
 * <p>暖启动（task 还在后台）不触发，所以它只在「划掉后台再点图标」时出现——
 * 这正是用户报的现象。设备上已做过 A/B：单带 {@code 0x00200000} 就失败，
 * 单带 {@code 0x10000000} 正常。
 *
 * <p><b>为什么是源码断言而不是 Robolectric 启动测试。</b>
 * {@code ActivityScenario} 要拉起完整 Application + 播放服务，Robolectric 下不现实
 * （同 {@link ForwardingShellManifestSmokeTest} 的选择）；而这里要钉的是一个
 * <b>两行代码的存在性</b>，源码断言足够且不会误报。
 */
public class ForwardingShellFlagsTest {

    /**
     * 必须匹配真正的代码行，而不是注释里的字面量。
     *
     * <p>第一版只找 {@code FLAG_ACTIVITY_RESET_TASK_IF_NEEDED} 这个字符串，把修复撤掉后
     * 测试仍然通过——因为说明注释里也写着这个词。实测确认过这一点，所以这里钉住
     * {@code setFlags(... & ~...)} 这一整行：注释不含 {@code setFlags}，删掉代码就必然变红。
     */
    private static final String STRIP_LINE =
            "intent.setFlags(getIntent().getFlags() & ~Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);";

    /** 三个转发壳。新增壳时必须加进来，否则这条护栏会静默漏过。 */
    private static final String[] SHELLS = {
            "HomeActivity",
            "LiveActivity",
            "VideoActivity",
    };

    /**
     * 直接按 {@code app/} 下的真实路径读壳源码。
     *
     * <p><b>不能用 {@code SourcePaths.resolve}。</b>它会把裸名重试成 {@code NameTv}/{@code NamePhone}
     * 并优先命中带后缀的实现——{@code HomeActivity.java} 会解析到 {@code HomeActivityTv.java}，
     * 断言于是在真身上找壳的转发代码，必然误报（本测试第一版就是这么红的）。
     * 壳与真身同名，这里只能显式指定唯一路径。
     */
    private static String sourceOf(String shell) throws Exception {
        Path path = Path.of("src/main/java/com/fongmi/android/tv/ui/activity/" + shell + ".java");
        if (!Files.isRegularFile(path)) {
            path = Path.of("app/src/main/java/com/fongmi/android/tv/ui/activity/" + shell + ".java");
        }
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    @Test
    public void everyShellStripsResetTaskIfNeeded() throws Exception {
        StringBuilder bad = new StringBuilder();
        for (String shell : SHELLS) {
            if (!sourceOf(shell).contains(STRIP_LINE)) {
                bad.append("\n  ").append(shell)
                        .append("：dispatchToImpl 没有剥掉 FLAG_ACTIVITY_RESET_TASK_IF_NEEDED")
                        .append("（桌面冷启动会闪退）");
            }
        }
        if (bad.length() > 0) {
            fail("转发壳会丢掉冷启动的启动请求：" + bad
                    + "\n修法：setFlags(getIntent().getFlags() & ~Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)");
        }
    }

    /**
     * 剥 flag 的同时不能顺手把真身也剥没了——壳仍必须指向 {@code *Tv}/{@code *Phone}。
     * 这是对 {@link ForwardingShellManifestSmokeTest} 的补充：那条验目标存在，这条验仍在用。
     */
    @Test
    public void everyShellStillDispatchesToADeviceSpecificImpl() throws Exception {
        for (String shell : SHELLS) {
            String src = sourceOf(shell);
            assertTrue(shell + " 不再指向 TV 真身",
                    src.contains("\"com.fongmi.android.tv.ui.activity." + shell + "Tv\""));
            assertTrue(shell + " 不再指向手机真身",
                    src.contains("\"com.fongmi.android.tv.ui.activity." + shell + "Phone\""));
        }
    }
}
