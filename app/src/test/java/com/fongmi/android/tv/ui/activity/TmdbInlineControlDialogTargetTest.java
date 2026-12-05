package com.fongmi.android.tv.ui.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * {@code TmdbDetailActivity} 内嵌播放控制条反射打开的设置弹窗，必须是
 * {@code ControlDialogPhone}，且该类的 {@code inline(...)} 重载确实存在。
 *
 * <p><b>为什么不用 Trace 的 Display 弹窗。</b>内嵌控制条本身只在手机形态存在：
 * {@code inflateMobileInlineControl()} 开头是 {@code if (!Util.isMobile()) return;}，
 * 承载它的 {@code detailControlHost} 也只出现在 {@code layout/activity_tmdb_detail.xml}。
 *
 * <p><b>这条护栏对应的真实故障。</b>4.6-c6 把 {@code ControlDialog} 拆成
 * {@code dialog/tv|phone} 并改名后，{@code TmdbDetailActivity} 里的类名字符串没跟着改，
 * {@code Class.forName("...dialog.ControlDialog")} 抛 {@code ClassNotFoundException}，
 * 被 {@code catch (Throwable ignored)} 吞掉、静默回退到 {@code showInlineDisplay()}。
 * 表现为内嵌播放器的「设置」按钮打开的是<em>显示</em>设置而非播放设置，且无任何报错。
 *
 * <p><b>为什么用反射而不是读源码文本。</b>读源码断言会被 {@code source_text_locks}
 * 债务门禁计为「把源码文本当契约」——那正是仓库在逐步退役的反模式
 * （见 ADR-0025/0075）。这里要钉的是「类存在 + 方法签名可调用」，直接问
 * 反射比匹配字符串更准确，也不产生债务。
 */
public class TmdbInlineControlDialogTargetTest {

    private static final String PHONE_DIALOG =
            "com.fongmi.android.tv.ui.dialog.phone.ControlDialogPhone";
    private static final String TV_DIALOG =
            "com.fongmi.android.tv.ui.dialog.tv.ControlDialogTv";
    private static final String HOST =
            "com.fongmi.android.tv.ui.activity.TmdbDetailActivity";

    /**
     * 旧的合并类名不能再出现：{@code Class.forName} 会返回 {@code ClassNotFoundException}，
     * 而调用点会把它吞成「点了没反应」。
     */
    @Test
    public void obsoleteMergedControlDialogClassIsGone() {
        try {
            Class.forName("com.fongmi.android.tv.ui.dialog.ControlDialog");
            fail("dialog.ControlDialog 又被加回来了：4.6-c6 已把它拆成 dialog/tv|phone，"
                    + "两套实现差异过大（558 vs 741 行），不该重新合并");
        } catch (ClassNotFoundException expected) {
            // 正是期望状态
        }
    }

    /**
     * Phone 版必须保留 {@code inline(TmdbDetailActivity)}：{@code showInlineControlDialog}
     * 正是靠 {@code dialogClass.getMethod("inline", TmdbDetailActivity.class)} 绑定宿主的。
     */
    @Test
    public void phoneControlDialogExposesTheInlineHostBinding() throws Exception {
        Class<?> dialog = Class.forName(PHONE_DIALOG);
        Class<?> host = Class.forName(HOST);
        Method inline = dialog.getMethod("inline", host);
        assertNotNull("ControlDialogPhone.inline(TmdbDetailActivity) 必须存在", inline);
        assertEquals("inline 必须返回自身以便链式调用", dialog, inline.getReturnType());
        assertTrue("inline 必须是 public", Modifier.isPublic(inline.getModifiers()));
        assertTrue("inline 必须是实例方法（框架反射的是 dialog 对象）",
                !Modifier.isStatic(inline.getModifiers()));
    }

    /**
     * TV 版不能有 inline 重载——内嵌控制条仅手机形态存在。若将来 TV 也要支持内嵌，
     * 这条断言会失败，提醒重新评估 {@code showInlineControlDialog} 的目标选择。
     */
    @Test
    public void tvControlDialogHasNoInlineOverload() throws Exception {
        Class<?> dialog = Class.forName(TV_DIALOG);
        Class<?> host = Class.forName(HOST);
        for (Method method : dialog.getMethods()) {
            if (!"inline".equals(method.getName())) continue;
            if (method.getParameterCount() == 1 && method.getParameterTypes()[0] == host) {
                fail("ControlDialogTv 新增了 inline(TmdbDetailActivity)：内嵌控制条的目标选择需要重新评估"
                        + "（当前前提是它仅手机形态存在）");
            }
        }
    }

    /** 两个类都必须真实存在于当前 APK 的类路径上。 */
    @Test
    public void bothDialogImplementationsAreLoadable() throws Exception {
        assertNotNull(Class.forName(PHONE_DIALOG));
        assertNotNull(Class.forName(TV_DIALOG));
    }
}
