package com.fongmi.android.tv.bean;

import com.google.common.net.HttpHeaders;

import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/**
 * 直播频道只允许**显式设置**的 UA 进请求头——不得回落到任何「默认直播 UA」，
 * 也不得借用全局 Setting 的 UA。
 *
 * <p>原实现读 {@code Channel.java} 的源码做文本断言；这里直接调
 * {@link Channel#getHeaders()} 观察产物，比文本匹配更强（文本能骗过「写了那行但
 * 实际走了别的分支」的情况）。
 */
public class ChannelUserAgentTest {

    @Test
    public void liveHeadersOnlyUseExplicitUserAgent() {
        Channel channel = new Channel();

        // 未设置 UA：请求头里不得出现 User-Agent。
        channel.setUa("");
        Map<String, String> empty = channel.getHeaders();
        assertFalse("an unset UA must not be replaced by any default",
                empty.containsKey(HttpHeaders.USER_AGENT));

        // 显式设置 UA：必须原样进请求头。
        channel.setUa("WebHTV-Test-UA/1.0");
        Map<String, String> headers = channel.getHeaders();
        assertEquals("an explicit UA must reach the request headers verbatim",
                "WebHTV-Test-UA/1.0", headers.get(HttpHeaders.USER_AGENT));
    }
}
