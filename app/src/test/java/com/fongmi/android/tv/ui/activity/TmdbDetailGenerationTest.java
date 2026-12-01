package com.fongmi.android.tv.ui.activity;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 过期的加载结果不得回填到新页面。
 *
 * <p>场景：用户在详情页快速切到别的条目，前一个条目的网络结果晚到。若它直接
 * {@code runOnAliveUi(...)} 回填，屏幕上会出现「页面 A 的标题 + 页面 B 的内容」。
 * 所以每次 {@code loadContent} 开始都自增 {@code loadGeneration} 并捕获快照，
 * 结果回来时用 {@link TmdbDetailActivity#isStaleLoad(int, int, boolean)} 判定。
 *
 * <p>本测试原先读 {@code TmdbDetailActivity.loadContent} 的源码文本，比对
 * {@code detailForSource} → generation 检查 → {@code runOnAliveUi} → identity 检查
 * 四个语句的字符下标顺序。现在直接驱动判定函数——重命名、注释、格式化都不会误红，
 * 只有「过期结果被当成有效」这个语义变化才会。
 */
public class TmdbDetailGenerationTest {

    /** 快照与当前一致且线程未被中断 -> 结果有效。 */
    @Test
    public void matchingGenerationIsAccepted() {
        assertFalse("同一代加载的结果必须被接受",
                TmdbDetailActivity.isStaleLoad(7, 7, false));
    }

    /** 期间又开始了新的加载（generation 已前进）-> 旧结果必须整体丢弃。 */
    @Test
    public void newerGenerationInvalidatesTheOldResult() {
        assertTrue("加载被更新的请求取代后，旧结果必须丢弃",
                TmdbDetailActivity.isStaleLoad(7, 8, false));
        assertTrue("差距多大都一样——只要不相等就是过期",
                TmdbDetailActivity.isStaleLoad(1, 99, false));
    }

    /** 线程被要求退出时，即使 generation 未变也必须提前返回。 */
    @Test
    public void interruptionAlsoDiscardsTheResult() {
        assertTrue("线程被中断时必须提前返回",
                TmdbDetailActivity.isStaleLoad(7, 7, true));
        assertTrue("两个条件同时成立时同样丢弃",
                TmdbDetailActivity.isStaleLoad(7, 8, true));
    }
}
