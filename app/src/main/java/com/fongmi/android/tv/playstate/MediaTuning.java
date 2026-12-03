package com.fongmi.android.tv.playstate;

import androidx.media3.common.MediaEdition;

import java.util.List;

/** 字幕样式 / 标题 / 音画偏移三类面板所需的能力（ADR-0059）：8 个方法，3 个调用点。 */
public interface MediaTuning {

    boolean supportsSubtitleStyle();

    void setSubtitleStyle(float textSize, float position);

    List<MediaEdition> getCurrentMediaEditions();

    void setTitle(MediaEdition edition);

    long getAudioOffsetMs();

    void setAudioOffsetMs(long offsetMs);

    long getTextOffsetMs();

    void setTextOffsetMs(long offsetMs);
}
