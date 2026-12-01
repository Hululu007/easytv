package com.fongmi.android.tv.cache;

/**
 * 播放是否正在进行的观察点（批次 C.4 剪环）。
 *
 * <p><b>为什么这个类存在。</b>{@code cache ↔ service} 原是一对 2/1 的双向依赖：
 * <ul>
 *   <li>{@code cache → service}：缓存清理/调度有 4 处读 {@code PlaybackService.isRunning()}，
 *       用来在播放期间跳过清理；</li>
 *   <li>{@code service → cache}：{@code PlaybackService} 在播放结束时调
 *       {@code CacheScheduler.get().onPlaybackEnded()}。</li>
 * </ul>
 *
 * <p>这两条边都是真实需求，但方向可以从"cache 向上去问 service"翻成"service 向下告知 cache"。
 * 本类就是那个单向通知的落点：service 在 running 状态变化时写入，cache 侧只读。
 * 于是 {@code cache → service} 消失，{@code service → cache} 保留（本来就是合法方向）。
 *
 * <p><b>为什么只放一个布尔。</b>cache 侧需要的全部信息就是"现在能不能清理"。把
 * {@code PlaybackService} 的其它状态也搬过来会把服务的生命周期细节泄漏进缓存域，
 * 那不是剪环，是换了个地方耦合。
 *
 * <p><b>并发</b>：与原 {@code PlaybackService.running} 相同 —— {@code volatile}，
 * 写入在服务线程、读取在清理线程，语义不变。
 */
public final class PlaybackGate {

    private static volatile boolean running;

    private PlaybackGate() {
    }

    /** 当前是否有播放在进行。 */
    public static boolean isRunning() {
        return running;
    }

    /**
     * 由播放服务在起播/停播时调用。
     *
     * <p>必须是 public：写入方 {@code service.PlaybackService} 在另一个包。这是本类
     * 唯一的写入入口，它出现在 {@code service → cache} 这条合法方向上。
     */
    public static void setRunning(boolean value) {
        running = value;
    }
}
