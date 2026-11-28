package com.fongmi.android.tv.device;

import android.app.UiModeManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;

import com.fongmi.android.tv.core.AppContext;

/**
 * 单包化（4.6-c）后使用：按运行期系统能力判定设备形态，而不是编译期 flavor 常量。
 *
 * <p>判定依据固定为 ADR-0003 的三维谓词，其中 {@link #resolve(Context)} 是全仓唯一读
 * 系统能力的地方：
 * <ul>
 *   <li><b>形态</b>：{@code FEATURE_LEANBACK} 或 {@code UI_MODE_TYPE_TELEVISION} 任一为真 → {@link DeviceMode#TV}；</li>
 *   <li><b>尺寸</b>：其余设备按 {@code smallestScreenWidthDp >= 600} 分 {@link DeviceMode#TABLET} / {@link DeviceMode#PHONE}；</li>
 *   <li><b>朝向</b>：<b>不参与</b>判定。手机横屏看视频是常态，按朝向判定会把触屏用户推进
 *       遥控器焦点体系（{@code VerticalGridView} 默认不响应触摸滚动）。</li>
 * </ul>
 *
 * <p>结果在首次成功解析后缓存：{@link DeviceMode} 在进程生命周期内不会改变，而
 * {@code PackageManager}/{@code UiModeManager} 查询都是 IPC，本方法位于布局初始化热路径上。
 * 上下文尚未就绪时<b>不缓存</b>，让下一次调用重试——否则一次过早的查询会把形态永久钉死为 PHONE。
 */
public final class RuntimeDeviceModePolicy implements DeviceModePolicy {

    /** 平板/大屏阈值：与 {@code isWideScreen} 共用同一个数，避免两套口径。 */
    private static final int WIDE_SCREEN_DP = 600;

    private volatile DeviceMode resolved;

    @Override
    public DeviceMode mode() {
        DeviceMode cached = resolved;
        if (cached != null) return cached;
        Context context = AppContext.current().context();
        if (context == null) return DeviceMode.PHONE;
        return resolved = resolve(context);
    }

    /** 解析设备形态。{@code null} 上下文回落到 {@link DeviceMode#PHONE}，调用方不要据此缓存。 */
    static DeviceMode resolve(Context context) {
        if (context == null) return DeviceMode.PHONE;
        UiModeManager uiMode = context.getSystemService(UiModeManager.class);
        boolean tvUiMode = uiMode != null
                && uiMode.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;
        boolean leanback = context.getPackageManager()
                .hasSystemFeature(PackageManager.FEATURE_LEANBACK);
        int swdp = context.getResources().getConfiguration().smallestScreenWidthDp;
        return resolve(tvUiMode, leanback, swdp);
    }

    /**
     * 判定谓词本体：纯函数，不碰 Android。
     *
     * <p>单独拆出来是为了让 ADR-0003 的每条边界都能被穷举验证——{@code PackageManager} 的
     * Robolectric 影子在 compileSdk 37 下无法编译（其 {@code ShadowPackageManager} 仍引用
     * 已移除的 {@code android.hardware.fingerprint.FingerprintManager}），直接读系统能力
     * 的那一半只能靠 {@code UiModeManager} 覆盖。
     *
     * <p>{@code orientation} 刻意不在参数里：朝向不参与形态判定。
     */
    static DeviceMode resolve(boolean tvUiMode, boolean leanback, int smallestScreenWidthDp) {
        if (tvUiMode || leanback) return DeviceMode.TV;
        return smallestScreenWidthDp >= WIDE_SCREEN_DP ? DeviceMode.TABLET : DeviceMode.PHONE;
    }

    @Override
    public boolean wantsFocusNavigation() {
        return isTv();
    }

    @Override
    public boolean wantsTouchScroll() {
        return !isTv();
    }

    @Override
    public boolean isWideScreen(Context context) {
        return context != null
                && context.getResources().getConfiguration().smallestScreenWidthDp >= WIDE_SCREEN_DP;
    }
}
