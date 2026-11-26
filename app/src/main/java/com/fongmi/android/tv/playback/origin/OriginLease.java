package com.fongmi.android.tv.playback.origin;

/**
 * 当前 Origin 播放租约的持有者（批次 C.2 剪环）。
 *
 * <p><b>为什么这个类存在。</b>{@code playback ↔ service} 是一对 1/1 的双向依赖。其中
 * {@code playback → service} 这一条是 {@link OriginHistoryPlayback} 直接摸
 * {@code PlaybackService.originLease()/holdOriginLease()/releaseOriginLease()} ——
 * 播放领域为了读写"当前租约是哪个客户端"而去调 Service 的静态成员，方向反了。
 *
 * <p><b>剪法</b>：把租约这份<b>共享状态</b>放到 {@code playback.origin} 自己的包里。
 * 这样调用关系变成：
 * <ul>
 *   <li>{@code playback.origin} 内部读写 {@link #current()} —— 包内，零依赖；</li>
 *   <li>{@code service.PlaybackService} 反过来引用本类 —— 本来就存在
 *       {@code service → playback} 边，且服务向下读领域状态是合法方向。</li>
 * </ul>
 * 于是 {@code playback → service} 消失，环断开，而 {@code service → playback} 保留。
 *
 * <p><b>为什么只搬状态、不搬整个租约逻辑。</b>租约的建立还牵动 {@code PlaybackService}
 * 的实例字段（{@code keepAlive}、{@code player}、进度 ticker），那部分属于服务的生命周期，
 * 硬搬会把 {@code PlaybackService} 的内部协调逻辑撕成两半。本类只承载"当前是哪个
 * {@link OriginSessionClient}"这一个变量及其所有权转移规则，其它仍留在服务里。
 *
 * <p><b>并发</b>：与原先完全一致 —— 原字段是 {@code private static volatile}，这里保持
 * {@code volatile}，读写语义不变（多线程可见性相同）。
 */
public final class OriginLease {

    private static volatile OriginSessionClient current;

    private OriginLease() {
    }

    /** 当前租约客户端；无租约时为 {@code null}。 */
    public static OriginSessionClient current() {
        return current;
    }

    /**
     * 接管租约。
     *
     * <p>与原来的 {@code holdOriginLease(client)} 语义一致：换客户端时先把旧租约释放
     * （由调用方负责关闭旧客户端），再记录新客户端。
     */
    public static void hold(OriginSessionClient client) {
        if (current != null && current != client) {
            OriginSessionClient previous = current;
            current = null;
            try {
                previous.close();
            } catch (Throwable ignored) {
                // 与 PlaybackService.releaseOriginLease() 的既有行为一致：关闭失败不抛出。
            }
        }
        current = client;
    }

    /** 清空租约并返回被释放的客户端，由调用方决定是否关闭以及如何收尾。 */
    public static OriginSessionClient clear() {
        OriginSessionClient client = current;
        current = null;
        return client;
    }
}
