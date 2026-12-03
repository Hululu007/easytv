package com.fongmi.android.tv.core;

/**
 * {@code bean} 层需要的「广播刷新」能力（ADR-0057）。
 *
 * <p><b>存在理由。</b>{@code bean ↔ event} 是一对双向依赖：
 * {@code bean → event} 3 条（{@code Backup} 2 条、{@code History} 1 条），
 * {@code event → bean} 4 条。断 4 条要动 {@code RefreshEvent}/{@code CastEvent}
 * 的签名（它们把 {@code Vod}/{@code History}/{@code Device} 当参数），
 * 断 3 条只需把这 4 个静态调用收进契约：
 *
 * <pre>
 * Backup:  RefreshEvent.keep() / .history() / .home() / ConfigEvent.common()
 * History: RefreshEvent::history   （方法引用，作为静态 Runnable）
 * </pre>
 *
 * <p>都是**单点发布**，没有返回值、没有回调——正是注册式反转最划算的形状。
 *
 * <p><b>与 {@link CacheHooks} 同一模式。</b>`App` 在启动时注册实现；未注册
 * （单测 / 降级）时全部为空操作。
 */
public final class RefreshHooks {

    public interface Impl {
        /** 保留用户数据后刷新首页。 */
        void keep();

        /** 观看记录变更。 */
        void history();

        /** 首页内容变更。 */
        void home();

        /** 通用配置变更。 */
        void configCommon();
    }

    private static volatile Impl impl;

    private RefreshHooks() {
    }

    public static void install(Impl value) {
        impl = value;
    }

    public static void keep() {
        Impl value = impl;
        if (value != null) value.keep();
    }

    public static void history() {
        Impl value = impl;
        if (value != null) value.history();
    }

    public static void home() {
        Impl value = impl;
        if (value != null) value.home();
    }

    public static void configCommon() {
        Impl value = impl;
        if (value != null) value.configCommon();
    }
}
