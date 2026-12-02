package com.fongmi.android.tv.core.player;

import androidx.annotation.Nullable;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;

/**
 * {@code ui} 层访问播放器所需的最小接口面（ADR-0047）。
 *
 * <p><b>存在理由。</b>{@code ui → player} 有 47 个文件、308 条边，是耦合收敛的头号目标。
 * 其中 30 个文件 import 的是 {@code PlayerManager}——但 {@code PlayerManager} 有
 * 173 个 public 方法，{@code ui} 实际只用了约 55 个。把「ui 用到的那部分」收敛成
 * 本接口后，{@code ui} 只依赖 {@code :core}，不再 import {@code player} 的具体类。
 *
 * <p><b>为什么只覆盖这个子集。</b>接口方法签名不能引用 {@code bean.Danmaku} /
 * {@code bean.Sub} / {@code bean.Result} / {@code PlayerEngine.VideoPlaybackDetails}
 * ——它们自身依赖 {@code App} 或 {@code player.engine}，下沉到 {@code :core} 会造循环。
 * 因此凡是签名里出现这些类型的方法，**不在本接口内**；
 * 那些调用点保留 {@code PlayerManager} 依赖，计入剩余的耦合。
 * 这个取舍是显式的：接口覆盖「能覆盖的」，剩下的记账而非假装消失。
 *
 * <p><b>返回类型全部是标准接口。</b>{@code Player} / {@code MediaMetadata} /
 * {@code Format} / {@code Tracks} / {@code MediaItem} 都来自
 * {@code androidx.media3.common}，{@code PlayerManager.getPlayer()} 本来就返回
 * {@code androidx.media3.common.Player}（不是 ExoPlayer 或 MPVLib），所以实现方
 * 不需要任何转换。
 *
 * <p><b>引擎判定为何保留。</b>{@code isExo()} / {@code isMpv()} / {@code isIjk()} /
 * {@code isNativePlayer()} / {@code getPlayerType()} 把具体引擎暴露给 ui，是真实的
 * 抽象泄漏。但它们目前是 ui 分支选择的唯一依据（15 处 isExo），贸然改成能力查询
 * 会改变 UI 行为。**本轮保留它们**，作为后续「能力查询化」的独立任务——
 * 记在这里而不是假装已经解决。
 */
public interface PlayerHandle {

    // ---------------------------------------------------------------- 生命周期
    boolean isReleased();

    boolean isEmpty();

    // ---------------------------------------------------------------- 播放控制
    void play();

    void pause();

    void stop();

    void seekTo(long time);

    void reset();

    void setRepeatOne(boolean repeat);

    /**
     * 设置播放速度。
     *
     * @return 实际生效的倍速描述文本（可能因引擎限制而与入参不同）
     */
    String setSpeed(float speed);

    // ---------------------------------------------------------------- 状态查询
    boolean isPlaying();

    boolean isLoading();

    int getPlaybackState();

    long getPosition();

    long getDuration();

    int getBufferedPercentage();

    float getSpeed();

    // ---------------------------------------------------------------- 内容标识
    @Nullable
    String getKey();

    @Nullable
    String getUrl();

    @Nullable
    String getPlaybackTraceId();

    @Nullable
    String getPlayerText();

    String getSizeText();

    boolean isPortrait();

    boolean isLive();

    boolean isVod();

    // ---------------------------------------------------------------- 媒体信息
    @Nullable
    MediaMetadata getMetadata();

    @Nullable
    Format getVideoFormat();

    @Nullable
    Tracks getCurrentTracks();

    @Nullable
    MediaItem getCurrentMediaItem();

    /**
     * 底层的 Media3 播放器。
     *
     * <p>返回 {@code androidx.media3.common.Player} 而不是具体引擎类型——
     * 这是接口化成立的前提（PlayerManager.getPlayer 本来就是这个类型）。
     */
    @Nullable
    Player getPlayer();

    // ---------------------------------------------------------------- 轨道
    boolean haveTrack(int type);

    void setSubtitleStyle(float textSize, float position);

    boolean isSecondarySubtitleSelected(Format format);

    // ---------------------------------------------------------------- 诊断
    boolean isHardDecode();

    long getDroppedFrames();

    int getRebufferCount();

    long getRebufferTotalMs();

    void setGpuLoadDiagnosticsEnabled(boolean enabled);

    /** @return 形如 {@code "exo"} / {@code "mpv"} / {@code "ijk"} 的引擎标识。 */
    int getPlayerType();

    // 引擎判定 —— 已知的抽象泄漏，本轮保留（见类注释）
    boolean isExo();

    boolean isMpv();

    boolean isIjk();

    boolean isNativePlayer();

    // ---------------------------------------------------------------- LUT
    @Nullable
    String getLutUnavailableReason();
}
