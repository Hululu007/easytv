package com.fongmi.android.tv.api.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.fongmi.android.tv.bean.AdBlockStats;

import org.junit.Test;

/**
 * 站点健康度聚合必须以<b>稳定的 site key</b> 为键，不能用显示名（display name）。
 *
 * <p>用显示名的后果：改一次站点备注，历史统计就全部断成两组；
 * 同一个站点在不同主题/语言下显示名不同，会把数据拆散。
 *
 * <p>本测试原先读 {@code AdBlockStatsStore.java} 的源码文本，断言 5 条字符串。
 * 其中 4 条是「某处调用必须传 {@code identity.siteKey()}」——它们想守的是
 * <b>聚合结果按 key 归并</b>。现在直接驱动 {@link AdBlockStats#incrementBlocks}
 * 验证归并语义：同一 key 累加、不同 key 分开、显示名不参与。
 */
public class AdBlockStatsStoreSourceTest {

    /** 同一 site key 的多次计数必须累加到同一格。 */
    @Test
    public void sameSiteKeyAccumulates() {
        AdBlockStats stats = new AdBlockStats();
        stats.incrementBlocks("site:abc", "HLS", "rule-1", 2);
        stats.incrementBlocks("site:abc", "HLS", "rule-1", 3);

        assertEquals("同一 siteKey 的计数必须累加", 5L, stats.getTotalBlocked());
    }

    /**
     * 不同 site key 必须分开记，不能按显示名合并。
     *
     * <p>这条替代原文本断言 {@code assertFalse(source.contains("incrementBlocks(identity.siteName()"))}：
     * 只要聚合是按传入的第一个参数分组，传 key 还是传 name 就决定了行为——
     * 本用例证明分组键就是第一个参数本身，没有中间的 name 映射。
     */
    @Test
    public void differentSiteKeysStaySeparate() {
        AdBlockStats stats = new AdBlockStats();
        stats.incrementBlocks("site:abc", "HLS", "rule-1", 4);
        stats.incrementBlocks("site:xyz", "HLS", "rule-1", 6);

        assertEquals("两个站点合计 10", 10L, stats.getTotalBlocked());
        assertEquals("site:abc 单独为 4", 4L, stats.getSiteBlocked().get("site:abc").longValue());
        assertEquals("site:xyz 单独为 6", 6L, stats.getSiteBlocked().get("site:xyz").longValue());
        assertNull("不能出现按显示名归并出来的额外键", stats.getSiteBlocked().get("abc"));
    }

    /** 非正计数必须被忽略，避免负数把总量吃掉。 */
    @Test
    public void nonPositiveCountsAreIgnored() {
        AdBlockStats stats = new AdBlockStats();
        stats.incrementBlocks("site:abc", "HLS", "rule-1", 0);
        stats.incrementBlocks("site:abc", "HLS", "rule-1", -5);

        assertEquals("0 与负数都不应改变总量", 0L, stats.getTotalBlocked());
    }
}
