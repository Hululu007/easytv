package com.fongmi.android.tv.history;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GlobalHistorySettingSourceTest {

    @Test
    public void settingDefinesThreeStateGlobalHistoryModeDefaultingOff() throws Exception {
        String source = read("app/src/main/java/com/fongmi/android/tv/setting/Setting.java");

        assertTrue(source.contains("GLOBAL_HISTORY_OFF = 0"));
        assertTrue(source.contains("GLOBAL_HISTORY_AUTO = 1"));
        assertTrue(source.contains("GLOBAL_HISTORY_SEARCH = 2"));
        assertTrue(source.contains("getAll().get(\"global_history_mode\")"));
        assertTrue(source.contains("Prefers.put(\"global_history_mode\""));
    }

    @Test
    public void explicitGlobalHistoryOffIsPersistedDistinctly() throws Exception {
        String source = read("app/src/main/java/com/fongmi/android/tv/setting/Setting.java");

        assertTrue(source.contains("mode == GLOBAL_HISTORY_OFF ? -1 : mode"));
        assertTrue(source.contains("value instanceof Boolean legacy"));
        assertTrue(source.contains("value instanceof Number number"));
        assertTrue(source.contains("return clampGlobalHistoryMode(number.intValue())"));
    }

    @Test
    public void bothPersonalSettingScreensExposeGlobalHistoryMode() throws Exception {
        String mobile = read("app/src/main/java/com/fongmi/android/tv/ui/fragment/SettingPersonalFragment.java");
        String leanback = read("app/src/main/java/com/fongmi/android/tv/ui/activity/SettingPersonalActivity.java");
        String mobileLayout = read("app/src/main/res/layout/fragment_setting_personal.xml");
        String leanbackLayout = read("app/src/main/res/layout/activity_setting_personal.xml");

        assertTrue(mobile.contains("mBinding.globalHistory"));
        assertTrue(mobile.contains("event.getActionMasked() == MotionEvent.ACTION_DOWN"));
        assertFalse(mobile.contains("event.getActionMasked() == MotionEvent.ACTION_UP"));
        assertTrue(mobile.contains("MotionEvent.ACTION_CANCEL) globalHistoryTouchStarted = false"));
        assertTrue(mobile.contains("if (!globalHistoryTouchStarted) return"));
        assertTrue(mobile.contains("globalHistoryTouchStarted = false"));
        assertTrue(mobile.contains("select_global_history_mode"));
        assertTrue(leanback.contains("mBinding.globalHistory"));
        assertTrue(leanback.contains("select_global_history_mode"));
        assertTrue(mobileLayout.contains("@+id/globalHistory"));
        assertTrue(leanbackLayout.contains("@+id/globalHistory"));
    }

    @Test
    public void backupIncludesBothGlobalAndTmdbHistoryPreferences() throws Exception {
        String source = read("app/src/main/java/com/fongmi/android/tv/bean/Backup.java");

        assertTrue(source.contains("\"global_history_mode\""));
        assertTrue(source.contains("\"history_aggregation_by_tmdb\""));
    }

    /**
     * c6 之后 {@code app/src/{{leanback,mobile}}/...} 已不存在：两套实现搬进了
     * {@code src/main} 并改名为 {@code XxxTv} / {@code XxxPhone}。读取源码的测试
     * 因此需要在这里重定向一次，而不是各自去拼一个已经删除的目录。
     *
     * <p>依次尝试：原路径（含去掉 {@code app/} 前缀的变体）→ 把 flavour 段换成
     * {@code src/main} 的原文件名 → 加 {@code Tv}/{@code Phone} 后缀。全部落空时
     * 抛出带完整候选列表的异常：静默跳过会让断言在错误的前提下"通过"。
     */
    private static Path c6Path(String relative) {
        java.util.List<String> tried = new java.util.ArrayList<>();
        String normalised = relative.replace('\\', '/');
        if (normalised.startsWith("app/")) normalised = normalised.substring(4);
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("src/(leanback|mobile)/(?:main/)?(.*)$")
                .matcher(normalised);
        java.util.List<String> candidates = new java.util.ArrayList<>();
        if (matcher.find()) {
            String side = "leanback".equals(matcher.group(1)) ? "Tv" : "Phone";
            String tail = matcher.group(2);
            candidates.add("src/main/" + tail);
            int dot = tail.lastIndexOf('.');
            if (dot > 0) {
                candidates.add("src/main/" + tail.substring(0, dot) + side + tail.substring(dot));
            }
        } else {
            candidates.add(normalised);
        }
        for (String candidate : candidates) {
            tried.add(candidate);
            Path path = Path.of(candidate);
            if (Files.exists(path)) return path;
        }
        throw new IllegalStateException("no c6 successor for '" + relative + "'; tried " + tried);
    }

    private static String read(String relative) throws Exception {
        Path path = Path.of(relative);
        if (!Files.exists(path) && relative.startsWith("app/")) path = Path.of(relative.substring(4));
        if (!Files.exists(path)) path = c6Path(relative);
        return Files.readString(path, StandardCharsets.UTF_8);
    }
}
