package com.fongmi.android.tv.ui.activity;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertTrue;

public class HomeSiteSwitchClearsTypesTest {

    @Test
    public void siteSwitchClearsOldTypeButtonsBeforeHomeReload() throws Exception {
        String home = read("app/src/main/java/com/fongmi/android/tv/ui/activity/HomeActivityTv.java");
        String config = read("app/src/main/java/com/fongmi/android/tv/api/config/VodConfig.java");

        int setSite = method(home, "public void setSite(Site item)");
        String setHomeCall = "VodConfig.get().setHome(item);";
        int setSiteEnd = home.indexOf(setHomeCall, setSite) + setHomeCall.length();
        int configSetHome = method(config, "public void setHome(Site site)");
        String configRefreshCall = "RefreshEvent.home();";
        int configSetHomeEnd = config.indexOf(configRefreshCall, configSetHome) + configRefreshCall.length();
        int refresh = method(home, "public void onRefreshEvent(RefreshEvent event)");
        int refreshEnd = home.indexOf("@Subscribe", refresh + 1);
        int getVideo = method(home, "private void getVideo(boolean forceNative)");
        int getVideoEnd = method(home, "private void showWebOverlay()");
        int syncCategory = method(home, "private void syncCategorySite()");
        int syncCategoryEnd = method(home, "private void clearCategoryContent()");
        int clear = method(home, "private void clearCategoryContent()");
        int clearEnd = method(home, "private void clearStaleSiteTypes()");
        int helper = method(home, "private void clearStaleSiteTypes()");
        int helperEnd = method(home, "private void updateToolbarVisibility(boolean visible)");

        assertTrue(setSite >= 0);
        assertTrue(setSiteEnd > setSite);
        assertTrue(home.substring(setSite, setSiteEnd).contains("VodConfig.get().setHome(item);"));
        assertTrue(configSetHome >= 0);
        assertTrue(configSetHomeEnd > configSetHome);
        assertTrue(config.substring(configSetHome, configSetHomeEnd).contains("RefreshEvent.home();"));
        assertTrue(refresh >= 0);
        assertTrue(refreshEnd > refresh);
        assertTrue(home.substring(refresh, refreshEnd).contains("getVideo();"));
        assertTrue(getVideo >= 0);
        assertTrue(getVideoEnd > getVideo);
        assertTrue(home.substring(getVideo, getVideoEnd).contains("syncCategorySite();"));
        assertTrue(syncCategory >= 0);
        assertTrue(syncCategoryEnd > syncCategory);
        assertTrue(home.substring(syncCategory, syncCategoryEnd).contains("if (TextUtils.equals(mCategorySiteKey, key)) return;"));
        assertTrue(home.substring(syncCategory, syncCategoryEnd).contains("clearCategoryContent();"));
        assertTrue(clear >= 0);
        assertTrue(clearEnd > clear);
        assertTrue(helper >= 0);
        assertTrue(helperEnd > helper);
        assertTrue(home.substring(helper, helperEnd).contains("mTypeAdapter.addAll(Collections.emptyList());"));
        assertTrue(home.substring(helper, helperEnd).contains("mPendingTypePosition = -1;"));
        assertTrue(home.substring(helper, helperEnd).contains("mBinding.typeRecycler.setVisibility(View.GONE);"));
    }

    private static int method(String source, String signature) {
        return source.indexOf(signature);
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
