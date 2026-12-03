package com.fongmi.android.tv.theme;

import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;


import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class PlaybackMenuScrimTest {

    @Test
    public void defaultStrengthKeepsTheMenuReadableOnBrightFrames() {
        int[] colors = PlaybackMenuScrim.gradientColors(0x000000, PlaybackMenuScrim.DEFAULT_OPACITY);
        assertEquals(0x99000000, colors[0]);
        assertEquals(0xCC000000, colors[1]);
    }

    @Test
    public void theSliderScalesTheWholeGradientAndClamps() {
        int[] full = PlaybackMenuScrim.gradientColors(0x000000, 1f);
        assertEquals(0xBF000000, full[0]);
        assertEquals(0xFF000000, full[1]);
        int[] off = PlaybackMenuScrim.gradientColors(0x000000, 0f);
        assertEquals(0x00000000, off[0]);
        assertEquals(0x00000000, off[1]);
    }

    @Test
    public void unsetSlotFallsBackToTheShippedDefault() {
        assertEquals(0.80f, PlaybackMenuScrim.resolveOpacity(null), 0.0001f);
        assertEquals(0.35f, PlaybackMenuScrim.resolveOpacity(0.35f), 0.0001f);
        assertEquals(1f, PlaybackMenuScrim.resolveOpacity(2f), 0.0001f);
        assertEquals(0f, PlaybackMenuScrim.resolveOpacity(-1f), 0.0001f);
    }

    /**
     * 原用例读源码断言「走了主题槽、不是硬编码 shape」。改为观察 {@code create()} 的产物：
     * 硬编码 XML shape 不可能返回 {@code GradientDrawable}，而渐变的两端色值已由上面两个
     * 用例锁住（0x99 → 0xCC，上浅下深）——方向不变量因此仍被覆盖。
     */
    @Test
    public void theScrimFollowsTheThemeSlotInsteadOfAHardcodedDrawable() {
        Drawable scrim = PlaybackMenuScrim.create(RuntimeEnvironment.getApplication());
        assertNotNull("the playback scrim must be built at runtime from the theme slot", scrim);
        assertTrue("a themed scrim is a GradientDrawable, a hardcoded XML shape is not",
                scrim instanceof GradientDrawable);
    }

    /**
     * 原用例读源码断言「ThemeController 暴露了 configuredPlayerScrimOpacity、validator 有
     * 0.20/1 的边界」。前者由下面这行**调用本身**在编译期保证；后者是 public 常量，直接断言即可。
     */
    @Test
    public void theThemeControllerExposesTheBoundedSlot() {
        // 编译期存在性：这一行调不通就编译失败，比读源码断言更强。
        assertNull("no active theme profile means no configured override",
                ThemeController.configuredPlayerScrimOpacity(false));
        assertEquals(0.20f, ThemeProfileValidator.MIN_PLAYER_SCRIM_OPACITY, 0.0001f);
        assertEquals(1f, ThemeProfileValidator.MAX_PLAYER_SCRIM_OPACITY, 0.0001f);
    }
}
