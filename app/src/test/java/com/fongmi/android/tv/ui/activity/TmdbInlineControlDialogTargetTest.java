package com.fongmi.android.tv.ui.activity;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * {@code TmdbDetailActivity} 的内嵌播放控制条必须把 {@code ControlDialogPhone} 作为目标。
 *
 * <p><b>为什么不能用 TV 版。</b>内嵌控制条本身只在手机形态存在：
 * {@code inflateMobileInlineControl()} 开头就有 {@code if (!Util.isMobile()) return;}，
 * 承载它的 {@code detailControlHost} 也只出现在 {@code layout/activity_tmdb_detail.xml}。
 * 更硬的一条：{@code ControlDialogPhone} 有 {@code inline(TmdbDetailActivity)} 重载，
 * {@code ControlDialogTv} <b>没有</b>——按名字选 TV 版会直接
 * {@code NoSuchMethodException}。
 *
 * <p><b>这条护栏对应的真实故障。</b>4.6-c6 把 {@code ControlDialog} 拆成
 * {@code dialog/tv|phone} 并改名后，这里的类名字符串没跟着改，
 * {@code Class.forName("...dialog.ControlDialog")} 抛 {@code ClassNotFoundException}，
 * 被 {@code catch (Throwable ignored)} 吞掉、静默回退到 {@code showInlineDisplay()}。
 * 表现是内嵌播放器的「设置」按钮打开的是<em>显示</em>设置而非播放设置，且无任何报错。
 */
public class TmdbInlineControlDialogTargetTest {

    private static String activitySource() throws Exception {
        for (String candidate : new String[]{
                "src/main/java/com/fongmi/android/tv/ui/activity/TmdbDetailActivity.java",
                "app/src/main/java/com/fongmi/android/tv/ui/activity/TmdbDetailActivity.java"}) {
            Path path = Path.of(candidate);
            if (Files.isRegularFile(path)) {
                return new String(Files.readAllBytes(path), StandardCharsets.UTF_8)
                        .replace("\r\n", "\n");
            }
        }
        throw new IllegalStateException("找不到 TmdbDetailActivity.java");
    }

    @Test
    public void inlineControlDialogTargetsThePhoneImplementation() throws Exception {
        String src = activitySource();

        if (src.contains("\"com.fongmi.android.tv.ui.dialog.ControlDialog\"")) {
            fail("TmdbDetailActivity 仍指向已不存在的 dialog.ControlDialog"
                    + "（4.6-c6 已拆成 dialog/tv|phone 并改名）——"
                    + "Class.forName 会抛 ClassNotFoundException 被 catch 吞掉，设置面板静默失效");
        }

        assertTrue("showInlineControlDialog 必须反射 phone.ControlDialogPhone",
                src.contains("\"com.fongmi.android.tv.ui.dialog.phone.ControlDialogPhone\""));
        assertTrue("内嵌弹窗靠 inline(TmdbDetailActivity) 绑定宿主，该方法只有 Phone 版有",
                src.contains("getMethod(\"inline\", TmdbDetailActivity.class)"));
    }

    /**
     * TV 实现不能有 inline 重载——否则上面那条「必须用 Phone」的理由会被推翻，
     * 说明有人给 TV 也加了内嵌入口，那时这里和实现都需要重新评估。
     */
    @Test
    public void tvControlDialogStillHasNoInlineOverload() throws Exception {
        for (String candidate : new String[]{
                "src/main/java/com/fongmi/android/tv/ui/dialog/tv/ControlDialogTv.java",
                "app/src/main/java/com/fongmi/android/tv/ui/dialog/tv/ControlDialogTv.java"}) {
            Path path = Path.of(candidate);
            if (!Files.isRegularFile(path)) continue;
            String src = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
            if (src.contains("public ControlDialogTv inline(")) {
                fail("ControlDialogTv 新增了 inline 重载：TmdbDetailActivity 的目标选择需要重新评估"
                        + "（本测试的前提是内嵌控制条仅手机形态存在）");
            }
            return;
        }
        // 文件不在也不该让测试假装通过之外的结论；这里直接失败提示路径失效。
        fail("找不到 ControlDialogTv.java，无法校验内嵌入口的唯一性");
    }
}
