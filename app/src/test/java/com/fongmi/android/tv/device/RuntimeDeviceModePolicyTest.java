package com.fongmi.android.tv.device;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.UiModeManager;
import android.content.Context;
import android.content.res.Configuration;

import com.fongmi.android.tv.core.AppContext;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * {@link RuntimeDeviceModePolicy} 的判定契约（ADR-0003 三维谓词）。
 *
 * <p>这个实现只在 {@code -PdeviceMode=runtime} 下参与生产判定，所以测试直接驱动它，
 * 而不是走 {@link DeviceModePolicy#current()}——后者的实现类由构建开关决定，用它会得到
 * 「测的是 flavor 却以为在测 runtime」的假绿。
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class RuntimeDeviceModePolicyTest {

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        // mode() 经由 AppContext 取上下文；测试里显式安装，避免依赖 App 的启动时序。
        AppContext.install(context);
        setUiModeType(Configuration.UI_MODE_TYPE_NORMAL);
    }

    private void setUiModeType(int type) {
        UiModeManager manager = context.getSystemService(UiModeManager.class);
        // 不用 org.robolectric.Shadows.shadowOf：该类的签名里含 ShadowPackageManager，
        // 而后者仍引用 compileSdk 37 已移除的 FingerprintManager，会让整个测试源集编译失败。
        org.robolectric.shadows.ShadowUIModeManager shadow =
                org.robolectric.shadow.api.Shadow.extract(manager);
        shadow.setCurrentModeType(type);
    }

    // ------------------------------------------------ 谓词本体（穷举，不碰 Android 查询）

    @Test
    public void tvUiModeOrLeanbackGivesTv() {
        assertEquals(DeviceMode.TV, RuntimeDeviceModePolicy.resolve(true, false, 411));
        assertEquals(DeviceMode.TV, RuntimeDeviceModePolicy.resolve(false, true, 411));
        assertEquals(DeviceMode.TV, RuntimeDeviceModePolicy.resolve(true, true, 411));
        // TV 侧不看尺寸：720dp 的电视仍是 TV，不是 TABLET。
        assertEquals(DeviceMode.TV, RuntimeDeviceModePolicy.resolve(false, true, 1280));
    }

    /** 指令里点名的那条：没有 LEANBACK 特性时绝不能判成 TV。 */
    @Test
    public void withoutLeanbackFeatureItIsNeverTv() {
        assertFalse(RuntimeDeviceModePolicy.resolve(false, false, 411) == DeviceMode.TV);
        assertFalse(RuntimeDeviceModePolicy.resolve(false, false, 1280) == DeviceMode.TV);
    }

    @Test
    public void sizeSplitsTouchDevicesAt600dp() {
        assertEquals(DeviceMode.PHONE, RuntimeDeviceModePolicy.resolve(false, false, 599));
        assertEquals(DeviceMode.TABLET, RuntimeDeviceModePolicy.resolve(false, false, 600));
        assertEquals(DeviceMode.TABLET, RuntimeDeviceModePolicy.resolve(false, false, 800));
    }

    /**
     * ADR-0003 的核心反例：手机横屏。谓词里根本没有 orientation 参数，
     * 所以「宽 891dp 的手机」不可能被当成 TV——这条把该约束钉在签名上。
     */
    @Test
    public void widePhoneStaysPhoneNotTv() {
        assertEquals(DeviceMode.PHONE, RuntimeDeviceModePolicy.resolve(false, false, 411));
    }

    // ------------------------------------------------ 走真实系统查询的那条路径

    @Test
    @Config(qualifiers = "sw411dp-w411dp-h891dp")
    public void televisionUiModeAloneMakesItTv() {
        setUiModeType(Configuration.UI_MODE_TYPE_TELEVISION);
        assertEquals(DeviceMode.TV, RuntimeDeviceModePolicy.resolve(context));
    }

    @Test
    @Config(qualifiers = "sw411dp-w411dp-h891dp")
    public void narrowTouchDeviceIsPhone() {
        assertEquals(DeviceMode.PHONE, RuntimeDeviceModePolicy.resolve(context));
    }

    @Test
    @Config(qualifiers = "sw800dp-w800dp-h1280dp")
    public void wideTouchDeviceIsTablet() {
        assertEquals(DeviceMode.TABLET, RuntimeDeviceModePolicy.resolve(context));
    }

    // ---------------------------------------------------------------- 契约

    @Test
    @Config(qualifiers = "sw720dp-w1280dp-h720dp")
    public void modeIsStableAcrossCalls() {
        setUiModeType(Configuration.UI_MODE_TYPE_TELEVISION);
        RuntimeDeviceModePolicy policy = new RuntimeDeviceModePolicy();
        DeviceMode first = policy.mode();
        assertEquals(DeviceMode.TV, first);
        assertSame("同一实例的 mode() 必须稳定", first, policy.mode());
    }

    @Test
    @Config(qualifiers = "sw720dp-w1280dp-h720dp")
    public void focusNavigationFollowsIsTv() {
        setUiModeType(Configuration.UI_MODE_TYPE_TELEVISION);
        RuntimeDeviceModePolicy policy = new RuntimeDeviceModePolicy();
        assertTrue(policy.isTv());
        assertEquals(policy.isTv(), policy.wantsFocusNavigation());
        assertEquals(!policy.isTv(), policy.wantsTouchScroll());
    }

    @Test
    @Config(qualifiers = "sw411dp-w411dp-h891dp")
    public void touchDeviceRejectsFocusNavigation() {
        RuntimeDeviceModePolicy policy = new RuntimeDeviceModePolicy();
        assertFalse(policy.isTv());
        assertFalse(policy.wantsFocusNavigation());
        assertTrue(policy.wantsTouchScroll());
    }

    @Test
    @Config(qualifiers = "sw800dp-w800dp-h1280dp")
    public void tabletIsTouchButNotPhone() {
        RuntimeDeviceModePolicy policy = new RuntimeDeviceModePolicy();
        assertTrue(policy.isTablet());
        assertFalse(policy.isPhone());
        assertTrue(policy.wantsTouchScroll());
    }

    @Test
    public void nullContextResolvesToPhoneWithoutThrowing() {
        assertEquals(DeviceMode.PHONE, RuntimeDeviceModePolicy.resolve(null));
        assertFalse(new RuntimeDeviceModePolicy().isWideScreen(null));
    }
}
