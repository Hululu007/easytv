package com.fongmi.android.tv.ui.activity;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * TMDB 匹配前必须把简繁字形压到同一侧，否则「喜劇之王 vs 喜剧之王」逐字符比较必然失败。
 *
 * <p>S1d 把这些方法搬进 {@code ui/detail/data/TmdbTextParsing}，断言随之改为读新类
 * （§2.9.4 B 类：不变量不变，只换被搜的对象）。最后一条仍锁 Activity——它约束调用方。
 */
public class TmdbDetailActivityHantMatchTest {

    private static final Path PARSING =
            Path.of("com", "fongmi", "android", "tv", "ui", "detail", "data", "TmdbTextParsing.java");

    @Test
    public void normalizeAppliesScriptCanonicalization() {
        String source = readSource(PARSING);
        String normalize = method(source, "public static String normalize(String text)");

        assertTrue("归一必须先做简繁归一", normalize.contains("canonicalTitle(text)"));
        assertTrue(source.contains("Trans.s2t(false, Objects.toString(text, \"\"))"));
    }

    @Test
    public void noiseTagDetectionCoversTraditionalTags() {
        String source = readSource(PARSING);
        String method = method(source, "public static boolean isTmdbNoiseTag(String text)");

        assertTrue("标签判定要走归一后的字形", method.contains("normalize(text)"));
        assertTrue("繁体标签「高碼」必须被识别", method.contains("高碼"));
        assertTrue("繁体标签「無水印」必须被识别", method.contains("無水印"));
        assertTrue("繁体标签「未刪減」必须被识别", method.contains("未刪減"));
    }

    @Test
    public void searchQueryCleanupStripsTraditionalNoiseTags() {
        String source = readSource(PARSING);
        String query = method(source, "public static String cleanTmdbSearchQuery(String text)");

        assertTrue("清洗词表要同时覆盖繁体写法，否则繁体标题的标签会混进搜索词", query.contains("高碼"));
        assertTrue(query.contains("無水印"));
        assertTrue(query.contains("連載至") || query.contains("連載"));
    }

    @Test
    public void mediaTypeScoringMatchesBothScripts() {
        String source = readSource(PARSING);
        String method = method(source, "public static int scoreTmdbMediaType(TmdbItem item");

        assertTrue("类型判定要用归一后的字形", method.contains("normalize(sourceVod.getTypeName()"));
        assertTrue("必须认得繁体「電視劇」", method.contains("電視劇"));
        assertTrue("必须认得繁体「電影」", method.contains("電影"));
    }

    @Test
    public void normalizedTextIsNeverUsedAsTmdbQueryWord() throws Exception {
        String source = readMainActivity();

        assertFalse("归一化产物只能用于比较，不能当查询词", source.contains("tmdbService.search(normalize("));
        assertFalse(source.contains("tmdbService.search(canonicalTitle("));
        assertFalse(source.contains("tmdbService.search(TmdbTextParsing.normalize("));
        assertFalse(source.contains("tmdbService.search(TmdbTextParsing.canonicalTitle("));
    }

    /** 取一个方法的源码区间（花括号配对，支持末尾方法）。 */
    private static String method(String source, String startMarker) {
        int start = source.indexOf(startMarker);
        assertTrue("missing method " + startMarker, start >= 0);
        int depth = 0;
        boolean started = false;
        for (int i = start; i < source.length(); i++) {
            char ch = source.charAt(i);
            if (ch == '{') {
                depth++;
                started = true;
            } else if (ch == '}') {
                depth--;
                if (started && depth == 0) return source.substring(start, i + 1);
            }
        }
        return source.substring(start);
    }

    private static String readMainActivity() throws Exception {
        return readSource(Path.of("com", "fongmi", "android", "tv", "ui", "activity", "TmdbDetailActivity.java"));
    }

    private static String readSource(Path relative) {
        try {
            // cwd 是 <repo>/app，不能再补 app/ 段。
            return Files.readString(Path.of("src", "main", "java").resolve(relative), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new AssertionError("cannot read " + relative, e);
        }
    }

    private static Path root() {
        return Files.exists(Path.of("src", "main")) ? Path.of(".") : Path.of("..");
    }
}
