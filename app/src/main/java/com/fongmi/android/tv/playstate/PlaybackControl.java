package com.fongmi.android.tv.playstate;

/** 播放控制弹层（TV/手机）与弹幕控制所需的能力（ADR-0060）：6 个方法，3 个调用点。 */
public interface PlaybackControl {

    boolean isEmpty();

    boolean isReleased();

    boolean haveDanmaku();

    void setDanmakuEnabled(boolean enabled);

    String setSpeed(float speed);

    float getSpeed();
}
