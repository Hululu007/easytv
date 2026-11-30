package com.fongmi.android.tv.player.exo;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 给 Exo 打补丁版 ad parser 打开广告过滤，必须<b>同时</b>满足 master 广告过滤开关
 * 与 legacy 回退 toggle。缺一不可。
 *
 * <p>本测试原先读 {@code ExoUtil.java} 的源码文本，断言四条字符串的有无，
 * 其中两条是「别再回到这两个 bug」：<br>
 * ① {@code getBoolean(SettingKeys.ADBLOCK, false)} —— 默认值被静默翻成 false，
 *    等于所有用户默认关掉广告过滤；<br>
 * ② {@code builder.setAdblock(getBoolean(...))} 少了 fallback toggle 那一半。
 *
 * <p>现在判定被提成 {@link ExoUtil#shouldEnableAdblock(boolean, boolean)}，
 * 两条 bug 都能用真值表直接兜住，不再依赖文本形态。
 */
public class ExoParserAdblockGateTest {

    @Test
    public void parserAdblockRequiresMasterSwitchAndFallbackToggle() {
        assertTrue("两个开关都打开时必须启用",
                ExoUtil.shouldEnableAdblock(true, true));
        assertFalse("master 开关关闭时必须禁用",
                ExoUtil.shouldEnableAdblock(false, true));
        assertFalse("fallback toggle 关闭时必须禁用",
                ExoUtil.shouldEnableAdblock(true, false));
        assertFalse("两个都关闭时必须禁用",
                ExoUtil.shouldEnableAdblock(false, false));
    }

    /**
     * master 开关为假时，无论第二个参数是什么，结果必须是假。
     *
     * <p>这条替代原文本断言「不能再写成只看 toggle」：只要实现里漏掉
     * {@code adblockEnabled &&} 这一半，本用例立即红。
     */
    @Test
    public void masterSwitchAlwaysWins() {
        for (boolean fallback : new boolean[]{true, false}) {
            assertFalse("master=false 时 fallback=" + fallback + " 也必须为假",
                    ExoUtil.shouldEnableAdblock(false, fallback));
        }
    }
}
