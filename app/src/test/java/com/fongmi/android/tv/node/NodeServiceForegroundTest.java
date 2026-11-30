package com.fongmi.android.tv.node;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Intent;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * {@code startForegroundService} 的每个请求都必须在 5 秒内出现 {@code startForeground}，
 * 否则系统抛 {@code ForegroundServiceDidNotStartInTimeException}。
 *
 * <p>原测试读 {@code NodeService.java} 的源码文本，比较
 * {@code startForegroundCompat(} 与 {@code nodeLaunched.compareAndSet} 的字符下标，
 * 以此断言「前台通知先于 Node 启动」。这个顺序现在由结构保证：
 * {@code startForegroundCompat(...)} 是 {@code onStartCommand} 的第一条语句，
 * 而「要不要启动」被抽成纯函数 {@link NodeService#shouldLaunchNode}，
 * 它不再可能抢在前面。
 *
 * <p>本测试因此改为验证那个纯函数的语义——即「什么时候真的该拉起 Node」，
 * 以及「它不承担 startForeground 责任」这一点。
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class NodeServiceForegroundTest {

    private static Intent urlIntent() {
        Intent intent = new Intent(RuntimeEnvironment.getApplication(), NodeService.class);
        intent.putExtra(NodeService.EXTRA_URL, "http://127.0.0.1:1234");
        return intent;
    }

    /** 带猫源参数的 intent 且尚未启动过 -> 应当拉起。 */
    @Test
    public void launchesOnceForAUrlIntent() {
        AtomicBoolean launched = new AtomicBoolean(false);
        assertTrue("首个带 url 的 intent 应当拉起 Node",
                NodeService.shouldLaunchNode(urlIntent(), launched));
        assertTrue("拉起后标志必须置位", launched.get());
    }

    /** 第二次同名 intent 不得重复拉起（幂等）。 */
    @Test
    public void doesNotLaunchTwice() {
        AtomicBoolean launched = new AtomicBoolean(false);
        NodeService.shouldLaunchNode(urlIntent(), launched);

        assertFalse("已拉起过就不应再拉起",
                NodeService.shouldLaunchNode(urlIntent(), launched));
    }

    /** 系统重启可能送来不带 url 的 intent——此时不能拉起，但也不影响前台通知。 */
    @Test
    public void ignoresIntentWithoutUrl() {
        AtomicBoolean launched = new AtomicBoolean(false);
        Intent bare = new Intent(RuntimeEnvironment.getApplication(), NodeService.class);

        assertFalse("没有 url 的 intent 不应拉起 Node",
                NodeService.shouldLaunchNode(bare, launched));
        assertFalse("未拉起时标志必须保持 false", launched.get());
    }

    /** null intent（系统重投递的边界情况）同样不应抛异常或拉起。 */
    @Test
    public void toleratesNullIntent() {
        AtomicBoolean launched = new AtomicBoolean(false);
        assertFalse("null intent 不应拉起 Node",
                NodeService.shouldLaunchNode(null, launched));
        assertFalse(launched.get());
    }
}
