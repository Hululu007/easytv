package com.fongmi.android.tv.ui.helper;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fongmi.android.tv.bean.Site;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * SiteRuleMatcher 的判据自检。
 *
 * 这段逻辑原本在 5 个来源对话框里逐字复制了 5 份；提取到一处后必须保证
 * 「大小写归一 + 等值优先 + 包含兜底」这三条语义没有被改写。
 */
public class SiteRuleMatcherTest {

    private static Site site(String key, String name) {
        Site site = new Site();
        site.setKey(key);
        site.setName(name);
        return site;
    }

    @Test
    public void exactKeyOrNameMatchesIgnoringCase() {
        Site target = site("QQ", "腾讯视频");
        assertTrue(SiteRuleMatcher.matchesRule(Collections.singletonList("qq"), target));
        assertTrue(SiteRuleMatcher.matchesRule(Collections.singletonList("腾讯视频"), target));
    }

    @Test
    public void substringStillMatches() {
        assertTrue(SiteRuleMatcher.matchesRule(Collections.singletonList("腾"), site("qq", "腾讯视频")));
        assertTrue(SiteRuleMatcher.matchesRule(Collections.singletonList("q"), site("qq", "腾讯")));
    }

    @Test
    public void rulesAreTrimmedAndBlankEntriesSkipped() {
        List<String> rules = new ArrayList<>(Arrays.asList("", "   ", "  QQ  "));
        assertTrue(SiteRuleMatcher.matchesRule(rules, site("qq", "腾讯")));
    }

    @Test
    public void unrelatedRuleDoesNotMatch() {
        assertFalse(SiteRuleMatcher.matchesRule(Collections.singletonList("youku"), site("qq", "腾讯视频")));
    }

    @Test
    public void nullInputsAreTolerated() {
        assertFalse(SiteRuleMatcher.matchesRule(null, site("qq", "腾讯")));
        assertFalse(SiteRuleMatcher.matchesRule(Collections.singletonList("qq"), null));
    }

    @Test
    public void nullSiteFieldsAreTreatedAsEmptyRatherThanThrowing() {
        Site blank = site(null, null);
        assertFalse(SiteRuleMatcher.matchesRule(Collections.singletonList("qq"), blank));
    }

    /**
     * 既有语义（**不是**这次提取引入的）：`TextUtils.isEmpty` 不把 " " 当空，于是
     * 纯空格规则 trim 成 ""，而 `String.contains("")` 恒为 true —— 该规则会命中
     * **所有**站点。5 个原实现逐字相同，提取时原样保留。
     *
     * 这是一个既有的潜在缺陷（用户填一个空格等于「全选」），但本轮是零行为变化的
     * 去重，不是修 bug。要改必须是一次显式行为变更 + 自己的 ADR。
     */
    @Test
    public void whitespaceOnlyRuleMatchesEverySiteAsBefore() {
        assertTrue(SiteRuleMatcher.matchesRule(Collections.singletonList(" "), site(null, null)));
        assertTrue(SiteRuleMatcher.matchesRule(Collections.singletonList(" "), site("qq", "腾讯")));
        assertTrue(SiteRuleMatcher.matchesRule(Collections.singletonList("   "), site("youku", "优酷")));
    }
}
