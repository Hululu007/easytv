package com.fongmi.android.tv.playstate;

/**
 * 播放器「在播什么、播到哪」的窄视图（ADR-0078）。
 *
 * <p>对全部 29 个 {@code PlayerManager} 调用方做集合覆盖（每文件「全部方法面」取并集、
 * 筛「并集 ≤8 方法」、枚举任意 1–6 文件组合）后，这 8 个方法是能覆盖 5 个文件的那组。
 *
 * <p><b>全部返回基本类型，不 import 任何 {@code player} 包类型。</b>这是硬约束：
 * 一旦 import，就会与既有的 {@code player → playstate} 构成新双向对，
 * 把 {@code bidirectional_pairs} 从 13 顶到 14。
 *
 * <p>同 {@code bean.HistoryView}：{@code PlayerManager} 实现本接口，
 * 把字段/参数声明类型从具体类放宽成它，对既有调用方无感。
 */
public interface PlaybackStateView {
    boolean isReleased();
    boolean isPlaying();
    /** 取值同 {@code androidx.media3.common.Player.STATE_*}。 */
    int getPlaybackState();
    String getKey();
    long getPosition();
    long getDuration();
    float getSpeed();
    void seekTo(long positionMs);
}
