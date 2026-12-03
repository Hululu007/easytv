package com.fongmi.android.tv.medialut;

import androidx.annotation.Nullable;

/** LUT 面板所需的播放器能力（ADR-0056）：4 个方法，3 个真实调用点。 */
public interface LutPlayer {

    String getLutUnavailableReason();

    boolean selectLut(@Nullable LutPreset preset, boolean preview);

    void applyLut(boolean notify);

    void applyLutPreview(boolean notify);
}
