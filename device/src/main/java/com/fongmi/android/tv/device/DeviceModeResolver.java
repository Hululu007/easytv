package com.fongmi.android.tv.device;

import android.app.UiModeManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;

/**
 * 设备形态判定本体：全仓唯一读系统能力的地方（主方案 §4.8.2、ADR-0003）。
 *
 * <p>判定依据固定为 ADR-0003 的三维谓词：
 * <ul>
 *   <li><b>形态</b>：{@code FEATURE_LEANBACK} 或 {@code UI_MODE_TYPE_TELEVISION} 任一为真 → {@link DeviceMode#TV}；</li>
 *   <li><b>尺寸</b>：其余设备按 {@code smallestScreenWidthDp >= 600} 分 {@link DeviceMode#TABLET} / {@link DeviceMode#PHONE}；</li>
 *   <li><b>朝向</b>：<b>不参与</b>判定。手机横屏看视频是常态，按朝向判定会把触屏用户推进
 *       遥控器焦点体系（{@code VerticalGridView} 默认不响应触摸滚动）。</li>
 * </ul>
 *
 * <p>本类只做判定，不做缓存——缓存属于调用方（{@link RuntimeDeviceModePolicy}）。
 * 两个重载都是 public：它们是 ADR-0003 的判定契约本体，不是内部实现细节，
 * 谓词的那一半（布尔入参）刻意不碰 Android，以便穷举验证每一条边界。
 */
public final class DeviceModeResolver {

    /** 平板/大屏阈值：与 {@code isWideScreen} 共用同一个数，避免两套口径。 */
    public static final int WIDE_SCREEN_DP = 600;

    private DeviceModeResolver() {
    }

    /**
     * 从系统能力解析设备形态。
     *
     * <p>{@code null} 上下文回落到 {@link DeviceMode#PHONE}，调用方不要据此缓存。
     */
    public static DeviceMode resolve(Context context) {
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
    public static DeviceMode resolve(boolean tvUiMode, boolean leanback, int smallestScreenWidthDp) {
        if (tvUiMode || leanback) return DeviceMode.TV;
        return smallestScreenWidthDp >= WIDE_SCREEN_DP ? DeviceMode.TABLET : DeviceMode.PHONE;
    }

    /** {@code smallestScreenWidthDp >= 600}；与形态判定正交（TV 亦可能为 true）。 */
    public static boolean isWideScreen(Context context) {
        return context != null
                && context.getResources().getConfiguration().smallestScreenWidthDp >= WIDE_SCREEN_DP;
    }
}
