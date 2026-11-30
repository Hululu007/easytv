package com.fongmi.android.tv.player.extractor;

import android.net.Uri;
import android.os.SystemClock;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.core.UiNavigationHooks;
import com.fongmi.android.tv.player.Source;
import com.fongmi.android.tv.utils.UrlUtil;

public class Push implements Source.Extractor {

    @Override
    public boolean match(Uri uri) {
        return "push".equals(UrlUtil.scheme(uri));
    }

    @Override
    public String fetch(String url) throws Exception {
        // 经 :core 的导航契约打开播放页，避免 player 直接 import ui.activity.VideoActivity
        // （`player ↔ ui` 双向依赖的断开点之一，见 ADR-0029）。
        if (App.activity() != null) UiNavigationHooks.openPlayback(App.activity(), url.substring(7));
        SystemClock.sleep(500);
        return "";
    }

    @Override
    public void stop() {
    }

    @Override
    public void exit() {
    }
}
