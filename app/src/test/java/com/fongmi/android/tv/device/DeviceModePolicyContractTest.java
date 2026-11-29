package com.fongmi.android.tv.device;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;


import org.junit.Test;

/**
 * {@link DeviceModePolicy} 的契约测试：纯 JUnit，不依赖 Robolectric / Mockito，
 * 也不引用 {@code Util} / {@code App} 等带 Android 静态初始化的类。
 */
public class DeviceModePolicyContractTest {

    @Test
    public void currentReturnsStableSingleton() {
        DeviceModePolicy first = DeviceModePolicy.current();
        assertNotNull(first);
        assertSame(first, DeviceModePolicy.current());
    }

    @Test
    public void modeIsNeverNull() {
        assertNotNull(DeviceModePolicy.current().mode());
    }

    /**
     * c6 删掉 mode 维度后，判断依据只剩运行期谓词；这里守住「字符串名字」这个过渡 API
     * 与 {@link DeviceModePolicy#isTv()} 不会漂移——历史上 {@code BuildConfig.FLAVOR_mode}
     * 的取值正是 {@code "leanback"} / {@code "mobile"}。
     */
    @Test
    public void flavorNameStaysConsistentWithIsTv() {
        DeviceModePolicy policy = DeviceModePolicy.current();
        assertEquals(policy.isTv() ? "leanback" : "mobile", policy.flavorName());
    }

    @Test
    public void interactionParadigmsFollowDeviceMode() {
        DeviceModePolicy policy = DeviceModePolicy.current();
        assertEquals(policy.isTv(), policy.wantsFocusNavigation());
        assertEquals(!policy.isTv(), policy.wantsTouchScroll());
    }

    @Test
    public void isWideScreenToleratesNullContext() {
        assertFalse(DeviceModePolicy.current().isWideScreen(null));
    }

    @Test
    public void deviceModeFlagsAreMutuallyExclusiveAndComplete() {
        DeviceModePolicy policy = DeviceModePolicy.current();
        int truthy = 0;
        if (policy.isTv()) truthy++;
        if (policy.isPhone()) truthy++;
        if (policy.isTablet()) truthy++;
        assertEquals(1, truthy);
    }
}
