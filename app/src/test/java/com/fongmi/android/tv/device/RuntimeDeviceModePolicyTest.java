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
 * 设备形态判定契约（ADR-0003 三维谓词）。
 *
 * <p>判定本体在 {@link DeviceModePolicy#resolve(boolean, boolean, int)}（公开静态谓词），缓存语义在
 * {@link RuntimeDeviceModePolicy}。谓词的那一半刻意不碰 Android，所以能穷举每条边界；
 * 走真实系统查询的那一半靠 {@code UiModeManager} 覆盖。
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
    public void tvUiModeOrLeanbackOrNoTouchGivesTv() {
        assertEquals(DeviceMode.TV, DeviceModePolicy.resolve(true, false, false, 411));
        assertEquals(DeviceMode.TV, DeviceModePolicy.resolve(false, true, false, 411));
        assertEquals(DeviceMode.TV, DeviceModePolicy.resolve(true, true, false, 411));
        assertEquals(DeviceMode.TV, DeviceModePolicy.resolve(false, false, true, 411));
        // TV 侧不看尺寸：720dp 的电视仍是 TV，不是 TABLET。
        assertEquals(DeviceMode.TV, DeviceModePolicy.resolve(false, true, false, 1280));
        assertEquals(DeviceMode.TV, DeviceModePolicy.resolve(false, false, true, 1280));
    }

    /**
     * 国内定制机顶盒的真实形态：CM311-1A YST 既没声明 LEANBACK、uiMode 也是 TYPE_NORMAL
     * （{@code ro.build.characteristics=mbx,nosdcard}、{@code mCurUiMode=0x11}），但它同样
     * 没有 touchscreen/faketouch。只靠 leanback ∨ uiMode 会把它误判成 PHONE（实测走
     * {@code HomeActivityPhone}），所以「无触摸」必须能单独判定为 TV。
     */
    @Test
    public void touchLessBoxWithoutLeanbackIsStillTv() {
        // swdp 取 CM311 的实际区间（1080p / density 240 → 约 720dp）
        assertEquals(DeviceMode.TV, DeviceModePolicy.resolve(false, false, true, 720));
        assertEquals(DeviceMode.TV, DeviceModePolicy.resolve(false, false, true, 411));
    }

    /** 有触摸能力的设备仍按尺寸分流——新信号不得把手机/平板吞进 TV。 */
    @Test
    public void touchDevicesAreUnaffectedByTheNoTouchSignal() {
        assertEquals(DeviceMode.PHONE, DeviceModePolicy.resolve(false, false, false, 411));
        assertEquals(DeviceMode.TABLET, DeviceModePolicy.resolve(false, false, false, 720));
        assertEquals(DeviceMode.TABLET, DeviceModePolicy.resolve(false, false, false, 1280));
    }

    /** 三参重载等价于「无触摸信号为 false」，既有调用方语义不变。 */
    @Test
    public void threeArgumentOverloadEqualsTouchCapable() {
        assertEquals(DeviceModePolicy.resolve(false, false, false, 411), DeviceModePolicy.resolve(false, false, 411));
        assertEquals(DeviceModePolicy.resolve(false, false, false, 600), DeviceModePolicy.resolve(false, false, 600));
        assertEquals(DeviceModePolicy.resolve(true, false, false, 411), DeviceModePolicy.resolve(true, false, 411));
    }

    @Test
    public void sizeSplitsTouchDevicesAt600dp() {
        assertEquals(DeviceMode.PHONE, DeviceModePolicy.resolve(false, false, false, 599));
        assertEquals(DeviceMode.TABLET, DeviceModePolicy.resolve(false, false, false, 600));
        assertEquals(DeviceMode.TABLET, DeviceModePolicy.resolve(false, false, false, 800));
    }

    /**
     * ADR-0003 的核心反例：手机横屏。谓词里根本没有 orientation 参数，
     * 所以「宽 891dp 的手机」不可能被当成 TV——这条把该约束钉在签名上。
     */
    @Test
    public void widePhoneStaysPhoneNotTv() {
        assertEquals(DeviceMode.PHONE, DeviceModePolicy.resolve(false, false, 411));
    }

    // ------------------------------------------------ 走真实系统查询的那条路径

    @Test
    @Config(qualifiers = "sw411dp-w411dp-h891dp")
    public void televisionUiModeAloneMakesItTv() {
        setUiModeType(Configuration.UI_MODE_TYPE_TELEVISION);
        assertEquals(DeviceMode.TV, DeviceModePolicy.resolve(context));
    }

    @Test
    @Config(qualifiers = "sw411dp-w411dp-h891dp")
    public void narrowTouchDeviceIsPhone() {
        assertEquals(DeviceMode.PHONE, DeviceModePolicy.resolve(context));
    }

    @Test
    @Config(qualifiers = "sw800dp-w800dp-h1280dp")
    public void wideTouchDeviceIsTablet() {
        assertEquals(DeviceMode.TABLET, DeviceModePolicy.resolve(context));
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
        assertEquals(DeviceMode.PHONE, DeviceModePolicy.resolve(null));
        assertFalse(new RuntimeDeviceModePolicy().isWideScreen(null));
    }
}
