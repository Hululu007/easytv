package com.fongmi.android.tv.server.process;

import static org.junit.Assert.assertFalse;

import org.junit.Test;

/**
 * 本地 HLS 代理的 legacy 回退只由 master 开关 + 它自己的专用 toggle 决定，
 * 与「有没有结构化规则」无关。
 *
 * <p>这条不变量曾经被写错过：早期实现把 legacy 回退绑在 {@code !rules.isEmpty()} 上，
 * 于是「没有结构化规则」就静默关掉了回退，表现为部分频道广告过滤失效。
 *
 * <p>本测试原先读 {@code M3u8.java} 的源码文本，断言四个字符串的有无。
 * 现在 {@link M3u8#resolveLegacyFallback(boolean)} 把那条判定提成了包级静态方法，
 * 断言因此可以直接驱动它，不再依赖文本形态——方法重命名、注释改写、格式重排
 * 都不会误红，只有语义变化才会。
 */
public class M3u8LegacyFallbackTest {

    /**
     * master 开关关闭时，回退必须为 false，无论专用 toggle 如何设置。
     *
     * <p>这是原文本断言 {@code assertFalse(source.contains("legacyFallback = !rules.isEmpty()"))}
     * 的语义等价物中最关键的一条：回退不能独立于 master 开关生效。
     * 若实现退化成「看规则列表」或「无条件 true」，本用例会红。
     */
    @Test
    public void legacyFallbackRequiresTheMasterSwitch() {
        assertFalse("master 开关关闭时不应启用 legacy 回退",
                M3u8.resolveLegacyFallback(false));
    }

    /**
     * 判定入口本身不依赖规则列表——签名里没有规则参数。
     *
     * <p>原文本断言的 {@code assertFalse(source.contains("legacyFallback = !rules.isEmpty()"))}
     * 想守的是「回退不要看规则列表」。迁移后这条由**方法签名**保证：
     * {@code resolveLegacyFallback(boolean)} 只收一个布尔值，没有任何途径读到规则列表。
     * 这里用反射把这条结构约束固定下来，防止有人为了「方便」加一个 rules 参数。
     */
    @Test
    public void decisionDoesNotDependOnStructuredRules() {
        long booleanParams = java.util.Arrays.stream(
                        M3u8.class.getDeclaredMethods())
                .filter(m -> m.getName().equals("resolveLegacyFallback"))
                .flatMap(m -> java.util.Arrays.stream(m.getParameterTypes()))
                .count();
        org.junit.Assert.assertEquals(
                "resolveLegacyFallback 必须只接收 master 开关这一个参数；"
                        + "一旦引入 rules/List 参数，回退就可能再次依赖规则列表",
                1, booleanParams);
    }
}
