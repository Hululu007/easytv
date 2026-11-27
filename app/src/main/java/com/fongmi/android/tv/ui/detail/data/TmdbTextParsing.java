package com.fongmi.android.tv.ui.detail.data;

import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.github.catvod.crawler.SpiderDebug;
import com.github.catvod.utils.Trans;
import com.fongmi.android.tv.utils.MediaTitleResolution;
import com.fongmi.android.tv.ui.helper.TmdbRecommendationRows;

import com.fongmi.android.tv.bean.TmdbItem;
import com.fongmi.android.tv.bean.Vod;
import com.github.catvod.utils.Trans;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.HashSet;
import java.util.List;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TmdbTextParsing {

    private TmdbTextParsing() {
    }

    /** 按 key 链下钻；任一层缺失或类型不符返回 {@code null}（空数组/空对象由调用方决定）。 */
    private static JsonElement descend(JsonObject object, String... keys) {
        JsonElement current = object;
        for (String key : keys) {
            if (current == null || !current.isJsonObject()) return null;
            JsonObject node = current.getAsJsonObject();
            if (!node.has(key) || node.get(key).isJsonNull()) return null;
            current = node.get(key);
        }
        return current;
    }

    public static JsonArray array(JsonObject object, String... keys) {
        JsonElement current = descend(object, keys);
        return current != null && current.isJsonArray() ? current.getAsJsonArray() : new JsonArray();
    }

    public static JsonObject object(JsonObject object, String... keys) {
        JsonElement current = descend(object, keys);
        return current != null && current.isJsonObject() ? current.getAsJsonObject() : null;
    }
    public static String string(JsonObject object, String... keys) {
        for (String key : keys) {
            if (object != null && object.has(key) && !object.get(key).isJsonNull()) {
                String value = object.get(key).getAsString();
                if (!TextUtils.isEmpty(value)) return value.trim();
            }
        }
        return "";
    }
    public static String coalesce(String... values) {
        for (String value : values) if (!TextUtils.isEmpty(value)) return value;
        return "";
    }
    public static double doubleValue(JsonObject object, String key) {
        if (object == null || !object.has(key) || object.get(key).isJsonNull()) return 0;
        try {
            return object.get(key).getAsDouble();
        } catch (Throwable ignored) {
            return 0;
        }
    }
    /** 只做标点/空白/大小写归一，不做简繁转换。噪声词表与类型关键词都是简体字形。 */
    public static String plainNormalize(String text) {
        return Objects.toString(text, "").replaceAll("[\\s·•:：\\-_/\\\\|()（）\\[\\]【】]+", "").trim().toLowerCase(Locale.ROOT);
    }

    /**
     * 站源标题压到繁体一侧再比较。
     *
     * <p>方向只能单向转繁：t2s 存在 10 组「多简对一繁」坍缩，会把余罪/强势/线上等常用简体词改坏。
     * 必须显式传 {@code pass=false}，{@code Trans.s2t(String)} 在简体态会短路返回原文而假绿。
     */
    public static String canonicalTitle(String text) {
        return Trans.s2t(false, Objects.toString(text, ""));
    }
    public static String normalize(String text) {
        return plainNormalize(canonicalTitle(text));
    }
    /** 只识别 1900-2099 的四位年份，避免把集数、清晰度、评分等数字误当年份。 */
    public static int firstYear(String text) {
        Matcher matcher = Pattern.compile("(19\\d{2}|20\\d{2})").matcher(Objects.toString(text, ""));
        while (matcher.find()) {
            int year = Integer.parseInt(matcher.group(1));
            if (year >= 1900 && year <= 2099) return year;
        }
        return 0;
    }
    public static String firstNonEmptyGroup(Matcher matcher, int... groups) {
        if (matcher == null || groups == null) return "";
        for (int group : groups) {
            String value = matcher.group(group);
            if (!TextUtils.isEmpty(value)) return value;
        }
        return "";
    }
    public static int normalizeSourceNumber(String value) {
        if (TextUtils.isEmpty(value)) return -1;
        value = value.trim();
        try {
            if (value.matches("\\d+")) return Integer.parseInt(value.replaceFirst("^0+(?!$)", ""));
        } catch (Exception ignored) {
            return -1;
        }
        int number = parseSmallChineseNumber(value);
        return number > 0 ? number : -1;
    }
    public static int parseSmallChineseNumber(String value) {
        if (TextUtils.isEmpty(value)) return 0;
        value = value.replace("两", "二").replace("零", "").replace("〇", "");
        if (value.matches("[一二三四五六七八九]")) return chineseDigit(value.charAt(0));
        int tenIndex = value.indexOf("十");
        if (tenIndex >= 0) {
            int tens = tenIndex == 0 ? 1 : chineseDigit(value.charAt(tenIndex - 1));
            int ones = tenIndex == value.length() - 1 ? 0 : chineseDigit(value.charAt(tenIndex + 1));
            return tens * 10 + ones;
        }
        return 0;
    }
    public static int chineseDigit(char value) {
        int index = "一二三四五六七八九".indexOf(value);
        return index < 0 ? 0 : index + 1;
    }
    public static int firstSeasonNumber(JsonObject detail) {
        try {
            JsonArray seasons = array(detail, "seasons");
            int fallback = -1;
            for (JsonElement element : seasons) {
                try {
                    if (!element.isJsonObject()) continue;
                    JsonObject object = element.getAsJsonObject();
                    if (!object.has("season_number") || object.get("season_number").isJsonNull()) continue;
                    int number = object.get("season_number").getAsInt();
                    if (number > 0) return number;
                    if (fallback < 0) fallback = number;
                } catch (Throwable ignored) {
                }
            }
            return fallback;
        } catch (Throwable ignored) {
            return -1;
        }
    }
    public static int tmdbSeasonYear(JsonObject detail, int seasonNumber) {
        try {
            for (JsonElement element : array(detail, "seasons")) {
                if (!element.isJsonObject()) continue;
                JsonObject season = element.getAsJsonObject();
                if (season.has("season_number") && !season.get("season_number").isJsonNull()
                        && season.get("season_number").getAsInt() == seasonNumber) {
                    return firstYear(string(season, "air_date"));
                }
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }
    public static Set<String> explicitCountryCodes(@Nullable Vod sourceVod) {
        Set<String> codes = new HashSet<>();
        if (sourceVod == null) return codes;
        String text = normalize(sourceVod.getArea() + " " + sourceVod.getTypeName() + " " + sourceVod.getRemarks() + " " + sourceVod.getName());
        addCountryCode(codes, text, "CN", "中国", "中國", "大陆", "大陸", "内地", "內地", "国产", "國產", "华语", "華語");
        addCountryCode(codes, text, "HK", "香港", "港剧", "港劇");
        addCountryCode(codes, text, "TW", "台湾", "台灣", "台剧", "台劇");
        addCountryCode(codes, text, "JP", "日本", "日剧", "日劇", "日影", "日漫");
        addCountryCode(codes, text, "KR", "韩国", "韓國", "韩剧", "韓劇", "韩影", "韓影");
        addCountryCode(codes, text, "US", "美国", "美國", "美剧", "美劇", "欧美", "歐美");
        addCountryCode(codes, text, "GB", "英国", "英國", "英剧", "英劇");
        addCountryCode(codes, text, "TH", "泰国", "泰國", "泰剧", "泰劇");
        addCountryCode(codes, text, "IN", "印度");
        return codes;
    }

    private static void addCountryCode(Set<String> codes, String text, String code, String... words) {
        for (String word : words) {
            if (!text.contains(normalize(word))) continue;
            codes.add(code);
            return;
        }
    }
    public static Set<String> tmdbCountryCodes(JsonObject detail) {
        Set<String> codes = new HashSet<>();
        for (JsonElement element : array(detail, "origin_country")) {
            if (element.isJsonPrimitive()) codes.add(element.getAsString().toUpperCase(Locale.ROOT));
        }
        for (JsonElement element : array(detail, "production_countries")) {
            if (!element.isJsonObject()) continue;
            JsonObject country = element.getAsJsonObject();
            String code = string(country, "iso_3166_1").toUpperCase(Locale.ROOT);
            if (!TextUtils.isEmpty(code)) codes.add(code);
            String name = normalize(string(country, "name"));
            if (name.contains("china") || name.contains("中国") || name.contains("中國")
                    || name.contains("大陆") || name.contains("大陸") || name.contains("内地") || name.contains("內地")) {
                codes.add("CN");
            }
        }
        return codes;
    }
    public static String certificationForRegion(JsonArray results, String region, boolean tv) {
        try {
            if (TextUtils.isEmpty(region)) return "";
            for (JsonElement element : results) {
                try {
                    if (!element.isJsonObject()) continue;
                    JsonObject object = element.getAsJsonObject();
                    if (!region.equalsIgnoreCase(string(object, "iso_3166_1"))) continue;
                    return tv ? string(object, "rating") : firstReleaseCertification(object);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }
    public static String firstCertification(JsonArray results, boolean tv) {
        for (JsonElement element : results) {
            if (!element.isJsonObject()) continue;
            String value = tv ? string(element.getAsJsonObject(), "rating") : firstReleaseCertification(element.getAsJsonObject());
            if (!TextUtils.isEmpty(value)) return value;
        }
        return "";
    }

    static String firstReleaseCertification(JsonObject object) {
        for (JsonElement release : array(object, "release_dates")) {
            if (!release.isJsonObject()) continue;
            String value = string(release.getAsJsonObject(), "certification");
            if (!TextUtils.isEmpty(value)) return value;
        }
        return "";
    }
    public static int scoreTmdbVote(TmdbItem item) {
        Matcher matcher = Pattern.compile("评分\\s*([0-9](?:\\.[0-9])?)").matcher(item.getSubtitle());
        double vote = 0;
        if (matcher.find()) {
            try {
                vote = Double.parseDouble(matcher.group(1));
            } catch (Throwable ignored) {
            }
        }
        if (vote >= 8.0) return 20;
        if (vote >= 7.0) return 12;
        if (vote >= 6.0) return 5;
        return 0;
    }
    public static String formatBoxOffice(long revenue) {
        if (revenue <= 0) return "";
        if (revenue >= 100_000_000L) return String.format(Locale.ROOT, "%.2f亿", revenue / 100_000_000d);
        if (revenue >= 10_000L) return String.format(Locale.ROOT, "%.0f万", revenue / 10_000d);
        return String.valueOf(revenue);
    }
    public static void addSeasonCount(Map<Integer, Integer> counts, JsonElement element, boolean regularOnly) {
        try {
            if (!element.isJsonObject()) return;
            JsonObject object = element.getAsJsonObject();
            if (!object.has("season_number") || object.get("season_number").isJsonNull()) return;
            int number = object.get("season_number").getAsInt();
            if (regularOnly && number <= 0) return;
            int count = object.has("episode_count") && !object.get("episode_count").isJsonNull() ? object.get("episode_count").getAsInt() : 0;
            counts.put(number, count);
        } catch (Throwable ignored) {
        }
    }
    public static String cleanTmdbSearchQuery(String text) {
        String raw = Objects.toString(text, "").trim();
        if (TextUtils.isEmpty(raw)) return "";
        String cleaned = raw;
        cleaned = cleaned.replaceAll("(?i)\\.(mkv|mp4|avi|mov|wmv|flv|rmvb|ts|m2ts)$", "");
        cleaned = removeNoiseBrackets(cleaned);
        cleaned = cleaned.replaceAll("(?i)\\b(S\\d{1,2}|Season\\s*\\d{1,2})\\b", " ");
        for (String unit : new String[]{"季部", "集话話"}) cleaned = cleaned.replaceAll(
                "第\\s*[一二三四五六七八九十百零〇两0-9]+\\s*[" + unit + "]", " ");
        cleaned = cleaned.replaceAll("(全|共|更新至|更至|连载至|連載至)\\s*[0-9一二三四五六七八九十百零〇]+\\s*[集话話]", " ");
        cleaned = cleaned.replaceAll("(?i)\\b(4K|8K|1080P|2160P|720P|HDR|HDR10|DV|WEB[- ]?DL|BluRay|BDRip|Remux|HEVC|H\\.?265|H\\.?264|x265|x264|AAC|DTS|DDP?5?\\.?1|Atmos|NF|Netflix|AMZN|DSNP)\\b", " ");
        cleaned = cleaned.replaceAll("(?i)(?<!\\d)(?:24|25|30|50|60|120)\\s*(?:fps|帧)(?![\\u4e00-\\u9fffA-Za-z0-9])", " ");
        cleaned = cleaned.replaceAll("(更新至|更至|连载至|連載至)\\s*$", " ");
        cleaned = cleaned.replaceAll("(国语版|国配版|普通话版|粤语版|台语版|闽南语版|原声版|配音版|中字版|字幕版|台版|台灣版|台湾版|港版|港澳版|大陆版|內地版|内地版|中国版|中國版|泰版|泰国版|泰國版|韩版|韩国版|韓國版|日版|日本版|美版|美国版|美國版|英版|英国版|英國版)", " ");
        cleaned = cleaned.replaceAll("(真彩|臻彩|高码|高码率|高碼|高碼率|无水印|無水印|无台标|無台標|国语|國語|国配|國配|国粤|國粵|粤语|粵語|中字|字幕|内封|內封|简繁|簡繁|双语|雙語|官中|杜比|合集|全集|完结|完結|未删减|未刪減|加长版|加長版|修复版|修復版)", " ");
        cleaned = tidy(cleaned);
        return TextUtils.isEmpty(cleaned) ? raw : cleaned;
    }

    /** 收尾：空白归一 + 去首尾标点；两个清洗入口共用同一套规则。 */
    private static String tidy(String text) {
        text = text.replaceAll("[._\\-+]+", " ");
        text = text.replaceAll("\\s+", " ").trim();
        return text.replaceAll("^[\\s:：,，.。·|/\\\\]+|[\\s:：,，.。·|/\\\\]+$", "");
    }

    public static String removeNoiseBrackets(String text) {
        Matcher matcher = Pattern.compile("[\\[【「『(（]([^\\]】」』)）]{1,40})[\\]】」』)）]").matcher(text);
        StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            matcher.appendReplacement(buffer, isTmdbNoiseTag(matcher.group(1)) ? " " : Matcher.quoteReplacement(matcher.group()));
        }
        matcher.appendTail(buffer);
        return buffer.toString();
    }
    public static boolean isTmdbNoiseTag(String text) {
        String value = normalize(text);
        if (TextUtils.isEmpty(value)) return true;
        return value.matches("(?i).*(4k|8k|1080p|2160p|720p|hdr|hdr10|dv|webdl|bluray|bdrip|remux|hevc|h265|h264|x265|x264|aac|dts|ddp|atmos|nf|netflix|amzn|dsnp|真彩|臻彩|高碼|高碼率|無水印|無台標|國語|國配|國粵|粵語|中字|字幕|內封|簡繁|雙語|官中|杜比|合集|全集|完結|未刪減|加長版|修復版|國語版|國配版|普通話版|粵語版|台語版|閩南語版|原聲版|配音版|中字版|字幕版|台版|台灣版|港版|港澳版|大陸版|內地版|中國版|泰版|泰國版|韓版|韓國版|日版|日本版|美版|美國版|英版|英國版).*");
    }
    public static String removeYearFromTitle(String text, int year) {
        String cleaned = Objects.toString(text, "").replaceAll("(?<!\\d)" + year + "(?!\\d)", " ");
        cleaned = cleaned.replaceAll("[\\[【「『(（]\\s*[\\]】」』)）]", " ");
        return cleanTmdbSearchQuery(cleaned);
    }
    public static int scoreTmdbMediaType(TmdbItem item, @Nullable Vod sourceVod) {
        if (sourceVod == null) return 0;
        String type = normalize(sourceVod.getTypeName() + " " + sourceVod.getRemarks());
        if (TextUtils.isEmpty(type)) return 0;
        boolean tv = type.contains("劇") || type.contains("集") || type.contains("連續") || type.contains("電視劇");
        boolean movie = type.contains("電影") || type.contains("影片");
        if (tv && "tv".equalsIgnoreCase(item.getMediaType())) return 20;
        if (movie && "movie".equalsIgnoreCase(item.getMediaType())) return 20;
        if ((tv && "movie".equalsIgnoreCase(item.getMediaType())) || (movie && "tv".equalsIgnoreCase(item.getMediaType()))) return -30;
        return 0;
    }
    public static int scoreTmdbCountry(JsonObject detail, @Nullable Vod sourceVod) {
        Set<String> preferred = preferredCountryCodes(sourceVod);
        Set<String> countries = tmdbCountryCodes(detail);
        if (countries.isEmpty()) return 0;
        boolean explicit = hasExplicitCountryPreference(sourceVod);
        for (String code : preferred) if (countries.contains(code)) return explicit ? 120 : 45;
        return explicit ? -60 : 0;
    }
    public static Set<String> preferredCountryCodes(@Nullable Vod sourceVod) {
        Set<String> codes = explicitCountryCodes(sourceVod);
        return codes.isEmpty() ? Set.of("CN") : codes;
    }
    public static boolean hasExplicitCountryPreference(@Nullable Vod sourceVod) {
        return !explicitCountryCodes(sourceVod).isEmpty();
    }

    /** 每季集数；优先只统计常规季，全部为 0 时退回包含特别篇。 */
    public static Map<Integer, Integer> seasonEpisodeCounts(JsonObject detail) {
        Map<Integer, Integer> counts = new java.util.LinkedHashMap<>();
        JsonArray seasons = array(detail, "seasons");
        for (JsonElement element : seasons) addSeasonCount(counts, element, true);
        if (counts.isEmpty()) for (JsonElement element : seasons) addSeasonCount(counts, element, false);
        return counts;
    }
    public static void logTmdbMatch(String format, Object... args) {
        SpiderDebug.log("tmdb-match", format, args);
    }

    /** 把 TMDB 匹配结果写进 Intent；没有 tmdbId 或 mediaType 时不写（调用方据此判断"未匹配"）。 */
    public static void putTmdbItem(android.content.Intent intent, @Nullable TmdbItem item) {
        if (item == null || item.getTmdbId() <= 0 || TextUtils.isEmpty(item.getMediaType())) return;
        intent.putExtra("tmdb_id", item.getTmdbId());
        intent.putExtra("tmdb_media_type", item.getMediaType());
        intent.putExtra("tmdb_title", item.getTitle());
        intent.putExtra("tmdb_subtitle", item.getSubtitle());
        intent.putExtra("tmdb_overview", item.getOverview());
        intent.putExtra("tmdb_poster", item.getPosterUrl());
        intent.putExtra("tmdb_backdrop", item.getBackdropUrl());
        intent.putExtra("tmdb_credit", item.getCredit());
    }

    public static int scoreTitle(TmdbItem item, String normalizedKeyword) {
        // 标题分只给完全一致的结果。这里故意不支持“候选包含关键词”，防止短标题误吸附长标题。
        String title = TmdbTextParsing.normalize(item.getTitle());
        if (TextUtils.isEmpty(title) || TextUtils.isEmpty(normalizedKeyword)) return 0;
        if (title.equals(normalizedKeyword)) return 300;
        return 0;
    }

    public static boolean shouldAcceptFirstExact(TmdbCandidate best, @Nullable TmdbCandidate second, String keyword, @Nullable Vod sourceVod) {
        if (sourceVod != null || best == null || second == null) return false;
        if (best.score != second.score || best.titleScore < 300 || second.titleScore < 300) return false;
        String normalized = TmdbTextParsing.normalize(keyword);
        return TmdbTextParsing.normalize(best.item.getTitle()).equals(normalized) && TmdbTextParsing.normalize(second.item.getTitle()).equals(normalized);
    }

    public static boolean isSameItem(@Nullable TmdbItem first, @Nullable TmdbItem second) {
        if (first == second) return true;
        if (first == null || second == null) return false;
        return first.getTmdbId() == second.getTmdbId() && TextUtils.equals(first.getMediaType(), second.getMediaType());
    }

    public static boolean shouldSkipRawQuery(String rawTitle, MediaTitleResolution resolution) {
        String canonical = resolution.getCanonicalTitle();
        return !TextUtils.isEmpty(rawTitle)
                && !TextUtils.isEmpty(canonical)
                && !TmdbTextParsing.normalize(rawTitle).equals(TmdbTextParsing.normalize(canonical));
    }

    public static boolean containsQuery(List<String> queries, String query) {
        for (String item : queries) if (item.equalsIgnoreCase(query)) return true;
        return false;
    }

    public static void addSourceTitleAlias(List<String> aliases, String title) {
        if (TextUtils.isEmpty(title) || aliases.contains(title)) return;
        aliases.add(title);
    }

    public static int smartAcceptScore(int sourceYear) {
        return sourceYear > 0 ? 390 : 335;
    }

    public static boolean sameRecommendationItem(TmdbItem first, TmdbItem second) {
        return TmdbRecommendationRows.sameIdentity(first, second);
    }

    public static String normalizeImdbBrand(String text) {
        if (TextUtils.isEmpty(text)) return text;
        if (text.regionMatches(true, 0, "imdb", 0, 4)) return "IMDB" + text.substring(4);
        return text.replace("IMDb", "IMDB");
    }

    public static String regionFromLanguage(String language) {
        if (TextUtils.isEmpty(language)) return "";
        int separator = language.indexOf('-');
        return separator >= 0 && separator + 1 < language.length() ? language.substring(separator + 1).toUpperCase(Locale.ROOT) : "";
    }

    public static boolean hasSourcePeople(@Nullable Vod sourceVod) {
        // 没有演员、导演、简介时，无法做可靠的人名消歧，继续弹出手动选择更稳妥。
        if (sourceVod == null) return false;
        return !TextUtils.isEmpty(sourceVod.getActor()) || !TextUtils.isEmpty(sourceVod.getDirector()) || !TextUtils.isEmpty(sourceVod.getContent());
    }

    public static void addQuery(List<String> queries, String query) {
        String value = Objects.toString(query, "").trim();
        if (TextUtils.isEmpty(value) || containsQuery(queries, value)) return;
        queries.add(value);
    }

    public static boolean mergeRecommendationRatings(List<TmdbItem> current, List<TmdbItem> enriched) {
        if (current == null || enriched == null || current.isEmpty() || enriched.isEmpty()) return false;
        boolean changed = false;
        for (TmdbItem candidate : enriched) {
            if (candidate == null || candidate.getDoubanRating() <= 0) continue;
            for (int index = 0; index < current.size(); index++) {
                TmdbItem existing = current.get(index);
                if (!sameRecommendationItem(existing, candidate)) continue;
                if (Double.compare(existing.getDoubanRating(), candidate.getDoubanRating()) != 0) {
                    current.set(index, candidate);
                    changed = true;
                }
                break;
            }
        }
        return changed;
    }

    /** TMDB 候选及其两项分数；detail 在搜索阶段为 null。 */
    public record TmdbCandidate(TmdbItem item, int titleScore, int score, @Nullable JsonObject detail) {
    }

    public static List<String> automaticQueries(MediaTitleResolution resolution, String rawTitle) {
        List<String> result = new ArrayList<>();
        for (String title : resolution.queryTitles()) {
            if (TextUtils.isEmpty(title)) continue;
            if (title.equals(rawTitle) && TmdbTextParsing.shouldSkipRawQuery(rawTitle, resolution)) continue;
            TmdbTextParsing.addQuery(result, title);
        }
        if (result.isEmpty()) TmdbTextParsing.addQuery(result, rawTitle);
        return result;
    }
}
