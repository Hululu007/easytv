package com.fongmi.android.tv.ui.detail.data;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.bean.TmdbItem;
import com.fongmi.android.tv.bean.Vod;

import java.time.LocalDateTime;
import java.util.List;

/**
 * TMDB 候选打分：把「同名候选排序」这件事从详情页里拿出来，变成可以单独验证的纯计算。
 *
 * <p>从 {@code TmdbDetailActivity} 切出的第一个 slice 片段（§4.6.2 S4 的数据侧）。
 * 这 6 个方法原本都是 {@code private}，且只依赖参数与 {@link TmdbTextParsing}，
 * 不碰 Activity 的任何状态——所以它们不需要宿主、不需要 Context，也不需要 mock。
 *
 * <p><b>权重是行为的一部分</b>：120/80/70/55/45/30/15/-1/-20/280/300 这些数字共同决定
 * 「两个同名 TMDB 条目谁更可能是用户要的那一个」。改动任何一个都会改变消歧结果，
 * 因此它们集中在这里而不是散落在 1.3 万行里。
 */
public final class TmdbMatchScoring {

    private TmdbMatchScoring() {
    }

    /** 标题匹配：先走严格匹配，严格为 0 时用「去掉年份后的完全相等」兜底（280 分）。 */
    public static int scoreSmartTitle(TmdbItem item, String normalizedKeyword) {
        int strict = TmdbTextParsing.scoreTitle(item, normalizedKeyword);
        if (strict > 0) return strict;
        int year = itemYear(item);
        String cleaned = year > 0
                ? TmdbTextParsing.removeYearFromTitle(item.getTitle(), year)
                : TmdbTextParsing.cleanTmdbSearchQuery(item.getTitle());
        return TmdbTextParsing.normalize(cleaned).equals(normalizedKeyword) ? 280 : 0;
    }

    /** 年份匹配：同年 120，差一年 70，其余负分。 */
    public static int scoreSmartYear(TmdbItem item, int sourceYear) {
        if (sourceYear <= 0) return 0;
        int itemYear = itemYear(item);
        if (itemYear <= 0) return -20;
        int diff = Math.abs(itemYear - sourceYear);
        if (diff == 0) return 120;
        if (diff == 1) return 70;
        return -1;
    }

    /** 新鲜度：越新的作品越可能是用户要找的那一部。 */
    public static int scoreFreshness(TmdbItem item) {
        int year = itemYear(item);
        if (year <= 0) return 0;
        int age = LocalDateTime.now().getYear() - year;
        if (age <= 0) return 80;
        if (age == 1) return 70;
        if (age <= 3) return 55;
        if (age <= 5) return 45;
        if (age <= 10) return 30;
        return 15;
    }

    /**
     * 「同名且唯一最新」判定。只有站源没有年份、标题又严格命中（≥300）时才启用，
     * 用于在多个同名条目里挑出唯一明显更新的那个。
     */
    public static boolean isUniqueNewest(TmdbTextParsing.TmdbCandidate best,
                                         List<TmdbTextParsing.TmdbCandidate> candidates,
                                         int sourceYear) {
        if (sourceYear > 0 || best.titleScore() < 300) return false;
        int bestYear = itemYear(best.item());
        if (bestYear <= 0) return false;
        for (TmdbTextParsing.TmdbCandidate candidate : candidates) {
            if (candidate == best) continue;
            int year = itemYear(candidate.item());
            if (year >= bestYear && candidate.score() >= best.score() - 10) return false;
        }
        return true;
    }

    /** 年份只允许同年加分；不同年已经在候选过滤阶段剔除，不做近似年份匹配。 */
    public static int scoreYear(TmdbItem item, int sourceYear) {
        if (sourceYear <= 0) return 0;
        return itemYear(item) == sourceYear ? 120 : 0;
    }

    /**
     * 取条目年份。搜索结果里的年份通常在副标题中（如「剧集 · 2026-05-10 · 评分 9.2」），
     * 副标题没有时再从标题兜底，兼容站源或接口返回的特殊格式。
     */
    public static int itemYear(TmdbItem item) {
        int year = TmdbTextParsing.firstYear(item.getSubtitle());
        return year > 0 ? year : TmdbTextParsing.firstYear(item.getTitle());
    }

    /**
     * 演员/主创低权重加分。部分入口带 credit 信息，此处只做 80 分加分；
     * 主要的演员/主创消歧在详情拉取后完成。
     */
    public static int scorePeople(TmdbItem item, @Nullable Vod sourceVod) {
        if (sourceVod == null) return 0;
        String text = TmdbTextParsing.normalize(
                sourceVod.getActor() + " " + sourceVod.getDirector() + " " + sourceVod.getContent());
        String credit = TmdbTextParsing.normalize(item.getCredit());
        if (text.isEmpty() || credit.isEmpty()) return 0;
        return text.contains(credit) || credit.contains(text) ? 80 : 0;
    }
}
