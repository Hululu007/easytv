package com.fongmi.android.tv.ui.adapter;

import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.device.DeviceModePolicy;

/**
 * 剧集标题的唯一取用入口。
 *
 * <p>单包化（4.6-c6）把 EpisodeAdapter 拆成 tv/phone 两份后，两份的 getTitle 派生逻辑
 * 本身也已分叉（TV 版先看 Setting.getTmdbEpisodeShowScrapedName 再回落到原生标题，
 * mobile 版直接把 TMDB 剧集交给 getTmdbTitle）。这正是 ADR-0016 说的「同名不同实现」，
 * 所以这里只做运行期选择，不合并两份逻辑。
 */
public final class EpisodeTitles {

    private EpisodeTitles() {
    }

    public static String getTitle(Episode item) {
        return DeviceModePolicy.current().isTv()
                ? com.fongmi.android.tv.ui.adapter.tv.EpisodeAdapterTv.getTitle(item)
                : com.fongmi.android.tv.ui.adapter.phone.EpisodeAdapterPhone.getTitle(item);
    }
}
