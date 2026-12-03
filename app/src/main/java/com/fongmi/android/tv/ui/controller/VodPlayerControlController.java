package com.fongmi.android.tv.ui.controller;


import com.fongmi.android.tv.playstate.PlaybackControl;
import com.fongmi.android.tv.setting.DanmakuSetting;

public class VodPlayerControlController {

    private final Host host;

    public VodPlayerControlController(Host host) {
        this.host = host;
    }

    private PlaybackControl player() {
        return host.player();
    }

    private boolean hasPlayer() {
        return player() != null && !player().isEmpty();
    }

    public boolean hasDanmakuControl() {
        return player() != null && (DanmakuSetting.isLoad() || player().haveDanmaku());
    }

    public void applyDanmakuSetting() {
        if (player() != null) player().setDanmakuEnabled(DanmakuSetting.isShow());
        updateDanmakuState();
    }

    public void disableDanmaku() {
        if (player() != null) player().setDanmakuEnabled(false);
    }

    public void updateDanmakuState() {
        host.onDanmakuStateChanged(DanmakuSetting.isShow());
    }

    public void onDanmakuButton() {
        if (player() == null) return;
        if (!player().haveDanmaku()) {
            host.showDanmakuDialog();
            return;
        }
        DanmakuSetting.putShow(!DanmakuSetting.isShow());
        applyDanmakuSetting();
    }

    public boolean showPlayerInfo() {
        if (!hasPlayer()) return false;
        host.showPlayerInfoDialog();
        return true;
    }

    public interface Host {

        PlaybackControl player();

        void showDanmakuDialog();

        void showPlayerInfoDialog();

        void onDanmakuStateChanged(boolean show);
    }
}
