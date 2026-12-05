package com.fongmi.android.tv.device;

import android.app.UiModeManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;

/**
 * 设备形态策略：把「当前是 TV 还是触屏」以及由此派生的交互范式收敛到一个抽象后面；
 * 同时承载 ADR-0003 的判定本体（全仓唯一读系统能力的地方，主方案 §4.8.2）。
 *
 * <p>存在意义：迁移期把散落的 {@code Util.isLeanback()} 调用点改为依赖本接口，
 * 从而在单包化（TV/触屏合包）之后可以按运行时信息判定，而不是按编译期 flavor 常量。
 *
 * <p><b>判定依据</b>固定为 ADR-0003 的三维谓词：
 * <ul>
 *   <li><b>形态</b>：{@code FEATURE_LEANBACK} 或 {@code UI_MODE_TYPE_TELEVISION} 任一为真 → {@link DeviceMode#TV}；</li>
 *   <li><b>尺寸</b>：其余设备按 {@code smallestScreenWidthDp >= 600} 分 {@link DeviceMode#TABLET} / {@link DeviceMode#PHONE}；</li>
 *   <li><b>朝向</b>：<b>不参与</b>判定。手机横屏看视频是常态，按朝向判定会把触屏用户推进
 *       遥控器焦点体系（{@code VerticalGridView} 默认不响应触摸滚动）。</li>
 * </ul>
 *
 * <p><b>判定与缓存分离。</b>本接口的静态方法只做判定，不做缓存；缓存属于实现方
 * （{@link RuntimeDeviceModePolicy}）。谓词的那一半（布尔入参）刻意不碰 Android，
 * 以便穷举验证每一条边界。
 */
public interface DeviceModePolicy {

    /** 平板/大屏阈值：与 {@link #isWideScreen(Context)} 共用同一个数，避免两套口径。 */
    int WIDE_SCREEN_DP = 600;

    /**
     * 从系统能力解析设备形态。
     *
     * <p>{@code null} 上下文回落到 {@link DeviceMode#PHONE}，调用方不要据此缓存。
     */
    static DeviceMode resolve(Context context) {
        if (context == null) return DeviceMode.PHONE;
        UiModeManager uiMode = context.getSystemService(UiModeManager.class);
        boolean tvUiMode = uiMode != null
                && uiMode.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;
        PackageManager pm = context.getPackageManager();
        boolean leanback = pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK);
        // 无触摸能力是 Android 官方推荐的「非触屏设备」识别方式（电视/盒子普遍不声明
        // touchscreen；只有真正带触摸的形态才会声明 touchscreen 或 faketouch）。
        // 国内定制机顶盒常见缺陷：既没声明 FEATURE_LEANBACK、uiMode 也停在 TYPE_NORMAL
        // （CM311-1A YST 实测 characteristics=mbx,nosdcard、uiMode=0x11），只靠前两个信号
        // 会被误判成 PHONE。可穿戴单独排除，避免手表被算作 TV。
        boolean noTouch = !pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
                && !pm.hasSystemFeature(PackageManager.FEATURE_FAKETOUCH)
                && !pm.hasSystemFeature(PackageManager.FEATURE_WATCH);
        int swdp = context.getResources().getConfiguration().smallestScreenWidthDp;
        return resolve(tvUiMode, leanback, noTouch, swdp);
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
     *
     * <p>保留三参重载（等价于 {@code noTouch = false}）是为了让既有边界测试不因新增信号而重写；
     * 真实判定一律走 {@link #resolve(Context)} 的四参路径。
     */
    static DeviceMode resolve(boolean tvUiMode, boolean leanback, int smallestScreenWidthDp) {
        return resolve(tvUiMode, leanback, false, smallestScreenWidthDp);
    }

    /**
     * 四参判定本体。任一「电视信号」成立即 {@link DeviceMode#TV}：
     * {@code tvUiMode}（系统声明 TELEVISION）、{@code leanback}（声明 LEANBACK 特性）、
     * {@code noTouch}（无触摸能力，排除可穿戴——该排除已在 {@link #resolve(Context)} 完成）。
     */
    static DeviceMode resolve(boolean tvUiMode, boolean leanback, boolean noTouch, int smallestScreenWidthDp) {
        if (tvUiMode || leanback || noTouch) return DeviceMode.TV;
        return smallestScreenWidthDp >= WIDE_SCREEN_DP ? DeviceMode.TABLET : DeviceMode.PHONE;
    }

    /** {@code smallestScreenWidthDp >= 600}；与形态判定正交（TV 亦可能为 true）。 */
    static boolean isWideScreenContext(Context context) {
        return context != null
                && context.getResources().getConfiguration().smallestScreenWidthDp >= WIDE_SCREEN_DP;
    }

    DeviceMode mode();

    default boolean isTv() {
        return mode() == DeviceMode.TV;
    }

    default boolean isPhone() {
        return mode() == DeviceMode.PHONE;
    }

    default boolean isTablet() {
        return mode() == DeviceMode.TABLET;
    }

    /** true = TV 交互范式：D-pad / requestFocus / androidx.leanback 控件。 */
    boolean wantsFocusNavigation();

    /** true = 触屏交互范式：RecyclerView / NestedScrollView 滚动。 */
    boolean wantsTouchScroll();

    /** 窗口尺寸等级：smallestScreenWidthDp >= 600。与设备形态正交，TV 亦可能为 true。 */
    boolean isWideScreen(Context context);

    /**
     * 过渡期唯一取用入口。
     *
     * <p>这是 ADR-0006（禁止静态服务定位器）的临时例外：4.2–4.3 期间调用点无法一次性
     * 改为构造注入，故保留此入口；4.4 调用点全部注入后必须删除本方法。
     */
    static DeviceModePolicy current() {
        return Holder.POLICY;
    }

    /**
     * 延迟初始化持有者：类加载时只做一次实例化，接口静态方法则不触碰任何 Android 类。
     *
     * <p>4.6-c6 已删除 {@code mode} flavor 维度，所以这里固定走运行期判定；
     * 原先按 {@code -PdeviceMode=runtime|flavor} 二选一的分支连同 {@code FlavorDeviceModePolicy}
     * 一起删除了——编译期常量所代表的「本包是 TV 还是手机」这个概念已经不存在。
     */
    final class Holder {
        private static final DeviceModePolicy POLICY = new RuntimeDeviceModePolicy();

        private Holder() {
        }
    }

    /**
     * 供仍以「leanback」/「mobile」字符串做判断的历史调用点使用的名字。
     *
     * <p>删除 {@code BuildConfig.FLAVOR_mode} 后，这些调用点需要一个等价的运行期字符串：
     * TV → {@code "leanback"}，其余 → {@code "mobile"}，与原来两个 flavor 的取值逐字相同。
     *
     * @deprecated 新代码直接用 {@link #isTv()}；本方法只为迁移期保留字符串语义。
     */
    @Deprecated
    default String flavorName() {
        return isTv() ? "leanback" : "mobile";
    }
}
