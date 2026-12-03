package com.fongmi.android.tv.theme;

import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;


import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class LiveListScrimTest {

    @Test
    public void defaultOpacityIsTheShippedLiveListBlack() {
        // shape_live_list.xml is a flat black_80 (#CC000000), so an unset slot must stay
        // byte-identical to what shipped: one uniform 80% black, not a left-to-right ramp.
        assertEquals(0.80f, LiveListScrim.DEFAULT_OPACITY, 0.0001f);
        assertEquals(0xCC000000, LiveListScrim.withAlpha(LiveListScrim.DEFAULT_OPACITY));
    }

    @Test
    public void theSliderReachesAFullyOpaqueBlackAtOneHundredPercent() {
        assertEquals(0xFF000000, LiveListScrim.withAlpha(1f));
    }

    @Test
    public void aLowSliderValueDimsUniformlyWithoutTouchingTheHue() {
        // 20% is the validator's floor and must be a plain linear reading of the slider.
        int dim = LiveListScrim.withAlpha(0.20f);
        assertEquals(0x33000000, dim);
        // Only alpha may move: the scrim is pure black at every strength.
        assertEquals(0, dim & 0x00FFFFFF);
        assertEquals(0, LiveListScrim.withAlpha(1f) & 0x00FFFFFF);
        assertEquals(0, LiveListScrim.withAlpha(0.80f) & 0x00FFFFFF);
    }

    @Test
    public void zeroOpacityHidesTheScrimCompletely() {
        assertEquals(0x00000000, LiveListScrim.withAlpha(0f));
    }

    @Test
    public void unsetSlotFallsBackToTheShippedDefault() {
        assertEquals(0.80f, LiveListScrim.resolveOpacity(null), 0.0001f);
        assertEquals(0.35f, LiveListScrim.resolveOpacity(0.35f), 0.0001f);
        assertEquals(1f, LiveListScrim.resolveOpacity(2f), 0.0001f);
        assertEquals(0f, LiveListScrim.resolveOpacity(-1f), 0.0001f);
    }

    @Test
    public void withAlphaScalesOnlyTheBlackAlpha() {
        assertEquals(0xCC000000, LiveListScrim.withAlpha(0.80f));
        assertEquals(0xFF000000, LiveListScrim.withAlpha(1f));
        assertEquals(0x00000000, LiveListScrim.withAlpha(0f));
    }

    /**
     * 遮盖层必须是「一整块纯色」。原实现用源码断言（{@code assertFalse(contains("GradientDrawable"))}）
     * 保证这一点；这里改用可观察的返回类型——{@code ColorDrawable} 是纯色，
     * {@code GradientDrawable} 才是渐变，二者在 {@code Drawable} 层面可区分。
     */
    @Test
    public void theScrimIsOneFlatColourNotAGradient() {
        Drawable scrim = LiveListScrim.create(RuntimeEnvironment.getApplication());
        assertNotNull("an unset theme slot must still produce a scrim", scrim);
        assertTrue("the scrim must be a flat colour drawable, got " + scrim.getClass().getName(),
                scrim instanceof ColorDrawable);
        assertFalse("the scrim must never be a gradient drawable",
                scrim instanceof GradientDrawable);
        assertEquals("a flat scrim is uniform: the default alpha covers the whole rect",
                0xCC000000, ((ColorDrawable) scrim).getColor());
    }
}
