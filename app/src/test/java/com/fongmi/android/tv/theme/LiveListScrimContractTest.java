package com.fongmi.android.tv.theme;

import org.junit.Test;

import java.lang.reflect.Field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

/**
 * 直播页频道抽屉遮盖层的 <b>JVM 可跑</b>契约。
 *
 * <p>需要真实 Activity 的部分（抽屉 background 是不是一块纯黑）在
 * {@code androidTest/.../LiveListScrimInstrumentedTest}；这里只留不需要 Android
 * 运行时的断言——公开常量、枚举语义、字段默认值、alpha 换算。
 */
public class LiveListScrimContractTest {

    @Test
    public void theValidatorBoundsTheOpacitySlot() {
        assertEquals(0.20f, ThemeProfileValidator.MIN_LIVE_LIST_SCRIM_OPACITY, 0f);
        assertEquals(1f, ThemeProfileValidator.MAX_LIVE_LIST_SCRIM_OPACITY, 0f);
    }

    @Test
    public void unsetSlotExposesNoOverride() {
        assertNull(ThemeController.configuredLiveListScrimOpacity(false));
        assertNull(ThemeController.configuredLiveListScrimOpacity(true));
    }

    @Test
    public void freshSlotSetCarriesNoDefault() throws Exception {
        ThemeProfile.SlotSet slots = new ThemeProfile.SlotSet();
        Field slot = ThemeProfile.SlotSet.class.getField("liveListScrimOpacity");
        assertEquals(Float.class, slot.getType());
        assertNull("a fresh slot set must not carry a default", slot.get(slots));
    }

    @Test
    public void slotIsClassifiedAsOpacity() {
        assertFalse(ThemeEditor.Slot.valueOf("LIVE_LIST_SCRIM_OPACITY").isColor());
        assertFalse(ThemeEditor.Slot.SCRIM_OPACITY.isColor());
    }

    /** 出厂 80% 黑；越界值夹取而不是回绕。 */
    @Test
    public void shippedOpacityIsEightyPercentBlack() {
        assertEquals(0xCC000000, LiveListScrim.withAlpha(LiveListScrim.DEFAULT_OPACITY));
        assertEquals(0xFF000000, LiveListScrim.withAlpha(4f));
        assertEquals(0x00000000, LiveListScrim.withAlpha(-1f));
    }

    /** 静态 drawable 回退必须仍是纯黑 flat；跳过 Java 画笔的宿主会用它。 */
    @Test
    public void staticFallbackStaysOneFlatBlack() throws Exception {
        java.nio.file.Path f = java.nio.file.Path.of("src/main/res/drawable/shape_live_list.xml");
        if (!java.nio.file.Files.exists(f)) f = java.nio.file.Path.of("app").resolve(f);
        String xml = java.nio.file.Files.readString(f, java.nio.charset.StandardCharsets.UTF_8);
        org.junit.Assert.assertTrue(xml.contains("<solid") && xml.contains("@color/black_80"));
        org.junit.Assert.assertFalse("must not fade out", xml.contains("<gradient"));
    }
}
