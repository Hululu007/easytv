package com.fongmi.android.tv.ui.base.tv;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.server.process.ApkUrlPush;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.theme.ThemeController;
import com.fongmi.android.tv.ui.base.BaseActivityCore;
import com.fongmi.android.tv.ui.custom.CustomWallView;
import com.fongmi.android.tv.ui.helper.TouchOptimizationHelper;
import com.fongmi.android.tv.utils.Util;

import me.jessyan.autosize.AutoSizeConfig;
import me.jessyan.autosize.AutoSizeCompat;

/**
 * 电视形态的 {@code BaseActivity}：autosize 密度缩放、全屏沉浸、整窗内容绑定、
 * Fragment 生命周期回调与 RecyclerView 更新节流。共享骨架见 {@link BaseActivityCore}。
 */
public abstract class BaseActivity extends BaseActivityCore {

    private static final int DESIGN_WIDTH_IN_DP = 960;
    private static final int DESIGN_HEIGHT_IN_DP = 540;

    @Override
    protected Context wrapBaseContext(Context newBase) {
        return Setting.wrapLanguage(newBase);
    }

    @Override
    protected void afterSetContentView(View content) {
        registerFragmentLifecycleCallbacks();
    }

    @Override
    protected void onContentSet(View content) {
        if (customWall()) addCustomWall();
        TouchOptimizationHelper.sync(getWindow().getDecorView());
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
    protected void bindThemeAfterContent(View content) {
        bindFullWindowContent();
        ThemeController.bindTheme(content);
    }

    @Override
    protected void beforeInitEvent() {
        Util.hideSystemUI(this);
    }

    @Override
    protected boolean refreshesOn(RefreshEvent event) {
        return event.getType() == RefreshEvent.Type.LANGUAGE
                || event.getType() == RefreshEvent.Type.UI_SCALE
                || event.getType() == RefreshEvent.Type.THEME;
    }

    @Override
    public Resources getResources() {
        return hackResources(super.getResources());
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        Util.hideSystemUI(this);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) Util.hideSystemUI(this);
    }

    @Override
    protected void onResumeExtra() {
        TouchOptimizationHelper.sync(getWindow().getDecorView());
        ApkUrlPush.get().resume(this);
    }

    public void notifyItemChanged(RecyclerView view, RecyclerView.Adapter<?> adapter) {
        postRecyclerUpdate(view, adapter::notifyDataSetChanged);
    }

    public void notifyItemsChanged(RecyclerView view, RecyclerView.Adapter<?> adapter, int... positions) {
        postRecyclerUpdate(view, () -> {
            for (int i = 0; i < positions.length; i++) {
                int position = positions[i];
                if (position < 0 || position >= adapter.getItemCount()) continue;
                boolean duplicate = false;
                for (int j = 0; j < i; j++) if (positions[j] == position) duplicate = true;
                if (!duplicate) adapter.notifyItemChanged(position);
            }
        });
    }

    private void postRecyclerUpdate(RecyclerView view, Runnable update) {
        view.post(new Runnable() {
            @Override
            public void run() {
                if (view.isComputingLayout()) {
                    view.postOnAnimation(this);
                    return;
                }
                update.run();
            }
        });
    }

    /**
     * 让电视端内容区等于整块窗口，避免底部出现整条黑带。
     *
     * <p>背景（实测）：模拟器 5554 的屏幕带底部 overscan 90px，系统会把这条内边距下发给窗口；
     * AppCompat 的 decor 里有两层都会各自应用一次 fitsSystemWindows 内边距，于是内容区被扣掉
     * 2×90=180px。这里在 DecorView 上装一个「只消费、不加内边距」的监听器。
     */
    private void bindFullWindowContent() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        ViewCompat.setOnApplyWindowInsetsListener(getWindow().getDecorView(), (view, insets) -> WindowInsetsCompat.CONSUMED);
        View decorContent = findViewById(android.R.id.content);
        if (decorContent != null) decorContent.setFitsSystemWindows(false);
    }

    private Resources hackResources(Resources resources) {
        try {
            applyUiScale();
            AutoSizeCompat.autoConvertDensityOfGlobal(resources);
            return resources;
        } catch (Exception ignored) {
            return resources;
        }
    }

    private void applyUiScale() {
        AutoSizeConfig config = AutoSizeConfig.getInstance();
        float factor = Setting.getUiScaleFactor(Setting.getUiScale());
        config.setDesignWidthInDp(Math.round(DESIGN_WIDTH_IN_DP / factor));
        config.setDesignHeightInDp(Math.round(DESIGN_HEIGHT_IN_DP / factor));
    }

    private void registerFragmentLifecycleCallbacks() {
        getSupportFragmentManager().registerFragmentLifecycleCallbacks(new FragmentManager.FragmentLifecycleCallbacks() {
            @Override
            public void onFragmentViewCreated(@NonNull FragmentManager fragmentManager, @NonNull Fragment fragment, @NonNull View view, Bundle savedInstanceState) {
                TouchOptimizationHelper.sync(view);
            }

            @Override
            public void onFragmentStarted(@NonNull FragmentManager fragmentManager, @NonNull Fragment fragment) {
                if (!(fragment instanceof DialogFragment dialog) || dialog.getDialog() == null) return;
                Window window = dialog.getDialog().getWindow();
                if (window == null) return;
                window.getDecorView().post(() -> TouchOptimizationHelper.sync(window.getDecorView()));
            }
        }, true);
    }
}
