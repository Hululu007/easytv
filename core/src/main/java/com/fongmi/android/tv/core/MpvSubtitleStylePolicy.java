package com.fongmi.android.tv.core;

/**
 * mpv 字幕样式的固定覆写值（ADR-0077 从 {@code mpvconf} 下沉）。
 * 零依赖单常量，两个消费者分属不同顶层包，放 :core 让两边都能引到。
 */
public final class MpvSubtitleStylePolicy {
    public static final String ASS_OVERRIDE = "scale";
}
