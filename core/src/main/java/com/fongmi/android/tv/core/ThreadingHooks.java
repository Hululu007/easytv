package com.fongmi.android.tv.core;

import java.util.concurrent.Future;

/**
 * 下层（`update` / `player` 等）需要「在主线程跑一段」与「提交一个后台任务」时的唯一入口。
 *
 * <p><b>存在理由。</b>`update` 包里 6 处直接调 {@code App.post(...)}、2 处调
 * {@code utils.Task.submit(...)}，构成 `update → App` 与 `update → utils` 两条出边，
 * 是它无法独立成模块的直接原因（ADR-0031）。把这两件事收进本接口后，`update` 只依赖
 * `:core`。
 *
 * <p><b>与 ADR-0006 的关系。</b>同 {@link AppContext#current()} / {@code AppHooks}：
 * `App` 在启动时注册实现，下层调用；未注册时 {@link #post} 直接在当前线程执行、
 * {@link #submit} 返回 {@code null}——这保证单测与降级路径不需要真实主线程。
 */
public final class ThreadingHooks {

    /** 由 {@code App} 注册。 */
    public interface Impl {
        void post(Runnable runnable);

        Future<?> submit(Runnable task);
    }

    private static volatile Impl impl;

    private ThreadingHooks() {
    }

    public static void install(Impl value) {
        impl = value;
    }

    /**
     * 在主线程执行；未注册实现时同步执行——等价于「当前已经在线程上」，
     * 因此不会引入新的可见行为差异。
     */
    public static void post(Runnable runnable) {
        Impl value = impl;
        if (value == null) {
            runnable.run();
            return;
        }
        value.post(runnable);
    }

    /** 提交后台任务；未注册实现时返回 {@code null}，调用方不得假定非空。 */
    public static Future<?> submit(Runnable task) {
        Impl value = impl;
        return value == null ? null : value.submit(task);
    }
}
