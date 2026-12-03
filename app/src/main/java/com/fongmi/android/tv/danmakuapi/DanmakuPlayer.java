package com.fongmi.android.tv.danmakuapi;

import androidx.media3.common.MediaMetadata;
import androidx.media3.ui.danmaku.DanmakuConfig;

import com.fongmi.android.tv.bean.Danmaku;

import java.util.List;

/** 弹幕对话框所需的播放器能力（ADR-0056）：6 个方法，5 个真实调用点。 */
public interface DanmakuPlayer {

    List<Danmaku> getDanmakus();

    MediaMetadata getMetadata();

    void setDanmaku(Danmaku item);

    void setDanmakuEnabled(boolean enabled);

    void setDanmakuConfig(DanmakuConfig config);

    void pause();

    /** 标题/作者取值：原先 5 处重复的「player 为空或元数据为空则取空串」。 */
    default String metadataText(boolean artist) {
        MediaMetadata metadata = getMetadata();
        if (metadata == null) return "";
        CharSequence value = artist ? metadata.artist : metadata.title;
        return value == null ? "" : value.toString();
    }

    /** 当前选中弹幕的 URL；无选中返回空串。原先两处重复的遍历。 */
    default String selectedDanmakuUrl() {
        List<Danmaku> items = getDanmakus();
        if (items == null) return "";
        for (Danmaku item : items) if (item != null && item.isSelected()) return item.getUrl();
        return "";
    }
}
