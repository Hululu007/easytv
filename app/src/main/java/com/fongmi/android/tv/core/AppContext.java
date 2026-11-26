package com.fongmi.android.tv.core;

import android.content.Context;

/**
 * 应用级上下文的访问契约（批次 2.2，主方案 §2.8）。
 *
 * <p><b>存在的理由。</b>现在有 93 个文件通过静态的 {@code App.get()} 抓取 Application 单例，
 * 其中相当一部分在<b>下层包</b>（{@code bean}/{@code api}/{@code utils}/{@code player}）。
 * 静态可达让分层失效：只要 {@code :core:model} 里有一行 {@code App.get()}，该模块就必须
 * 依赖持有 {@code App} 的上层，而 {@code App} 又拖进 40+ 个第三方库 —— 抽一个 POJO 模块
 * 会拉进半个 APK（§2.8 第 1 条）。
 *
 * <p><b>本接口能做什么、不能做什么。</b>它只暴露「拿到一个可用的 {@link Context}」这一件事。
 * 它<b>不是</b> {@code App} 的替代品：{@code App} 上的业务方法（{@code startActivity}、
 * {@code gson()} 等）不该经由这里泄漏到下层。下层需要的是 Context，不是 Application 全部能力。
 *
 * <p><b>过渡期用法。</b>{@link #current()} 与 {@code SettingSource.current()}、
 * {@code DeviceModePolicy.current()} 同一性质：都是 ADR-0006（禁止静态服务定位器）的
 * 临时例外。2.2 期间下层包无法一次性改为构造注入，故保留此入口；各包注入完成后删除。
 *
 * <p><b>与 {@code App.get()} 的关系。</b>实现委托给 {@code App}，所以迁移是行为等价的：
 * 同一个 Context 对象，只是拿到了依赖边。{@code App.get()} 本身保持公开（规则：不改
 * {@code App} 的公开 API，留到阶段 4 再删）。
 */
public interface AppContext {

    /** 应用级 {@link Context}。永远非 null，且生命周期与进程相同。 */
    Context context();

    /**
     * 过渡期取用入口。
     *
     * <p>ADR-0006 的临时例外，与 {@code SettingSource.current()} 同性质。
     */
    static AppContext current() {
        return Holder.CONTEXT;
    }

    /** 延迟初始化：类加载时不触碰 {@code App} 实例。 */
    final class Holder {
        private static final AppContext CONTEXT = new ApplicationAppContext();

        private Holder() {
        }
    }
}

/**
 * {@link AppContext} 的生产实现：委托给 {@link com.fongmi.android.tv.App} 单例。
 *
 * <p>一行逻辑都不加是刻意的 —— 批次 2.2 是"把依赖边抽出来"，不是"换一个上下文实现"。
 * 如果这里开始做缓存、包装或兜底，行为就可能与原 {@code App.get()} 不同，
 * 而这类差异不会让任何测试变红（方案 §2.8 描述的正是这种静默漂移）。
 *
 * <p>阶段 4 单包化后 {@code App} 单例本身会被替换/移除，届时只需换掉本类。
 */
final class ApplicationAppContext implements AppContext {

    @Override
    public android.content.Context context() {
        return com.fongmi.android.tv.App.get();
    }
}
