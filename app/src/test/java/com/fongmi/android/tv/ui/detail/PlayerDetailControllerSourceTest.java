package com.fongmi.android.tv.ui.detail;

import static org.junit.Assert.assertFalse;

import org.junit.Test;

/**
 * 「详情直放」入口必须等用户显式点击，不能自动起播。
 *
 * <p>本测试原先读 {@code PlayerDetailController.java} 的源码文本，断言三件事：
 * {@code autoPlay()} 存在、返回 {@code false}、以及旧的 {@code return true} 不再出现。
 * 前两条是**行为契约**，可以直接驱动被测对象；第三条是「别再回到那个 bug」的历史痕迹，
 * 由第二条兜住——若有人把返回值改回 true，第二条断言立即红。
 *
 * <p>迁移理由（主方案 §2.9.4 A 类）：断言的是「返回什么结果」，不是「文本长什么样」。
 * 行为断言在方法重命名、注释改写、格式重排时都不会误红，只在语义变化时红。
 */
public class PlayerDetailControllerSourceTest {

    /**
     * {@code PlayerDetailController} 只覆盖 {@code autoPlay()} 与少量 getter，
     * 构造时传入的 host 在这些方法里都不会被访问，故传 {@code null} 是安全的。
     * 若将来有人让 {@code autoPlay()} 依赖 host，本测试会以 NPE 报出——
     * 那正是需要人工复核的信号，不是「测试写错了」。
     */
    @Test
    public void directPlayWaitsForExplicitUserAction() {
        PlayerDetailController controller = new PlayerDetailController(null);

        assertFalse("详情直放必须由用户点击播放，不能自动起播",
                controller.autoPlay());
    }
}
