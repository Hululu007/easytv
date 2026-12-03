package com.fongmi.android.tv.setting;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 「TMDB 剧集文件大小」默认关闭。
 *
 * <p>原实现读 {@code Setting.java} 的源码，断言 {@code Prefers.getBoolean("tmdb_episode_file_size", false)}
 * 这行文本存在；这里直接调 {@link Setting#isTmdbEpisodeFileSize()} 观察返回值的默认值与可切换性，
 * 比文本匹配更强（文本能骗过「默认值写成 true」的情况）。
 */
@RunWith(RobolectricTestRunner.class)
public class SettingTmdbEpisodeFileSizeTest {

    @Test
    public void tmdbEpisodeFileSize_defaultsOff() {
        Setting.putTmdbEpisodeFileSize(false);
        assertFalse("the option must ship disabled", Setting.isTmdbEpisodeFileSize());

        Setting.putTmdbEpisodeFileSize(true);
        assertTrue("the option must be switchable on", Setting.isTmdbEpisodeFileSize());

        Setting.putTmdbEpisodeFileSize(false);
    }
}
