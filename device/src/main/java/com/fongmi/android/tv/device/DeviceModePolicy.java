package com.fongmi.android.tv.device;

import android.content.Context;

/**
 * 设备形态策略：把「当前是 TV 还是触屏」以及由此派生的交互范式收敛到一个抽象后面。
 *
 * <p>存在意义：迁移期把散落的 {@code Util.isLeanback()} 调用点改为依赖本接口，
 * 从而在单包化（TV/触屏合包）之后可以按运行时信息判定，而不是按编译期 flavor 常量。
 */
public interface DeviceModePolicy {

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
