package com.fongmi.android.tv.ui.base.phone;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;

import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.view.DisplayCutout;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;

import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.theme.ThemeController;
import com.fongmi.android.tv.ui.audio.AudioMiniPlayer;
import com.fongmi.android.tv.ui.base.BaseActivityCore;
import com.fongmi.android.tv.ui.custom.CustomWallView;
import com.fongmi.android.tv.utils.ResUtil;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.DynamicColorsOptions;

/**
 * 触屏形态的 {@code BaseActivity}：edge-to-edge、动态取色、display 包装、悬浮音频播放器、
 * 壁纸与切口避让。共享骨架见 {@link BaseActivityCore}。
 */
public abstract class BaseActivity extends BaseActivityCore {

    private AudioMiniPlayer audioMiniPlayer;

    @Override
    protected Context wrapBaseContext(Context newBase) {
        return Setting.wrapDisplay(newBase);
    }

    @Override
    protected void beforeSuperOnCreate() {
        enableEdgeToEdge();
        enableDynamicColor();
    }

    @Override
    protected void bindThemeAfterContent(View content) {
        ThemeController.bindTheme(content);
    }

    @Override
    protected void afterSetContentView(View content) {
        audioMiniPlayer = new AudioMiniPlayer(this);
    }

    @Override
    protected void onContentSet(View content) {
        if (customWall()) addCustomWall();
    }

    private void addCustomWall() {
        ((ViewGroup) findViewById(android.R.id.content)).addView(new CustomWallView(this, null).setMotionEnabled(customWallMotion()), 0, new ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT));
    }

    protected boolean customWall() {
        return true;
    }

    protected boolean customWallMotion() {
        return true;
    }

    @Override
    protected void setPadding(ViewGroup layout) {
        setPadding(layout, false);
    }

    protected void setPadding(ViewGroup layout, boolean leftOnly) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return;
        DisplayCutout cutout = ResUtil.getDisplay(this).getCutout();
        if (cutout == null) return;
        int left = cutout.getSafeInsetLeft();
        int right = leftOnly ? 0 : cutout.getSafeInsetRight();
        layout.setPadding(left, 0, right, 0);
    }

    @Override
    protected void noPadding(ViewGroup layout) {
        layout.setPadding(0, 0, 0, 0);
    }

    private void enableEdgeToEdge() {
        EdgeToEdge.enable(this, SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            getWindow().setStatusBarContrastEnforced(false);
            getWindow().setNavigationBarContrastEnforced(false);
        }
    }

    private void enableDynamicColor() {
        int color = Setting.getDynamicColor();
        if (color != 0) DynamicColors.applyToActivityIfAvailable(this, new DynamicColorsOptions.Builder().setContentBasedSource(color).build());
    }

    @Override
    protected void onResumeExtra() {
        if (audioMiniPlayer != null) audioMiniPlayer.onResume();
    }

    @Override
    protected void onPauseExtra() {
        if (audioMiniPlayer != null) audioMiniPlayer.onPause();
    }

    @Override
    protected void onDestroyExtra() {
        if (audioMiniPlayer != null) audioMiniPlayer.onDestroy();
    }
}
